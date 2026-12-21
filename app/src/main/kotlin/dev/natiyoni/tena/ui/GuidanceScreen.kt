package dev.natiyoni.tena.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.natiyoni.tena.R
import dev.natiyoni.tena.TenaApp
import dev.natiyoni.tena.core.AuthException
import dev.natiyoni.tena.core.GuidanceSearch
import dev.natiyoni.tena.core.Level
import dev.natiyoni.tena.core.TransportException
import dev.natiyoni.tena.data.AskEvent
import dev.natiyoni.tena.data.CitedPassage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** [message] explains why pages are shown instead of an answer. */
data class AnswerState(val running: Boolean = false, val text: String = "", val passages: List<CitedPassage>? = null, val message: Int? = null)

fun AnswerState.next(event: AskEvent): AnswerState = when (event) {
    AskEvent.Danger -> this
    is AskEvent.Text -> copy(text = text + event.text)
    is AskEvent.Done -> copy(running = false, passages = event.passages)
    is AskEvent.Extracts -> AnswerState(passages = event.passages, message = R.string.no_answer)
    AskEvent.NotCovered -> AnswerState(message = R.string.not_covered)
}

@Composable
fun GuidanceScreen(app: TenaApp) {
    val guidance = app.guidance
    val search = remember { GuidanceSearch(guidance.passages) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val language = if (LocalConfiguration.current.locales[0].language == "am") "am" else "en"
    var question by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf<AnswerState?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    val found = remember(question) {
        val passages = if (question.isBlank()) guidance.passages else search.search(question).map { it.passage }
        passages.map { CitedPassage(it.id, it.title, it.text, it.page, guidance.sources.getValue(it.source)) }
    }
    val ask: () -> Unit = {
        keyboard?.hide()
        job?.cancel()
        answer = AnswerState(running = true)
        job = scope.launch {
            try {
                app.settings.client().ask(question.trim(), language).collect { answer = answer?.next(it) }
                // The stream ended without a final event, so the text may be incomplete.
                if (answer?.running == true) answer = AnswerState(message = R.string.offline_answer)
            } catch (_: TransportException) {
                answer = AnswerState(message = R.string.offline_answer)
            } catch (_: AuthException) {
                answer = AnswerState(message = R.string.sync_sign_in)
            }
        }
    }

    GuidanceContent(
        question = question,
        onQuestion = { question = it.take(500); job?.cancel(); answer = null },
        danger = remember(question) { guidance.mentionsDanger(question) },
        canAsk = app.settings.ready && question.trim().length >= 2,
        onAsk = ask,
        answer = answer,
        found = found,
    )
}

@Composable
fun GuidanceContent(
    question: String, onQuestion: (String) -> Unit, danger: Boolean, canAsk: Boolean, onAsk: () -> Unit, answer: AnswerState?, found: List<CitedPassage>,
) = Scaffold(topBar = { ScreenBar(stringResource(R.string.nav_guidance)) }) { padding ->
    LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    question, onQuestion, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ask_label)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (canAsk) onAsk() }),
                    maxLines = 3,
                )
                Button(onAsk, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = canAsk && answer?.running != true) { Text(stringResource(R.string.ask_button)) }
                Text(stringResource(R.string.ask_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.demo_notice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (danger) item { DangerBand(Modifier.padding(top = 16.dp)) }
        if (answer != null) item {
            Column(
                Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionTitle(R.string.answer)
                if (answer.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (answer.running && answer.text.isEmpty()) Text(stringResource(R.string.asking))
                if (answer.text.isNotEmpty()) Text(answer.text, style = MaterialTheme.typography.bodyLarge)
                answer.message?.let { Notice(stringResource(it)) }
            }
        }
        item { Column(Modifier.padding(horizontal = 16.dp)) { SectionTitle(R.string.from_guidance) } }
        val shown = answer?.passages ?: found
        if (shown.isEmpty() && answer == null) item { Notice(stringResource(R.string.not_covered), Modifier.padding(16.dp)) }
        items(shown, key = { it.id }) { p ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall)
                Text(p.text, style = MaterialTheme.typography.bodyMedium)
                Text(
                    p.page?.let { stringResource(R.string.page, p.source.title, it) } ?: p.source.title,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun DangerBand(modifier: Modifier) {
    val look = look(Level.URGENT_REFERRAL)
    androidx.compose.material3.Surface(modifier.fillMaxWidth(), color = look.fill, contentColor = look.ink) {
        androidx.compose.foundation.layout.Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(look.icon), contentDescription = null)
            Text(stringResource(R.string.ask_danger), style = MaterialTheme.typography.titleMedium)
        }
    }
}

package dev.natiyoni.tena.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.natiyoni.tena.R
import dev.natiyoni.tena.TenaApp
import dev.natiyoni.tena.core.SyncResult
import kotlinx.coroutines.launch

@Composable
fun SyncScreen(app: TenaApp) {
    val settings = app.settings
    val scope = rememberCoroutineScope()
    val status by app.sync.status.collectAsStateWithLifecycle()
    val waiting by remember { app.repository.dao.outboxFlow() }.collectAsStateWithLifecycle(emptyList())
    var server by rememberSaveable { mutableStateOf(settings.server) }
    // The code is never read back onto the screen or into saved state.
    var code by remember { mutableStateOf("") }
    val hasCode = settings.code.isNotEmpty()

    Scaffold(topBar = { ScreenBar(stringResource(R.string.nav_sync)) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (waiting.isEmpty()) stringResource(R.string.all_sent) else pluralStringResource(R.plurals.waiting, waiting.size, waiting.size),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                if (status.at == 0L) stringResource(R.string.never_synced)
                else stringResource(R.string.last_sync, DateUtils.getRelativeTimeSpanString(status.at).toString()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (status.last) {
                is SyncResult.Retry -> Notice(stringResource(R.string.sync_retry))
                SyncResult.SignInNeeded -> Notice(stringResource(R.string.sync_sign_in))
                else -> if (!settings.ready) Notice(stringResource(R.string.sync_setup))
            }
            OutlinedTextField(
                server, { server = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.server)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                code, { code = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.code)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                supportingText = if (hasCode) { { Text(stringResource(R.string.code_set)) } } else null,
            )
            Button(
                onClick = {
                    settings.server = server
                    if (code.isNotBlank()) settings.code = code
                    code = ""
                    scope.launch { app.sync.run() }
                },
                enabled = !status.running && server.isNotBlank() && (hasCode || code.isNotBlank()),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(if (status.running) R.string.syncing else R.string.sync_now)) }
        }
    }
}

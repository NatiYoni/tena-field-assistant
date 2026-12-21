package dev.natiyoni.tena.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.natiyoni.tena.R
import dev.natiyoni.tena.TenaApp
import dev.natiyoni.tena.core.Assessment
import dev.natiyoni.tena.core.Level
import dev.natiyoni.tena.core.SkinPinch
import dev.natiyoni.tena.core.triage
import dev.natiyoni.tena.data.json
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** What is typed in the form, including numbers that are not finished yet. Survives a phone call or a rotated screen. */
@Serializable
data class VisitDraft(
    val answers: Assessment,
    /** Switches start at "no", so the worker has to say that the danger signs were really looked for. */
    val dangerChecked: Boolean = false,
    val breaths: String = "",
    val diarrhoea: Boolean = false,
    val diarrhoeaDays: String = "",
    val temperature: String = "",
    val feverDays: String = "",
    val muac: String = "",
) {
    private val days = diarrhoeaDays.toIntOrNull()
    val daysMissing get() = diarrhoea && days == null
    val breathsWrong get() = answers.cough && breaths.isNotEmpty() && breaths.toIntOrNull() !in 10..150
    val temperatureWrong get() = temperature.isNotEmpty() && (temperature.toDoubleOrNull() ?: 0.0) !in 30.0..45.0
    val muacWrong get() = muac.isNotEmpty() && muac.toIntOrNull() !in 60..250
    private val dangerFound = with(answers) { unableToDrink || vomitsEverything || convulsions || lethargicOrUnconscious }
    val dangerUnchecked get() = !dangerChecked && !dangerFound
    val canSave get() = !dangerUnchecked && !daysMissing && !breathsWrong && !temperatureWrong && !muacWrong

    /** Answers in a closed section are dropped, so a cough that was switched off cannot leave stridor behind. */
    fun toAssessment(): Assessment = answers.copy(
        breathsPerMinute = breaths.toIntOrNull().takeIf { answers.cough && !breathsWrong },
        chestIndrawing = answers.cough && answers.chestIndrawing,
        stridorWhenCalm = answers.cough && answers.stridorWhenCalm,
        diarrhoeaDays = if (diarrhoea) days ?: 0 else null,
        bloodInStool = diarrhoea && answers.bloodInStool,
        sunkenEyes = diarrhoea && answers.sunkenEyes,
        restless = diarrhoea && answers.restless,
        drinksEagerly = diarrhoea && answers.drinksEagerly,
        drinksPoorly = diarrhoea && answers.drinksPoorly,
        skinPinch = if (diarrhoea) answers.skinPinch else SkinPinch.NORMAL,
        temperatureC = temperature.toDoubleOrNull().takeIf { !temperatureWrong },
        feverDays = feverDays.toIntOrNull(),
        muacMm = muac.toIntOrNull().takeIf { !muacWrong },
    )
}

private val draftSaver = Saver<VisitDraft, String>({ json.encodeToString(it) }, { json.decodeFromString(it) })

@Composable
fun VisitFormScreen(app: TenaApp, childId: String, ageMonths: Int, onBack: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable(stateSaver = draftSaver) { mutableStateOf(VisitDraft(Assessment(ageMonths))) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    VisitForm(draft, { draft = it }, showErrors = checked, onBack = onBack, saving = saving) {
        checked = true
        if (draft.canSave) {
            saving = true
            scope.launch {
                app.repository.saveVisit(childId, draft.toAssessment())
                onSaved()
            }
        }
    }
}

@Composable
fun VisitForm(draft: VisitDraft, onChange: (VisitDraft) -> Unit, showErrors: Boolean, onBack: () -> Unit, saving: Boolean, onSave: () -> Unit) {
    val a = draft.answers
    fun set(change: Assessment.() -> Assessment) = onChange(draft.copy(answers = a.change()))
    val wrong = stringResource(R.string.number_wrong)
    val result = triage(draft.toAssessment())

    Scaffold(
        topBar = { ScreenBar(stringResource(R.string.new_visit), onBack) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                Column(Modifier.imePadding()) {
                    // Always in view, so a danger sign ticked at the top is never scrolled away.
                    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    val nothingYet = draft.dangerUnchecked && result.level == Level.HOME_CARE
                    if (nothingYet || (showErrors && draft.dangerUnchecked)) {
                        Notice(stringResource(R.string.danger_unchecked), live.padding(start = 16.dp, top = 16.dp, end = 16.dp))
                    }
                    if (!nothingYet) LevelBand(result.level, result.findings.take(3), live, showBody = false)
                    Button(onSave, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).heightIn(min = 56.dp), enabled = !saving) {
                        Text(stringResource(R.string.save_visit))
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SectionTitle(R.string.section_danger)
            YesNoRow(R.string.q_drink, a.unableToDrink) { set { copy(unableToDrink = it) } }
            YesNoRow(R.string.q_vomit, a.vomitsEverything) { set { copy(vomitsEverything = it) } }
            YesNoRow(R.string.q_convulsions, a.convulsions) { set { copy(convulsions = it) } }
            YesNoRow(R.string.q_lethargic, a.lethargicOrUnconscious) { set { copy(lethargicOrUnconscious = it) } }
            YesNoRow(R.string.q_danger_checked, draft.dangerChecked) { onChange(draft.copy(dangerChecked = it)) }

            SectionTitle(R.string.section_cough)
            YesNoRow(R.string.q_cough, a.cough) { set { copy(cough = it) } }
            Follow(a.cough) {
                NumberField(
                    R.string.q_breaths, draft.breaths, { onChange(draft.copy(breaths = it)) },
                    error = wrong.takeIf { showErrors && draft.breathsWrong }, help = stringResource(R.string.q_breaths_help),
                )
                YesNoRow(R.string.q_indrawing, a.chestIndrawing) { set { copy(chestIndrawing = it) } }
                YesNoRow(R.string.q_stridor, a.stridorWhenCalm) { set { copy(stridorWhenCalm = it) } }
            }

            SectionTitle(R.string.section_diarrhoea)
            YesNoRow(R.string.q_diarrhoea, draft.diarrhoea) { onChange(draft.copy(diarrhoea = it)) }
            Follow(draft.diarrhoea) {
                NumberField(
                    R.string.q_diarrhoea_days, draft.diarrhoeaDays, { onChange(draft.copy(diarrhoeaDays = it)) },
                    error = stringResource(R.string.days_needed).takeIf { showErrors && draft.daysMissing },
                )
                YesNoRow(R.string.q_blood, a.bloodInStool) { set { copy(bloodInStool = it) } }
                YesNoRow(R.string.q_eyes, a.sunkenEyes) { set { copy(sunkenEyes = it) } }
                YesNoRow(R.string.q_restless, a.restless) { set { copy(restless = it) } }
                YesNoRow(R.string.q_eager, a.drinksEagerly) { set { copy(drinksEagerly = it) } }
                YesNoRow(R.string.q_poor, a.drinksPoorly) { set { copy(drinksPoorly = it) } }
                Text(stringResource(R.string.q_pinch), Modifier.padding(top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val choices = listOf(SkinPinch.NORMAL to R.string.pinch_normal, SkinPinch.SLOW to R.string.pinch_slow, SkinPinch.VERY_SLOW to R.string.pinch_very_slow)
                    choices.forEachIndexed { i, (value, text) ->
                        SegmentedButton(a.skinPinch == value, { set { copy(skinPinch = value) } }, SegmentedButtonDefaults.itemShape(i, 3), Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(text))
                        }
                    }
                }
            }

            SectionTitle(R.string.section_fever)
            NumberField(
                R.string.q_temperature, draft.temperature, { onChange(draft.copy(temperature = it)) }, decimal = true,
                error = wrong.takeIf { showErrors && draft.temperatureWrong },
            )
            YesNoRow(R.string.q_fever, a.feverReported) { set { copy(feverReported = it) } }
            Follow(a.feverReported || (draft.temperature.toDoubleOrNull() ?: 0.0) >= 37.5) {
                NumberField(R.string.q_fever_days, draft.feverDays, { onChange(draft.copy(feverDays = it)) })
                YesNoRow(R.string.q_neck, a.stiffNeck) { set { copy(stiffNeck = it) } }
            }

            SectionTitle(R.string.section_nutrition)
            NumberField(R.string.q_muac, draft.muac, { onChange(draft.copy(muac = it)) }, error = wrong.takeIf { showErrors && draft.muacWrong })
            YesNoRow(R.string.q_oedema, a.oedemaBothFeet) { set { copy(oedemaBothFeet = it) } }
        }
    }
}

/** Questions that only matter after a "yes". */
@Composable
private fun Follow(visible: Boolean, content: @Composable ColumnScope.() -> Unit) =
    AnimatedVisibility(visible) { Column(content = content) }

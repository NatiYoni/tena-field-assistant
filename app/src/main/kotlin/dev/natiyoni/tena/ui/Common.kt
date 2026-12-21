package dev.natiyoni.tena.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.natiyoni.tena.R
import dev.natiyoni.tena.core.Finding
import dev.natiyoni.tena.core.Level
import java.time.LocalDate
import java.time.temporal.ChronoUnit

fun ageInMonths(birthDate: String, today: LocalDate = LocalDate.now()): Int =
    ChronoUnit.MONTHS.between(LocalDate.parse(birthDate), today).toInt()

@StringRes
fun label(finding: Finding): Int = when (finding) {
    Finding.UNABLE_TO_DRINK -> R.string.f_UNABLE_TO_DRINK
    Finding.VOMITS_EVERYTHING -> R.string.f_VOMITS_EVERYTHING
    Finding.CONVULSIONS -> R.string.f_CONVULSIONS
    Finding.LETHARGIC_OR_UNCONSCIOUS -> R.string.f_LETHARGIC_OR_UNCONSCIOUS
    Finding.STRIDOR_WHEN_CALM -> R.string.f_STRIDOR_WHEN_CALM
    Finding.SEVERE_DEHYDRATION -> R.string.f_SEVERE_DEHYDRATION
    Finding.FEVER_WITH_STIFF_NECK -> R.string.f_FEVER_WITH_STIFF_NECK
    Finding.FEVER_OVER_7_DAYS -> R.string.f_FEVER_OVER_7_DAYS
    Finding.BREATHS_NOT_COUNTED -> R.string.f_BREATHS_NOT_COUNTED
    Finding.FAST_BREATHING -> R.string.f_FAST_BREATHING
    Finding.CHEST_INDRAWING -> R.string.f_CHEST_INDRAWING
    Finding.SOME_DEHYDRATION -> R.string.f_SOME_DEHYDRATION
    Finding.PERSISTENT_DIARRHOEA -> R.string.f_PERSISTENT_DIARRHOEA
    Finding.BLOOD_IN_STOOL -> R.string.f_BLOOD_IN_STOOL
    Finding.FEVER -> R.string.f_FEVER
    Finding.SEVERE_MALNUTRITION -> R.string.f_SEVERE_MALNUTRITION
    Finding.MODERATE_MALNUTRITION -> R.string.f_MODERATE_MALNUTRITION
}

/** The triage result as a full-width band in the chart booklet's colour. */
@Composable
fun LevelBand(level: Level, findings: List<Finding>, modifier: Modifier = Modifier, showBody: Boolean = true) {
    val look = look(level)
    Row(
        modifier.fillMaxWidth().background(look.fill).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(look.icon), contentDescription = null, tint = look.ink)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(look.title), color = look.ink, style = MaterialTheme.typography.titleMedium)
            if (showBody) Text(stringResource(look.body), color = look.ink, style = MaterialTheme.typography.bodyMedium)
            if (findings.isNotEmpty()) Text(
                findings.map { stringResource(label(it)) }.joinToString("\n"),
                color = look.ink,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun LevelTag(level: Level) {
    val look = look(level)
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).background(look.fill).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(look.icon), contentDescription = null, tint = look.ink, modifier = Modifier.size(16.dp))
        Text(stringResource(look.title), color = look.ink, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun SectionTitle(@StringRes text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.titleMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() },
)

/** The whole row is the touch target, so it can be hit with a thumb while holding a child. */
@Composable
fun YesNoRow(@StringRes text: Int, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Text(stringResource(text), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Switch(checked, onCheckedChange = null)
}

@Composable
fun NumberField(
    @StringRes text: Int, value: String, onChange: (String) -> Unit, error: String? = null, help: String? = null, decimal: Boolean = false,
) = OutlinedTextField(
    value = value,
    onValueChange = { new -> if (new.length <= 5 && new.all { it.isDigit() || (decimal && it == '.') }) onChange(new) },
    label = { Text(stringResource(text)) },
    supportingText = (error ?: help)?.let { { Text(it) } },
    isError = error != null,
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
)

@Composable
fun Notice(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
)

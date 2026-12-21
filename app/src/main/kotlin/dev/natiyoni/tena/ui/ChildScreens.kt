package dev.natiyoni.tena.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.natiyoni.tena.R
import dev.natiyoni.tena.TenaApp
import dev.natiyoni.tena.core.Assessment
import dev.natiyoni.tena.core.Level
import dev.natiyoni.tena.core.Record
import dev.natiyoni.tena.core.triage
import dev.natiyoni.tena.data.ChildDetails
import dev.natiyoni.tena.data.ChildRow
import dev.natiyoni.tena.data.VisitRow
import dev.natiyoni.tena.data.json
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun ChildRow.parsed(): ChildDetails = json.decodeFromString(details)

private fun shortDate(instant: String): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.parse(instant).atZone(ZoneId.systemDefault()))

@Composable
fun ChildrenScreen(app: TenaApp, onOpen: (String) -> Unit, onAdd: () -> Unit, onSync: () -> Unit) {
    val dao = app.repository.dao
    val children by remember { dao.children() }.collectAsStateWithLifecycle(null)
    val visits by remember { dao.visits() }.collectAsStateWithLifecycle(emptyList())
    val waiting by remember { dao.outboxFlow() }.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = { ScreenBar(stringResource(R.string.nav_children)) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.add_child)) },
                text = { Text(stringResource(R.string.add_child)) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (waiting.isNotEmpty() || !children.isNullOrEmpty()) Row(
                Modifier.fillMaxWidth().clickable(onClick = onSync).heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(if (waiting.isEmpty()) R.drawable.ic_check else R.drawable.ic_schedule), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (waiting.isEmpty()) stringResource(R.string.all_sent) else pluralStringResource(R.plurals.waiting, waiting.size, waiting.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val all = children ?: return@Column
            if (all.isEmpty()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.no_children_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.no_children_body), style = MaterialTheme.typography.bodyLarge)
                }
                return@Column
            }
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.search_children)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                singleLine = true,
            )
            val latest = remember(visits) { visits.groupBy { it.childId }.mapValues { it.value.first() } }
            val shown = remember(all, latest, query) {
                all.map { it to it.parsed() }
                    .filter { (_, d) -> query.isBlank() || query.trim().lowercase() in "${d.name} ${d.village}".lowercase() }
                    // Conflicts first, then the most urgent last visit, then by name.
                    .sortedWith(compareBy({ it.first.conflict == null }, { -(latest[it.first.id]?.let { v -> Level.valueOf(v.level).ordinal } ?: -1) }, { it.second.name }))
            }
            if (shown.isEmpty()) Text(stringResource(R.string.no_match), Modifier.padding(16.dp))
            LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
                items(shown, key = { it.first.id }) { (row, details) ->
                    ChildListItem(row, details, latest[row.id], Modifier.clickable { onOpen(row.id) })
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun ChildListItem(row: ChildRow, details: ChildDetails, visit: VisitRow?, modifier: Modifier) = Column(
    modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Text(details.name, style = MaterialTheme.typography.titleMedium)
    Text(
        listOf(stringResource(R.string.months, ageInMonths(details.birthDate)), details.village).filter { it.isNotBlank() }.joinToString(", "),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    if (row.conflict != null) Text(stringResource(R.string.conflict_title), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
    if (visit != null) LevelTag(Level.valueOf(visit.level))
}

@Composable
fun ChildScreen(app: TenaApp, id: String, onBack: () -> Unit, onEdit: () -> Unit, onVisit: (Int) -> Unit) {
    val dao = app.repository.dao
    val scope = rememberCoroutineScope()
    val row by remember(id) { dao.childFlow(id) }.collectAsStateWithLifecycle(null)
    val visits by remember(id) { dao.visitsOf(id) }.collectAsStateWithLifecycle(null)
    val child = row
    val details = child?.parsed()

    Scaffold(
        topBar = {
            ScreenBar(details?.name.orEmpty(), onBack) {
                if (child != null && child.conflict == null) TextButton(onEdit) { Text(stringResource(R.string.edit)) }
            }
        },
        bottomBar = {
            if (details != null) Button(
                onClick = { onVisit(ageInMonths(details.birthDate)) },
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.new_visit)) }
        },
    ) { padding ->
        if (child == null || details == null) return@Scaffold
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Details(details)
                    child.problem?.let { Notice(stringResource(R.string.rejected, it)) }
                    child.conflict?.let { conflict ->
                        val theirs = remember(conflict) { json.decodeFromString<ChildDetails>(json.decodeFromString<Record>(conflict).payload.toString()) }
                        Conflict(details, theirs) { keepMine -> scope.launch { app.repository.resolve(id, keepMine) } }
                    }
                    SectionTitle(R.string.visits)
                    if (visits?.isEmpty() == true) Text(stringResource(R.string.no_visits))
                }
            }
            items(visits.orEmpty(), key = { it.id }) { visit ->
                val result = remember(visit.assessment) { triage(json.decodeFromString<Assessment>(visit.assessment)) }
                Column(Modifier.padding(bottom = 16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(shortDate(visit.at), style = MaterialTheme.typography.labelLarge)
                        if (visit.version == 0L && visit.problem == null) Text(
                            stringResource(R.string.waiting_to_send), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LevelBand(result.level, result.findings)
                    visit.problem?.let { Notice(stringResource(R.string.rejected, it), Modifier.padding(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun Details(d: ChildDetails) {
    Text(
        "${stringResource(if (d.female) R.string.girl else R.string.boy)}, ${stringResource(R.string.months, ageInMonths(d.birthDate))}",
        style = MaterialTheme.typography.bodyLarge,
    )
    if (d.caregiver.isNotBlank()) Text("${stringResource(R.string.caregiver)}: ${d.caregiver}", style = MaterialTheme.typography.bodyMedium)
    if (d.village.isNotBlank()) Text("${stringResource(R.string.village)}: ${d.village}", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Conflict(mine: ChildDetails, theirs: ChildDetails, onChoose: (Boolean) -> Unit) = Column(
    Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(stringResource(R.string.conflict_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
    Text(stringResource(R.string.conflict_body))
    for ((heading, details) in listOf(R.string.conflict_mine to mine, R.string.conflict_theirs to theirs)) Column {
        Text(stringResource(heading), style = MaterialTheme.typography.labelLarge)
        Text(details.name, style = MaterialTheme.typography.bodyLarge)
        Details(details)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button({ onChoose(true) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.keep_mine)) }
        OutlinedButton({ onChoose(false) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.keep_theirs)) }
    }
}

@Composable
fun ChildFormScreen(app: TenaApp, id: String?, onBack: () -> Unit, onSaved: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var age by rememberSaveable { mutableStateOf("") }
    var female by rememberSaveable { mutableStateOf(true) }
    var caregiver by rememberSaveable { mutableStateOf("") }
    var village by rememberSaveable { mutableStateOf("") }
    var savedBirthDate by rememberSaveable { mutableStateOf<String?>(null) }
    var loaded by rememberSaveable { mutableStateOf(id == null) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (!loaded && id != null) app.repository.dao.child(id)?.parsed()?.let {
            name = it.name; female = it.female; caregiver = it.caregiver; village = it.village
            savedBirthDate = it.birthDate; age = ageInMonths(it.birthDate).toString()
            loaded = true
        }
    }
    val months = age.toIntOrNull()?.takeIf { it in 0..59 }

    Scaffold(
        topBar = { ScreenBar(stringResource(if (id == null) R.string.add_child else R.string.edit), onBack) },
        bottomBar = {
            Button(
                onClick = {
                    checked = true
                    if (name.isBlank() || months == null) return@Button
                    saving = true
                    // An unchanged age keeps the stored date, so editing a name does not shift the birthday.
                    val birth = savedBirthDate?.takeIf { ageInMonths(it) == months } ?: LocalDate.now().minusMonths(months.toLong()).toString()
                    scope.launch { onSaved(app.repository.saveChild(id, ChildDetails(name.trim(), female, birth, caregiver.trim(), village.trim()))) }
                },
                enabled = loaded && !saving,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp).heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.save)) }
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
            OutlinedTextField(
                name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name)) }, singleLine = true, keyboardOptions = words,
                isError = checked && name.isBlank(),
                supportingText = if (checked && name.isBlank()) { { Text(stringResource(R.string.name_needed)) } } else null,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                listOf(true to R.string.girl, false to R.string.boy).forEachIndexed { i, (value, text) ->
                    SegmentedButton(female == value, { female = value }, SegmentedButtonDefaults.itemShape(i, 2), Modifier.heightIn(min = 48.dp)) { Text(stringResource(text)) }
                }
            }
            NumberField(R.string.age_months, age, { age = it }, error = if (checked && months == null) stringResource(R.string.age_needed) else null)
            OutlinedTextField(caregiver, { caregiver = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.caregiver)) }, singleLine = true, keyboardOptions = words)
            OutlinedTextField(village, { village = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.village)) }, singleLine = true, keyboardOptions = words)
        }
    }
}

package no.healthlog.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import no.healthlog.app.data.HealthDay
import no.healthlog.app.screenshot.ParsedScreenshot
import no.healthlog.app.screenshot.ScreenshotDay
import no.healthlog.app.ui.SubPage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Feltene som kan rettes i oversikten. */
private enum class ImportField(val isDaytime: Boolean) {
    SLEEP_SCORE(false), HRV(false), STRESS(true), BODY_BATTERY(true)
}

/**
 * Oversikten etter at skjermbilder er lest: én rad per dag med tallene som ble funnet,
 * og hva som lå der fra før når det er noe annet. Trykk på et tall for å rette det eller
 * fylle inn et som tekstgjenkjenningen ikke fant. Du velger hvilke dager som lagres.
 */
@Composable
fun ScreenshotImportPage(
    found: List<ScreenshotDay>,
    unreadable: Int,
    existing: List<HealthDay>,
    onSave: (List<ScreenshotDay>) -> Unit,
    onCancel: () -> Unit
) {
    val today = LocalDate.now()
    var rows by remember(found) { mutableStateOf(found) }
    var selected by remember(found) { mutableStateOf(found.map { it.date }.toSet()) }
    // Stress og Body Battery for i dag er ikke ferdige før dagen er over, og tas bare med
    // når du ber om det.
    var includeUnfinished by remember(found) { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<LocalDate, ImportField>?>(null) }
    val byDate = remember(existing) { existing.associateBy { it.date } }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE d. MMM", Locale.getDefault()) }
    // Et felt vises for alle dagene så snart én dag har det, så et tall som ikke ble
    // lest står som "–" og kan fylles inn.
    val fields = ImportField.entries.filter { f -> found.any { it.has(f) } }
    val save = {
        onSave(
            rows.filter { it.date in selected }
                .map { if (it.date == today && !includeUnfinished) it.withoutDaytimeValues() else it }
        )
    }

    SubPage(
        title = stringResource(R.string.screenshot_title),
        onBack = onCancel,
        actions = {
            TextButton(onClick = save, enabled = selected.isNotEmpty()) {
                Text(stringResource(R.string.action_save))
            }
        }
    ) { padding ->
        editing?.let { (date, field) ->
            val day = rows.first { it.date == date }
            EditImportValueDialog(
                field = field,
                day = day,
                onDone = { updated ->
                    rows = rows.map { if (it.date == date) updated else it }
                    editing = null
                },
                onCancel = { editing = null }
            )
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.screenshot_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (unreadable > 0) {
                Text(
                    stringResource(R.string.screenshot_unreadable, unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            rows.forEach { day ->
                val old = byDate[day.date.toString()]
                val checked = day.date in selected
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { selected = if (it) selected + day.date else selected - day.date }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                day.date.format(dateFormat).replaceFirstChar { it.titlecase(Locale.getDefault()) },
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                            val unfinished = day.date == today && day.hasDaytimeValues
                            fields.forEach { field ->
                                val (text, highlight) = valueLine(field, day, old)
                                val leftOut = unfinished && !includeUnfinished && field.isDaytime
                                Text(
                                    if (leftOut) stringResource(R.string.screenshot_left_out, text) else text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when {
                                        leftOut -> MaterialTheme.colorScheme.onSurfaceVariant
                                        highlight == Highlight.MISSING -> MaterialTheme.colorScheme.error
                                        highlight == Highlight.REPLACES -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { editing = day.date to field }
                                        .padding(vertical = 4.dp)
                                )
                            }
                            if (unfinished) {
                                Text(
                                    stringResource(R.string.screenshot_unfinished),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilterChip(
                                    selected = includeUnfinished,
                                    onClick = { includeUnfinished = !includeUnfinished },
                                    label = { Text(stringResource(R.string.screenshot_include_unfinished)) }
                                )
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.screenshot_tap_to_edit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = save, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.screenshot_save_days, selected.size))
            }
        }
    }
}

private enum class Highlight { NONE, REPLACES, MISSING }

private fun ScreenshotDay.has(field: ImportField) = when (field) {
    ImportField.SLEEP_SCORE -> sleepScore != null
    ImportField.HRV -> hrvMs != null
    ImportField.STRESS -> stress != null
    ImportField.BODY_BATTERY -> bodyBatteryMax != null || bodyBatteryMin != null
}

@Composable
private fun valueLine(field: ImportField, day: ScreenshotDay, old: HealthDay?): Pair<String, Highlight> {
    val was = stringResource(R.string.screenshot_was)
    val keeps = stringResource(R.string.screenshot_keeps)
    fun line(label: String, value: String?, oldValue: String?): Pair<String, Highlight> = when {
        // Et tall som mangler på bildet rører ikke det som er lagret fra før.
        value == null && oldValue != null -> "$label: – ($keeps $oldValue)" to Highlight.NONE
        value == null || "–" in value -> "$label: ${value ?: "–"}" to Highlight.MISSING
        oldValue != null && oldValue != value -> "$label: $value ($was $oldValue)" to Highlight.REPLACES
        else -> "$label: $value" to Highlight.NONE
    }
    return when (field) {
        ImportField.SLEEP_SCORE -> line(
            stringResource(R.string.metric_label_sleep_score), day.sleepScore?.toString(), old?.sleepScore?.toString()
        )
        ImportField.HRV -> line(
            stringResource(R.string.metric_label_hrv), day.hrvMs?.let { "${it.toInt()} ms" }, old?.hrvMs?.let { "${it.toInt()} ms" }
        )
        ImportField.STRESS -> line(stringResource(R.string.metric_label_stress), day.stress?.toString(), old?.stress?.toString())
        ImportField.BODY_BATTERY -> line(
            stringResource(R.string.metric_label_body_battery),
            if (day.bodyBatteryMax == null && day.bodyBatteryMin == null) null
            else "${day.bodyBatteryMax ?: "–"} / ${day.bodyBatteryMin ?: "–"}",
            old?.bodyBatteryMax?.let { "$it / ${old.bodyBatteryMin ?: "–"}" }
        )
    }
}

/** Rett eller fyll inn ett tall (Body Battery: høyt og lavt). Tomt felt = tallet lagres ikke. */
@Composable
private fun EditImportValueDialog(
    field: ImportField,
    day: ScreenshotDay,
    onDone: (ScreenshotDay) -> Unit,
    onCancel: () -> Unit
) {
    val initial = when (field) {
        ImportField.SLEEP_SCORE -> day.sleepScore
        ImportField.HRV -> day.hrvMs?.toInt()
        ImportField.STRESS -> day.stress
        ImportField.BODY_BATTERY -> day.bodyBatteryMax
    }
    var first by remember { mutableStateOf(initial?.toString() ?: "") }
    var low by remember { mutableStateOf(day.bodyBatteryMin?.toString() ?: "") }
    val max = if (field == ImportField.HRV) 250 else 100
    val firstValue = first.trim().toIntOrNull()
    val lowValue = low.trim().toIntOrNull()
    val firstOk = first.isBlank() || (firstValue != null && firstValue in 0..max)
    val lowOk = field != ImportField.BODY_BATTERY || low.isBlank() || (lowValue != null && lowValue in 0..100)
    val label = stringResource(
        when (field) {
            ImportField.SLEEP_SCORE -> R.string.metric_label_sleep_score
            ImportField.HRV -> R.string.metric_label_hrv
            ImportField.STRESS -> R.string.metric_label_stress
            ImportField.BODY_BATTERY -> R.string.metric_label_body_battery
        }
    )

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.screenshot_edit_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    first, { first = it.filter(Char::isDigit).take(3) },
                    label = { Text(if (field == ImportField.BODY_BATTERY) stringResource(R.string.screenshot_bb_high) else label) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = !firstOk
                )
                if (field == ImportField.BODY_BATTERY) {
                    OutlinedTextField(
                        low, { low = it.filter(Char::isDigit).take(3) },
                        label = { Text(stringResource(R.string.screenshot_bb_low)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = !lowOk
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = firstOk && lowOk,
                onClick = {
                    onDone(
                        when (field) {
                            ImportField.SLEEP_SCORE -> day.copy(sleepScore = firstValue)
                            ImportField.HRV -> day.copy(hrvMs = firstValue?.toDouble())
                            ImportField.STRESS -> day.copy(stress = firstValue)
                            ImportField.BODY_BATTERY -> day.copy(bodyBatteryMax = firstValue, bodyBatteryMin = lowValue)
                        }
                    )
                }
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/**
 * Stresslisten har bare et tall per dag. Uten overskriften på bildet kan tallene like gjerne
 * være noe annet (hvilepuls), så her må du bekrefte før de tas med.
 */
@Composable
fun ScreenshotGuessDialog(guess: ParsedScreenshot, onAnswer: (Boolean) -> Unit) {
    val sample = guess.days.filter { it.stress != null }.sortedByDescending { it.date }.take(4)
    AlertDialog(
        // Må besvares - å lukke ved et uhell ville kastet bildet uten beskjed.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.screenshot_guess_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.screenshot_guess_body))
                Text(
                    sample.joinToString("\n") { "${it.date.format(shortDateFormatter)}: ${it.stress}" },
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(R.string.screenshot_guess_yes)) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.screenshot_guess_no)) } }
    )
}

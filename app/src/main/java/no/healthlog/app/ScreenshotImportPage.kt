package no.healthlog.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import no.healthlog.app.data.HealthDay
import no.healthlog.app.screenshot.ScreenshotDay
import no.healthlog.app.ui.SubPage
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Oversikten etter at skjermbilder er lest: én rad per dag med tallene som ble funnet,
 * og hva som lå der fra før når det er noe annet. Du velger hvilke dager som lagres.
 */
@Composable
fun ScreenshotImportPage(
    found: List<ScreenshotDay>,
    unreadable: Int,
    existing: List<HealthDay>,
    onSave: (List<ScreenshotDay>) -> Unit,
    onCancel: () -> Unit
) {
    var selected by remember(found) { mutableStateOf(found.map { it.date }.toSet()) }
    val byDate = remember(existing) { existing.associateBy { it.date } }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE d. MMM", Locale.getDefault()) }

    SubPage(
        title = stringResource(R.string.screenshot_title),
        onBack = onCancel,
        actions = {
            TextButton(onClick = { onSave(found.filter { it.date in selected }) }, enabled = selected.isNotEmpty()) {
                Text(stringResource(R.string.action_save))
            }
        }
    ) { padding ->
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
            found.forEach { day ->
                val old = byDate[day.date.toString()]
                val checked = day.date in selected
                Card(
                    Modifier.fillMaxWidth().clickable {
                        selected = if (checked) selected - day.date else selected + day.date
                    }
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { selected = if (it) selected + day.date else selected - day.date }
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                day.date.format(dateFormat).replaceFirstChar { it.titlecase(Locale.getDefault()) },
                                fontWeight = FontWeight.SemiBold
                            )
                            valueLines(day, old).forEach { (text, replaces) ->
                                Text(
                                    text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (replaces) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
            Button(
                onClick = { onSave(found.filter { it.date in selected }) },
                enabled = selected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.screenshot_save_days, selected.size))
            }
        }
    }
}

/** Én linje per måling som ble funnet; true = den erstatter en annen verdi som lå der. */
@Composable
private fun valueLines(day: ScreenshotDay, old: HealthDay?): List<Pair<String, Boolean>> {
    val was = stringResource(R.string.screenshot_was)
    fun line(label: String, value: String, oldValue: String?): Pair<String, Boolean> {
        val replaces = oldValue != null && oldValue != value
        return (if (replaces) "$label: $value ($was $oldValue)" else "$label: $value") to replaces
    }
    return listOfNotNull(
        day.sleepScore?.let { line(stringResource(R.string.metric_label_sleep_score), it.toString(), old?.sleepScore?.toString()) },
        // Søvnlengde lagres bare der Health Connect ikke har gitt den (se HealthViewModel).
        day.sleepMinutes?.takeIf { old?.sleepMinutes == null }?.let {
            line(stringResource(R.string.metric_label_sleep), formatDuration(it), null)
        },
        day.hrvMs?.let { line(stringResource(R.string.metric_label_hrv), "${it.toInt()} ms", old?.hrvMs?.let { o -> "${o.toInt()} ms" }) },
        day.stress?.let { line(stringResource(R.string.metric_label_stress), it.toString(), old?.stress?.toString()) },
        if (day.bodyBatteryMax != null || day.bodyBatteryMin != null) {
            line(
                stringResource(R.string.metric_label_body_battery),
                "${day.bodyBatteryMax ?: "–"} / ${day.bodyBatteryMin ?: "–"}",
                old?.bodyBatteryMax?.let { "$it / ${old.bodyBatteryMin ?: "–"}" }
            )
        } else null
    )
}

package no.healthlog.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.healthlog.app.coach.ManualMetric
import no.healthlog.app.coach.MissingDay
import no.healthlog.app.ui.ListCard
import no.healthlog.app.ui.NavRow
import no.healthlog.app.ui.SubPage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun manualMetricLabel(metric: ManualMetric): String = stringResource(
    when (metric) {
        ManualMetric.SLEEP_SCORE -> R.string.metric_label_sleep_score
        ManualMetric.HRV -> R.string.metric_label_hrv
        ManualMetric.STRESS -> R.string.metric_label_stress
        ManualMetric.BODY_BATTERY -> R.string.metric_label_body_battery
    }
)

/** "5 dager mangler tall" med hvilke målinger det gjelder - inngangen til listen på I dag. */
@Composable
fun MissingDaysRow(missing: List<MissingDay>, onClick: () -> Unit) {
    val metrics = ManualMetric.entries.filter { m -> missing.any { m in it.metrics } }
    ListCard {
        NavRow(
            title = pluralStringResource(R.plurals.missing_days_title, missing.size, missing.size),
            subtitle = metrics.map { manualMetricLabel(it) }.joinToString(", "),
            onClick = onClick,
            showDivider = false
        )
    }
}

/**
 * Hullene de siste to ukene. Raskest fylles de med skjermbilder av ukeslistene i Garmin
 * Connect; trykk på en dag for å skrive inn tallene selv.
 */
@Composable
fun MissingDaysPage(
    missing: List<MissingDay>,
    onPickScreenshots: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onBack: () -> Unit
) {
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE d. MMM", Locale.getDefault()) }
    SubPage(title = stringResource(R.string.missing_page_title), onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (missing.isEmpty()) {
                Text(stringResource(R.string.missing_none), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(
                    stringResource(R.string.missing_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onPickScreenshots, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.missing_pick_screenshots))
                }
                ListCard {
                    missing.forEachIndexed { index, day ->
                        NavRow(
                            title = day.date.format(dateFormat).replaceFirstChar { it.titlecase(Locale.getDefault()) },
                            subtitle = ManualMetric.entries.filter { it in day.metrics }.map { manualMetricLabel(it) }.joinToString(", "),
                            onClick = { onOpenDay(day.date) },
                            showDivider = index < missing.lastIndex
                        )
                    }
                }
            }
        }
    }
}

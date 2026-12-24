package no.healthlog.app.coach

import no.healthlog.app.data.HealthDay
import java.time.LocalDate

/** Målingene Garmin ikke deler automatisk - de må registreres eller leses fra skjermbilder. */
enum class ManualMetric { SLEEP_SCORE, HRV, STRESS, BODY_BATTERY }

data class MissingDay(val date: LocalDate, val metrics: Set<ManualMetric>)

/** Hvor langt bakover vi leter etter hull, og hvor mye som skal til før en måling regnes som "i bruk". */
private const val MISSING_WINDOW_DAYS = 14
private const val TRACKED_WINDOW_DAYS = 90L
private const val TRACKED_MIN_DAYS = 3

private fun HealthDay.has(metric: ManualMetric): Boolean = when (metric) {
    ManualMetric.SLEEP_SCORE -> sleepScore != null
    ManualMetric.HRV -> hrvMs != null
    ManualMetric.STRESS -> stress != null
    ManualMetric.BODY_BATTERY -> bodyBatteryMax != null && bodyBatteryMin != null
}

/**
 * Dagene de siste to ukene som mangler tall du ellers pleier å registrere, nyeste først.
 * Dagen i dag er ikke med (den er ikke ferdig), og målinger du aldri bruker er heller ikke
 * det - uten HRV-klokke skal ikke appen mase om HRV.
 */
fun missingDays(allDays: List<HealthDay>, today: LocalDate): List<MissingDay> {
    val byDate = byDate(allDays)
    val firstDay = byDate.keys.minOrNull() ?: return emptyList()
    val recent = byDate.filterKeys { !it.isBefore(today.minusDays(TRACKED_WINDOW_DAYS)) }.values
    val tracked = ManualMetric.entries.filter { metric -> recent.count { it.has(metric) } >= TRACKED_MIN_DAYS }
    if (tracked.isEmpty()) return emptyList()

    return (1L..MISSING_WINDOW_DAYS).map { today.minusDays(it) }
        .filter { !it.isBefore(firstDay) }
        .mapNotNull { date ->
            val day = byDate[date]
            val missing = tracked.filter { day == null || !day.has(it) }.toSet()
            if (missing.isEmpty()) null else MissingDay(date, missing)
        }
}

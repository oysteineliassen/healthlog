package no.healthlog.app.garmin

import java.time.LocalDate

/** Så mange dager henter hver synk uansett: Garmin kan levere skritt og søvn forsinket. */
private const val NORMAL_DAYS = 3L
/** Health Connect gir bare ut de siste 30 dagene; første dag brukes til å få med hele natten. */
private const val MAX_DAYS = 29L

/**
 * Første dag synken skal hente. Vanligvis de tre siste dagene, men har det gått lengre tid
 * siden [lastSync], hentes alt siden da - ellers blir dagene imellom stående tomme for
 * alltid. Uten [lastSync] hentes så langt tilbake som mulig.
 */
internal fun syncStartDate(lastSync: LocalDate?, today: LocalDate): LocalDate {
    val normal = today.minusDays(NORMAL_DAYS - 1)
    val oldest = today.minusDays(MAX_DAYS - 1)
    val sinceLast = lastSync?.minusDays(NORMAL_DAYS - 1) ?: oldest
    return minOf(normal, sinceLast).coerceAtLeast(oldest)
}

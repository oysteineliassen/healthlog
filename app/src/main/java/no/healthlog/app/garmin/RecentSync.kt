package no.healthlog.app.garmin

import android.content.Context
import com.google.firebase.crashlytics.FirebaseCrashlytics
import no.healthlog.app.data.HealthRepository
import java.time.LocalDate

private const val PREFS_NAME = "healthlog_prefs"
/** Tas ikke med i sikkerhetskopien (se BackupSerializer): en ny telefon skal hente alt. */
private const val KEY_LAST_SYNC = "hc_last_sync_date"

/** Synken som både appen og bakgrunnsjobben bruker. Forutsetter at tillatelsene er gitt. */
suspend fun syncRecentDays(
    context: Context,
    manager: HealthConnectManager,
    repo: HealthRepository,
    today: LocalDate = LocalDate.now()
) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val lastSync = prefs.getString(KEY_LAST_SYNC, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val start = syncStartDate(lastSync, today)
    val normalStart = syncStartDate(today, today)

    suspend fun pull(from: LocalDate) {
        // Leser fra dagen før: en natt som startet før [from] mangler ellers i svaret, og
        // en ettermiddagslur kunne da blitt lagret som hele søvnen.
        manager.readRange(from.minusDays(1), today)
            .filterKeys { !it.isBefore(from) }
            .forEach { (date, snapshot) -> repo.upsertSnapshot(date.toString(), snapshot) }
    }

    try {
        pull(start)
    } catch (e: Exception) {
        if (start == normalStart) throw e
        // Den lange hentingen feilet: ta i hvert fall de siste dagene nå, og prøv resten
        // igjen neste gang (datoen under settes ikke).
        FirebaseCrashlytics.getInstance().recordException(e)
        pull(normalStart)
        return
    }
    prefs.edit().putString(KEY_LAST_SYNC, today.toString()).apply()
}

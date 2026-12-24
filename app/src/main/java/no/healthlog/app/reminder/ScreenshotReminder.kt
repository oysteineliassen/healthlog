package no.healthlog.app.reminder

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.crashlytics.FirebaseCrashlytics
import no.healthlog.app.MainActivity
import no.healthlog.app.R
import no.healthlog.app.coach.missingDays
import no.healthlog.app.data.AppDatabase
import no.healthlog.app.data.HealthRepository
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

private const val WORK_NAME = "screenshot_weekly_reminder"
private const val PREFS_NAME = "healthlog_prefs"
// Prefikset er unntatt fra sikkerhetskopien (se BackupSerializer), som de andre varslene.
private const val KEY_ENABLED = "screenshot_reminder_enabled"
private const val KEY_LAST_SENT = "screenshot_reminder_last_sent"
private const val NOTIFICATION_ID = 1006
// Før ukeoppsummeringen (19:00), så tallene rekker å komme med i den.
private val SEND_TIME: LocalTime = LocalTime.of(18, 0)

/**
 * Søndagsvarsel om å ta ukens skjermbilder i Garmin Connect. På som standard, men sendes
 * bare når det faktisk mangler tall du pleier å registrere (se missingDays) - den som ikke
 * bruker dem, eller har alt på plass, hører ingenting.
 */
object ScreenshotReminder {

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) ensureScheduled(context) else WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /** Kalles når appen starter. Gjør ingenting hvis varselet alt er planlagt eller slått av. */
    fun ensureScheduled(context: Context) {
        if (!isEnabled(context)) return
        val now = LocalDateTime.now()
        var next = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(SEND_TIME)
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        val request = PeriodicWorkRequestBuilder<ScreenshotReminderWorker>(Duration.ofDays(7))
            .setInitialDelay(Duration.between(now, next))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class ScreenshotReminderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        remindIfNeeded()
        Result.success()
    } catch (e: Exception) {
        FirebaseCrashlytics.getInstance().recordException(e)
        Result.retry()
    }

    private suspend fun remindIfNeeded() {
        val context = applicationContext
        if (!ScreenshotReminder.isEnabled(context)) return

        val today = LocalDate.now()
        val weekEnd = when (today.dayOfWeek) {
            DayOfWeek.SUNDAY -> today
            DayOfWeek.MONDAY -> today.minusDays(1) // utsatt av batterisparing
            else -> return
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_LAST_SENT, null) == weekEnd.toString()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val repo = HealthRepository(AppDatabase.getInstance(context).healthDayDao())
        val count = missingDays(repo.getAllOnce(), today).size
        if (count == 0) return

        ensureReminderChannel(context)
        val open = PendingIntent.getActivity(
            context,
            8,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_MISSING, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = context.resources.getQuantityString(R.plurals.screenshot_reminder_text, count, count)
        val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.screenshot_reminder_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        prefs.edit().putString(KEY_LAST_SENT, weekEnd.toString()).apply()
    }
}

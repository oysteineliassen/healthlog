package no.healthlog.app

import no.healthlog.app.export.TallerkenDay
import android.content.ClipData
import android.content.ClipboardManager
import no.healthlog.app.coach.AiCoachPreferences
import no.healthlog.app.coach.FastingPeriod
import no.healthlog.app.coach.FastingPreferences
import no.healthlog.app.backup.SettingsBackup
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import no.healthlog.app.garmin.decodeFit
import no.healthlog.app.garmin.extractFitFiles
import no.healthlog.app.garmin.summarizeGarminFiles
import no.healthlog.app.screenshot.ParsedScreenshot
import no.healthlog.app.screenshot.ScreenshotDay
import no.healthlog.app.screenshot.ScreenshotOcr
import no.healthlog.app.screenshot.mergeScreenshotDays
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.ZoneId
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import no.healthlog.app.data.*
import no.healthlog.app.garmin.HealthConnectDaySnapshot
import no.healthlog.app.garmin.HealthConnectManager
import no.healthlog.app.garmin.syncRecentDays
import no.healthlog.app.garmin.upsertSnapshot
import no.healthlog.app.widget.HealthWidgetProvider
import java.time.LocalDate

/** Øvre grense per valgt fil - en dagseksport er under 100 kB, hele kontoen kan være flere GB. */
private const val GARMIN_MAX_FILE_BYTES = 100L * 1024 * 1024

private fun readCapped(input: InputStream, maxBytes: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
        if (out.size() > maxBytes) throw IllegalArgumentException("Filen er for stor (over ${maxBytes / 1024 / 1024} MB)")
    }
    return out.toByteArray()
}

class HealthViewModel(
    private val repo: HealthRepository,
    private val appContext: Context,
    private val healthConnectManager: HealthConnectManager
) : ViewModel() {
    val days =
        repo.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var message by mutableStateOf<String?>(null)
        private set

    /** Kopi av raden som sist ble slettet, slik at UI kan tilby en "Angre"-handling. */
    var lastDeletedDay by mutableStateOf<HealthDay?>(null)
        private set

    var themeMode by mutableStateOf(ThemePreferences.get(appContext))
        private set

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        ThemePreferences.set(appContext, mode)
    }

    /**
     * Fanger uventede feil (f.eks. disk full, I/O-feil) i stedet for å la appen krasje.
     * Brukes av alle viewModelScope-kallene under, bortsett fra importBackup som allerede
     * har sin egen, mer spesifikke feilhåndtering.
     */
    private fun safeLaunch(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                FirebaseCrashlytics.getInstance().recordException(e)
                message = appContext.getString(R.string.error_generic, e.message ?: e::class.simpleName)
            }
        }
    }

    fun exportBackupJson(): String =
        healthDaysToJson(days.value, SettingsBackup.export(appContext))

    fun exportCsv(): String =
        healthDaysToCsv(days.value)

    /**
     * Leser valgte Garmin-filer (.zip fra "Eksporter" i Garmin Connect, eller enkelt-
     * .fit-filer) og fletter dataene inn. Kjører utenfor hovedtråden - en zip kan
     * inneholde mange filer.
     */
    fun importGarminFiles(uris: List<Uri>) {
        safeLaunch {
            val days = withContext(Dispatchers.IO) {
                val fitFiles = uris.flatMap { uri ->
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
                        readCapped(input, GARMIN_MAX_FILE_BYTES)
                    } ?: return@flatMap emptyList()
                    extractFitFiles(bytes)
                }
                val decoded = fitFiles.mapNotNull { runCatching { decodeFit(it) }.getOrNull() }
                summarizeGarminFiles(decoded, ZoneId.systemDefault())
            }
            if (days.isEmpty()) {
                message = appContext.getString(R.string.garmin_import_none)
                return@safeLaunch
            }
            val count = repo.importGarminDays(days)
            message = appContext.getString(R.string.garmin_import_done, count)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    /** Dagene som ble lest fra Garmin-skjermbilder og venter på at du godkjenner dem. */
    var screenshotImport by mutableStateOf<List<ScreenshotDay>?>(null)
        private set
    var screenshotImportBusy by mutableStateOf(false)
        private set
    /** Et bilde uten overskrift som ser ut som stresslisten, og venter på svar fra deg. */
    var screenshotGuess by mutableStateOf<ParsedScreenshot?>(null)
        private set
    private var readScreenshots = emptyList<ParsedScreenshot>()
    private var unansweredGuesses = emptyList<ParsedScreenshot>()

    /** Antall bilder der appen ikke kjente igjen en Garmin-liste. */
    var screenshotUnreadable by mutableStateOf(0)
        private set

    /**
     * Hurtigregistrering: leser ukeslistene fra Garmin Connect (Søvn, Pulsvariasjon,
     * Stress, Body Battery) på skjermbildene og viser dem for godkjenning før lagring.
     */
    fun importScreenshots(uris: List<Uri>) {
        if (uris.isEmpty()) return
        screenshotImportBusy = true
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    uris.map { uri -> ScreenshotOcr.readScreenshot(appContext, uri) }
                }
                readScreenshots = parsed.filterNot { it.isGuess }
                unansweredGuesses = parsed.filter { it.isGuess }
                continueScreenshotImport()
            } catch (e: Exception) {
                FirebaseCrashlytics.getInstance().recordException(e)
                message = appContext.getString(R.string.screenshot_ocr_failed, e.message ?: e::class.simpleName)
            } finally {
                screenshotImportBusy = false
            }
        }
    }

    /** Spør om ett usikkert bilde om gangen, og viser oversikten når alle er avklart. */
    private fun continueScreenshotImport() {
        screenshotGuess = unansweredGuesses.firstOrNull()
        if (screenshotGuess != null) return

        screenshotUnreadable = readScreenshots.count { p -> p.screen == null || p.days.all { it.isEmpty } }
        val merged = mergeScreenshotDays(readScreenshots)
        if (merged.all { it.isEmpty }) {
            message = appContext.getString(R.string.screenshot_none_found)
        } else {
            screenshotImport = merged
        }
    }

    /** Svaret på "Er dette stresslisten?". Nei = bildet regnes som ikke gjenkjent. */
    fun answerScreenshotGuess(isCorrect: Boolean) {
        val guess = unansweredGuesses.firstOrNull() ?: return
        unansweredGuesses = unansweredGuesses.drop(1)
        readScreenshots = readScreenshots + if (isCorrect) guess else ParsedScreenshot(null, emptyList())
        continueScreenshotImport()
    }

    fun cancelScreenshotImport() {
        screenshotImport = null
    }

    /**
     * Lagrer de valgte dagene. Tall som mangler på bildet lar det som er lagret være.
     * Søvnlengde fylles bare inn der Health Connect ikke allerede har gitt den.
     */
    fun saveScreenshotImport(selected: List<ScreenshotDay>) {
        screenshotImport = null
        val withValues = selected.filterNot { it.isEmpty }
        if (withValues.isEmpty()) return
        safeLaunch {
            withValues.forEach { d ->
                val date = d.date.toString()
                repo.modify(date) { old -> d.applyTo(old) }
            }
            message = appContext.getString(R.string.screenshot_saved, withValues.size)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    fun importBackup(json: String) {
        viewModelScope.launch {
            try {
                val parsed = jsonToHealthDays(json)
                val count = repo.importBackup(parsed)
                val settings = jsonToBackupSettings(json)
                SettingsBackup.restore(appContext, settings)
                message = appContext.getString(
                    if (settings.isEmpty()) R.string.backup_restored else R.string.backup_restored_with_settings,
                    count
                )
            } catch (e: Exception) {
                FirebaseCrashlytics.getInstance().recordException(e)
                message = appContext.getString(R.string.backup_read_failed, e.message)
            }
        }
    }

    /** Lagrer skjemaet for [date] - bare feltene du har endret (se applyDayForm). */
    fun saveDayForm(date: String, baseline: DayForm, form: DayForm, confirmsHabits: Boolean) {
        safeLaunch {
            repo.modify(date) { old -> applyDayForm(old, date, baseline, form, confirmsHabits) }
            message = appContext.getString(R.string.saved)
            HealthWidgetProvider.requestUpdate(appContext)

            // Deler vekt tilbake til Health Connect bare når den ble endret nå. Feiler stille
            // (manglende tillatelse, Health Connect utilgjengelig osv.) - den lokale lagringen
            // over skal aldri påvirkes av det.
            val weight = form.weightValue
            if (weight != null && weight != baseline.weightValue) {
                runCatching { healthConnectManager.writeWeight(LocalDate.parse(date), weight) }
            }
        }
    }

    /** Når synk-ved-åpning sist faktisk kjørte - hindrer ny synk ved hvert eneste app-bytte. */
    private var lastOpenSyncMillis = 0L

    /** Fasteperiodene (lagret i innstillingene) - observerbar så kortene oppdateres. */
    var fastingPeriods by mutableStateOf(FastingPreferences.get(appContext))
        private set

    fun addFastingPeriod(period: FastingPeriod) {
        val updated = (fastingPeriods.filterNot { it.start == period.start } + period).sortedBy { it.start }
        FastingPreferences.set(appContext, updated)
        fastingPeriods = updated
        applyFastingPeriods()
    }

    fun removeFastingPeriod(period: FastingPeriod) {
        val updated = fastingPeriods - period
        FastingPreferences.set(appContext, updated)
        fastingPeriods = updated
        // Fjern faste-markeringen som perioden satte (dager du har valgt noe annet på røres ikke).
        safeLaunch {
            period.dates().filter { date -> updated.none { date in it } }.forEach { date ->
                repo.modify(date.toString()) { day ->
                    day?.takeIf { it.nutritionLevel == NutritionLevel.FASTING }?.copy(nutritionLevel = null)
                }
            }
        }
    }

    /**
     * Markerer dagene i fasteperiodene som "Faste" (kosthold) fram til og med i dag, så
     * de holdes utenfor normalen i coachen. Framtidige dager markeres når de kommer.
     * Dager der du selv har valgt et annet kosthold endres ikke.
     */
    fun applyFastingPeriods() {
        val today = LocalDate.now()
        safeLaunch {
            fastingPeriods.flatMap { it.dates() }.filter { !it.isAfter(today) }.forEach { date ->
                repo.modify(date.toString()) { day ->
                    when {
                        day == null -> HealthDay(date = date.toString(), nutritionLevel = NutritionLevel.FASTING)
                        day.nutritionLevel == null -> day.copy(nutritionLevel = NutritionLevel.FASTING)
                        else -> null
                    }
                }
            }
        }
    }

    /** Fra søndagsvarselet: kopier ukens AI-prompt (alle data lest direkte, ikke fra UI-tilstanden). */
    fun copyAiPromptToClipboard() {
        safeLaunch {
            val all = repo.getAllOnce()
            val prompt = buildAiPromptForApp(appContext, all, AiCoachPreferences.getPeriodDays(appContext))
            appContext.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("HealthLog AI-prompt", prompt))
            message = appContext.getString(R.string.ai_coach_prompt_copied)
        }
    }

    /** Diagnose av skritt-dataene for en dag (se HealthConnectManager.stepsDiagnostics). */
    var stepsDiagnostics by mutableStateOf<String?>(null)
        private set

    fun loadStepsDiagnostics(date: LocalDate) {
        safeLaunch { stepsDiagnostics = healthConnectManager.stepsDiagnostics(date) }
    }

    fun clearStepsDiagnostics() {
        stepsDiagnostics = null
    }

    /** Tallerken-eksport: egne vekt- og midjemål fra databasen vinner over Health Connect. */
    suspend fun buildTallerkenJson(): String {
        val manual = repo.getAllOnce()
            .filter { it.weightKg != null || it.waistCm != null }
            .mapNotNull { d ->
                runCatching { LocalDate.parse(d.date) }.getOrNull()?.let { TallerkenDay(it, weightKg = d.weightKg, waistCm = d.waistCm) }
            }
        return healthConnectManager.buildTallerkenExport(manual)
    }

    /**
     * Måling fra Huawei-vekta (scale/ScaleScreen): vekt og eventuelt fettprosent på dagens
     * rad, slik manuell registrering gjør. Feltene merkes som manuelt satt, så en senere
     * Health Connect-synk ikke overskriver dem, og vekta deles til Health Connect.
     */
    fun saveScaleReading(weightKg: Float, fatPercent: Float?) {
        safeLaunch {
            val date = LocalDate.now().toString()
            // Avrundet til én desimal, slik vekta viser det (Float -> Double gir ellers 82.30000305).
            val weight = Math.round(weightKg * 10.0) / 10.0
            val fat = fatPercent?.let { Math.round(it * 10.0) / 10.0 }
            repo.modify(date) { old ->
                val overrides = old.manualOverrideSet() + setOfNotNull("weightKg", "bodyFatPercent".takeIf { fat != null })
                (old ?: HealthDay(date = date)).copy(
                    weightKg = weight,
                    bodyFatPercent = fat ?: old?.bodyFatPercent,
                    manualOverrides = overrides.toManualOverridesString()
                )
            }
            message = appContext.getString(R.string.scale_saved)
            HealthWidgetProvider.requestUpdate(appContext)
            runCatching { healthConnectManager.writeWeight(LocalDate.parse(date), weight) }
        }
    }

    /**
     * Stille synk av de siste dagene når appen åpnes/kommer i forgrunnen, slik at tallene
     * alltid er ferske når du ser på dem - uavhengig av når bakgrunnsjobben sist kjørte
     * (den har ingen fast tid, se HealthConnectSyncWorker). Gjør ingenting uten tillatelser,
     * viser ingen melding, og kjører maks hvert 10. minutt.
     */
    fun syncRecentOnOpen() {
        applyFastingPeriods()
        val now = System.currentTimeMillis()
        if (now - lastOpenSyncMillis < 10 * 60 * 1000L) return
        lastOpenSyncMillis = now
        viewModelScope.launch {
            try {
                if (!healthConnectManager.isAvailable()) return@launch
                if (!healthConnectManager.hasAllPermissions()) return@launch
                pullRecentDays()
            } catch (e: Exception) {
                FirebaseCrashlytics.getInstance().recordException(e)
                lastOpenSyncMillis = 0L // prøv igjen neste gang appen åpnes
            }
        }
    }

    /** true mens dra-ned-for-å-oppdatere henter data - styrer spinneren øverst. */
    var isRefreshing by mutableStateOf(false)
        private set

    /** Økes etter hver vellykket oppdatering, slik at kort som henter sine egne data
     * direkte fra Health Connect (f.eks. pulsgrafen på I dag) vet at de skal laste på nytt. */
    var refreshCount by mutableStateOf(0)
        private set

    /**
     * Dra ned for å oppdatere. Samme henting som ved åpning, men uten 10-minutters-
     * sperren, og med tilbakemelding hvis tilgang mangler eller noe feiler - her har
     * brukeren aktivt bedt om det, så en stille feil ville bare sett ut som at ingenting skjedde.
     */
    fun refreshFromHealthConnect() {
        if (isRefreshing) return
        isRefreshing = true
        viewModelScope.launch {
            try {
                if (!healthConnectManager.isAvailable()) {
                    message = appContext.getString(R.string.msg_health_connect_unavailable)
                    return@launch
                }
                if (!healthConnectManager.hasAllPermissions()) {
                    message = appContext.getString(R.string.msg_refresh_needs_permission)
                    return@launch
                }
                pullRecentDays()
                lastOpenSyncMillis = System.currentTimeMillis()
                refreshCount++
            } catch (e: Exception) {
                FirebaseCrashlytics.getInstance().recordException(e)
                message = appContext.getString(R.string.error_generic, e.message ?: e::class.simpleName)
            } finally {
                isRefreshing = false
            }
        }
    }

    /** Henter det som er nytt siden sist - felles for synk ved åpning og dra-ned-oppdatering. */
    private suspend fun pullRecentDays() {
        syncRecentDays(appContext, healthConnectManager, repo)
        HealthWidgetProvider.requestUpdate(appContext)
    }

    fun syncFromHealthConnect(date: String, snapshot: HealthConnectDaySnapshot) {
        safeLaunch {
            repo.upsertSnapshot(date, snapshot)
            message = appContext.getString(R.string.health_connect_fetched_today)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    fun syncRangeFromHealthConnect(snapshots: Map<LocalDate, HealthConnectDaySnapshot>) {
        safeLaunch {
            snapshots.forEach { (date, snapshot) ->
                repo.upsertSnapshot(date.toString(), snapshot)
            }
            message = appContext.getString(R.string.health_connect_fetched_range, snapshots.size)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    /**
     * Fjerner en tidligere manuell rettelse for ett enkelt felt (kalt fra "tilbakestill"-
     * knappen i DayFormPage), og henter umiddelbart et ferskt tall for akkurat den
     * dagen fra Health Connect - uten dette ville feltet stått tomt/uendret helt til
     * neste ordinære synk skjer av seg selv.
     */
    fun resetFieldToHealthConnect(date: String, field: String) {
        safeLaunch {
            repo.clearManualOverride(date, field)
            val localDate = LocalDate.parse(date)
            // readDay (ikke en direkte readRange(localDate, localDate)) utvider selv
            // spørringsvinduet bakover én dag ved behov, slik at en søvnøkt som startet
            // kvelden før fortsatt fanges opp riktig - se HealthConnectManager.readDay.
            val snapshot = healthConnectManager.readDay(localDate)
            repo.upsertSnapshot(date, snapshot)
            message = appContext.getString(R.string.msg_field_reset_to_health_connect)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    fun deleteDay(date: String) {
        safeLaunch {
            val deleted = repo.get(date)
            repo.delete(date)
            lastDeletedDay = deleted
            message = appContext.getString(R.string.entry_deleted)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    /** Setter tilbake raden som sist ble slettet - kalt fra "Angre"-knappen i snackbaren. */
    fun undoDelete() {
        val day = lastDeletedDay ?: return
        lastDeletedDay = null
        safeLaunch {
            repo.upsert(day)
            HealthWidgetProvider.requestUpdate(appContext)
        }
    }

    /** Gjør slettingen endelig - kalt når "Angre"-snackbaren forsvinner uten å bli trykket. */
    fun clearLastDeleted() {
        lastDeletedDay = null
    }


    fun clearMessage() {
        message = null
    }

    fun showMessage(text: String) {
        message = text
    }
}

fun weightChange(days: List<HealthDay>): Double? {

    val values =
        days
            .sortedBy { it.date }
            .takeLast(14)
            .mapNotNull { it.weightKg }

    if (values.size < 2) return null

    return values.last() - values.first()
}

class VMFactory(
    private val repo: HealthRepository,
    private val appContext: Context,
    private val healthConnectManager: HealthConnectManager
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return HealthViewModel(repo, appContext, healthConnectManager) as T
    }
}

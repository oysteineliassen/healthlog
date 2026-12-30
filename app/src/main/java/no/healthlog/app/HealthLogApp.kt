package no.healthlog.app

import no.healthlog.app.scale.PreviousWeighIn
import no.healthlog.app.scale.ScaleScreen
import no.healthlog.app.ui.SubPage
import androidx.compose.foundation.layout.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.healthlog.app.billing.BillingManager
import no.healthlog.app.coach.missingDays
import no.healthlog.app.garmin.HealthConnectManager
import no.healthlog.app.data.HealthDay
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthLogApp(
    vm: HealthViewModel,
    billingManager: BillingManager,
    healthConnectManager: HealthConnectManager,
    openEntryOnLaunch: Boolean = false,
    onEntryDialogConsumed: () -> Unit = {},
    openScaleOnLaunch: Boolean = false,
    onScaleConsumed: () -> Unit = {},
    openMissingOnLaunch: Boolean = false,
    onMissingConsumed: () -> Unit = {}
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Datoen skjemaet er åpent for. Festes når det åpnes, så et kveldsnotat som lagres
    // etter midnatt havner på dagen du skrev om.
    var entryDate by rememberSaveable { mutableStateOf<String?>(null) }
    // Dag åpnet for redigering fra Historikk.
    var editDate by rememberSaveable { mutableStateOf<String?>(null) }
    var showScale by rememberSaveable { mutableStateOf(false) }
    var showMissing by rememberSaveable { mutableStateOf(false) }
    // Etter lagring fra Vei deg går vi rett til kroppssammensetningen (samme som trykk på vektgrafen).
    var showBodyComposition by rememberSaveable { mutableStateOf(false) }
    val days by vm.days.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    // Hurtigregistrering: velg skjermbilder fra Garmin Connect (ingen tillatelser trengs).
    val screenshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        vm.importScreenshots(uris)
    }
    val pickScreenshots = {
        screenshotPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // Widgetens "+"-knapp åpner appen med et flagg om at registrerings-dialogen skal
    // vises med det samme - forbrukes umiddelbart så det ikke trigger på nytt ved en
    // vanlig konfigurasjonsendring (f.eks. skjermrotasjon) senere i samme økt.
    LaunchedEffect(openScaleOnLaunch) {
        if (openScaleOnLaunch) {
            tab = 0
            showScale = true
            onScaleConsumed()
        }
    }

    LaunchedEffect(openMissingOnLaunch) {
        if (openMissingOnLaunch) {
            tab = 0
            showMissing = true
            onMissingConsumed()
        }
    }

    LaunchedEffect(openEntryOnLaunch) {
        if (openEntryOnLaunch) {
            tab = 0
            entryDate = LocalDate.now().toString()
            onEntryDialogConsumed()
        }
    }

    // VIKTIG: days.firstOrNull() gir bare den NYESTE eksisterende raden - hvis dagens
    // dato ennå ikke har noen rad, er det gårsdagens data, ikke "dagens" (tom). Må
    // derfor matche eksplisitt på dagens datostreng, ellers forhåndsutfylles
    // Registrer-dialogen (inkl. dagbok) med gårsdagens verdier på en ny dag.
    val todayDateString = LocalDate.now().toString()
    val todayEntry = days.firstOrNull { it.date == todayDateString }
    val missing = remember(days, todayDateString) { missingDays(days, LocalDate.parse(todayDateString)) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    tab == 0,
                    { tab = 0 },
                    icon = { Icon(Icons.Default.Home, null) },
                    label = { Text(stringResource(R.string.nav_today)) })
                NavigationBarItem(
                    tab == 1,
                    { tab = 1 },
                    icon = { Icon(Icons.Default.Insights, null) },
                    label = { Text(stringResource(R.string.nav_trends)) }
                )

                NavigationBarItem(
                    tab == 2,
                    { tab = 2 },
                    icon = { Icon(Icons.Default.Favorite, null) },
                    label = { Text(stringResource(R.string.nav_history)) }
                )

                // Rekorder ligger nå under Trender, og innstillingene i menyen "Mer".
                NavigationBarItem(
                    tab == 3,
                    { tab = 3 },
                    icon = { Icon(Icons.Default.MoreHoriz, null) },
                    label = { Text(stringResource(R.string.nav_more)) }
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val tabContent: @Composable () -> Unit = { when (tab) {
                0 -> TodayScreen(todayEntry, days, billingManager, healthConnectManager, refreshKey = vm.refreshCount, fastingPeriods = vm.fastingPeriods, onWeigh = { showScale = true }, onRegister = { entryDate = LocalDate.now().toString() }, onQuickImport = pickScreenshots, missingDays = missing, onShowMissing = { showMissing = true })
                1 -> TrendsScreen(days, billingManager)
                2 -> HistoryScreen(days = days, onOpenDay = { date -> editDate = date.toString() })
                else -> SettingsScreen(vm, billingManager)
            } }

            // Dra ned for å hente ferske data fra Health Connect - på alle fanene som
            // viser data, men ikke Innstillinger (der gir det ingen mening).
            if (tab != 3) {
                PullToRefreshBox(
                    isRefreshing = vm.isRefreshing,
                    onRefresh = { vm.refreshFromHealthConnect() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    tabContent()
                }
            } else {
                tabContent()
            }
        }
    }
    if (showScale) {
        // Siste lagrede vekt brukes som hint i profilen vekta får (se Ah100ScaleClient).
        val lastWeightKg = days.filter { it.weightKg != null }.maxByOrNull { it.date }?.weightKg?.toFloat()
        SubPage(title = stringResource(R.string.action_weigh), onBack = { showScale = false }) { padding ->
            ScaleScreen(
                lastWeightKg = lastWeightKg,
                onSave = { r ->
                    vm.saveScaleReading(r.weightKg, r.fatPercent)
                    showBodyComposition = true
                },
                onClose = { showScale = false },
                modifier = Modifier.padding(padding),
                previous = days.mapNotNull { d ->
                    val date = runCatching { LocalDate.parse(d.date) }.getOrNull()
                    val w = d.weightKg
                    if (date == null || w == null) null else PreviousWeighIn(date, w, d.bodyFatPercent)
                }.sortedByDescending { it.date }.take(10)
            )
        }
    }

    // Før import- og redigeringssidene, så de legger seg oppå listen og du kommer tilbake hit.
    if (showMissing) {
        MissingDaysPage(
            missing = missing,
            onPickScreenshots = pickScreenshots,
            onOpenDay = { date -> editDate = date.toString() },
            onBack = { showMissing = false }
        )
    }

    vm.screenshotGuess?.let { guess ->
        ScreenshotGuessDialog(guess, onAnswer = { vm.answerScreenshotGuess(it) })
    }
    vm.screenshotImport?.let { found ->
        ScreenshotImportPage(
            found = found,
            unreadable = vm.screenshotUnreadable,
            existing = days,
            onSave = { vm.saveScreenshotImport(it) },
            onCancel = { vm.cancelScreenshotImport() }
        )
    }
    if (vm.screenshotImportBusy) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text(stringResource(R.string.screenshot_title)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.screenshot_reading))
                }
            }
        )
    }

    if (showBodyComposition) {
        BodyCompositionDialog(days, onDismiss = { showBodyComposition = false })
    }

    entryDate?.let { date -> key(date) {
        DayFormPage(
            title = if (date == todayDateString) stringResource(R.string.entry_dialog_title)
            else LocalDate.parse(date).format(dateFormatter),
            day = days.firstOrNull { it.date == date },
            previousDay = days.dayBefore(date),
            isPast = false,
            onDismiss = { entryDate = null },
            onSave = { baseline, form ->
                vm.saveDayForm(date, baseline, form, confirmsHabits = true)
                entryDate = null
            }
        )
    } }

    editDate?.let { date -> key(date) {
        DayFormPage(
            title = LocalDate.parse(date).format(dateFormatter),
            day = days.firstOrNull { it.date == date },
            previousDay = days.dayBefore(date),
            isPast = true,
            onDismiss = { editDate = null },
            onSave = { baseline, form ->
                vm.saveDayForm(date, baseline, form, confirmsHabits = false)
                editDate = null
            },
            onDelete = {
                vm.deleteDay(date)
                editDate = null
            },
            onResetField = { field -> vm.resetFieldToHealthConnect(date, field) }
        )
    } }

    val undoLabel = stringResource(R.string.action_undo)
    vm.message?.let {
        LaunchedEffect(it) {
            val deletedDay = vm.lastDeletedDay
            val result = snackbarHostState.showSnackbar(
                message = it,
                actionLabel = if (deletedDay != null) undoLabel else null,
                duration = if (deletedDay != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (deletedDay != null) {
                if (result == SnackbarResult.ActionPerformed) {
                    vm.undoDelete()
                } else {
                    vm.clearLastDeleted()
                }
            }
            vm.clearMessage()
        }
    }
}

@Composable
fun DeleteConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,

        title = {
            Text(stringResource(R.string.delete_confirm_title))
        },

        text = {
            Text(
                stringResource(R.string.delete_confirm_message)
            )
        },

        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(R.string.action_delete))
            }
        },

        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun List<HealthDay>.dayBefore(date: String): HealthDay? {
    val before = LocalDate.parse(date).minusDays(1).toString()
    return firstOrNull { it.date == before }
}

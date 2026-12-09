package no.healthlog.app

import androidx.compose.ui.window.Dialog
import no.healthlog.app.scale.PreviousWeighIn
import no.healthlog.app.scale.ScaleScreen
import no.healthlog.app.ui.SubPage
import no.healthlog.app.ui.UnsavedChangesDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import no.healthlog.app.billing.BillingManager
import no.healthlog.app.garmin.HealthConnectManager
import no.healthlog.app.data.HealthDay
import no.healthlog.app.data.habitTagSet
import no.healthlog.app.data.sleepFactorSet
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
    onScaleConsumed: () -> Unit = {}
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showEntry by rememberSaveable { mutableStateOf(false) }
    var showScale by rememberSaveable { mutableStateOf(false) }
    // Etter lagring fra Vei deg går vi rett til kroppssammensetningen (samme som trykk på vektgrafen).
    var showBodyComposition by rememberSaveable { mutableStateOf(false) }
    val days by vm.days.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    // Hurtigregistrering: velg skjermbilder fra Garmin Connect (ingen tillatelser trengs).
    val screenshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        vm.importScreenshots(uris)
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

    LaunchedEffect(openEntryOnLaunch) {
        if (openEntryOnLaunch) {
            tab = 0
            showEntry = true
            onEntryDialogConsumed()
        }
    }

    // VIKTIG: days.firstOrNull() gir bare den NYESTE eksisterende raden - hvis dagens
    // dato ennå ikke har noen rad, er det gårsdagens data, ikke "dagens" (tom). Må
    // derfor matche eksplisitt på dagens datostreng, ellers forhåndsutfylles
    // Registrer-dialogen (inkl. dagbok) med gårsdagens verdier på en ny dag.
    val todayDateString = LocalDate.now().toString()
    val todayEntry = days.firstOrNull { it.date == todayDateString }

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
                0 -> TodayScreen(todayEntry, days, billingManager, healthConnectManager, refreshKey = vm.refreshCount, fastingPeriods = vm.fastingPeriods, onWeigh = { showScale = true }, onRegister = { showEntry = true }, onQuickImport = {
                    screenshotPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
                1 -> TrendsScreen(days, billingManager)
                2 -> HistoryScreen(
                    days = days,

                    onSave = { date, input ->
                        vm.saveManual(date, input)
                    },

                    onDelete = { date ->
                        vm.deleteDay(date)
                    },

                    onResetField = { date, field ->
                        vm.resetFieldToHealthConnect(date, field)
                    }
                )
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

    if (showEntry) EntryDialog(
        initial = todayEntry,
        previousDay = days.firstOrNull { it.date == LocalDate.now().minusDays(1).toString() },

        onDismiss = {
            showEntry = false
        },

        onSave = { input ->

            vm.saveManual(LocalDate.now().toString(), input)

            showEntry = false
        },

        onDelete = {

            vm.deleteDay(
                LocalDate.now().toString()
            )

            showEntry = false
        }
    )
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

@Composable
fun EntryDialog(
    initial: HealthDay?,
    /** Gårsdagens rad - vane-merkene der gir forslag til årsaker for natten. */
    previousDay: HealthDay? = null,
    onDismiss: () -> Unit,
    onSave: (ManualEntryInput) -> Unit,
    onDelete: () -> Unit
) {
    // Nøkkelen initial?.date: åpnes dialogen fra et varsel mens appen starter, er
    // dagens rad ikke lest fra databasen ennå (initial = null). Når den kommer, byttes
    // nøkkelen fra null til datoen og feltene fylles ut på nytt - ellers sto dialogen
    // tom, og Lagre kunne slette notater du allerede hadde skrevet i dag.
    var morningNote by rememberSaveable(initial?.date) { mutableStateOf(initial?.morningNote ?: "") }
    var dayTag by rememberSaveable(initial?.date) { mutableStateOf(initial?.dayTag) }
    var nutritionLevel by rememberSaveable(initial?.date) { mutableStateOf(initial?.nutritionLevel) }
    var habitTags by rememberSaveable(initial?.date) { mutableStateOf(initial.habitTagSet().toList()) }
    var eveningNote by rememberSaveable(initial?.date) { mutableStateOf(initial?.eveningNote ?: "") }
    var sleepReflection by rememberSaveable(initial?.date) { mutableStateOf(initial?.sleepReflection ?: "") }
    var sleepFactors by rememberSaveable(initial?.date) { mutableStateOf(initial.sleepFactorSet().toList()) }
    var weight by rememberSaveable(initial?.date) { mutableStateOf(initial?.weightKg?.toString() ?: "") }
    var waist by rememberSaveable(initial?.date) { mutableStateOf(initial?.waistCm?.toString() ?: "") }
    var hrv by rememberSaveable(initial?.date) { mutableStateOf(initial?.hrvMs?.toString() ?: "") }
    var stress by rememberSaveable(initial?.date) { mutableStateOf(initial?.stress?.toString() ?: "") }
    var bodyBatteryMax by rememberSaveable(initial?.date) { mutableStateOf(initial?.bodyBatteryMax?.toString() ?: "") }
    var bodyBatteryMin by rememberSaveable(initial?.date) { mutableStateOf(initial?.bodyBatteryMin?.toString() ?: "") }
    var sleepScore by rememberSaveable(initial?.date) { mutableStateOf(initial?.sleepScore?.toString() ?: "") }
    var showDeleteConfirm by rememberSaveable(initial?.date) {
        mutableStateOf(false)
    }

    val weightValue = weight.trim().replace(',', '.').toDoubleOrNull()
    val waistValue = waist.trim().replace(',', '.').toDoubleOrNull()
    val hrvValue = hrv.trim().replace(',', '.').toDoubleOrNull()
    val stressValue = stress.trim().toIntOrNull()
    val bodyBatteryMaxValue = bodyBatteryMax.trim().toIntOrNull()
    val bodyBatteryMinValue = bodyBatteryMin.trim().toIntOrNull()
    val sleepScoreValue = sleepScore.trim().toIntOrNull()

    val weightIsValid = weight.isBlank() || (weightValue != null && weightValue in ValidationRanges.weightKg)
    val waistIsValid = waist.isBlank() || (waistValue != null && waistValue in ValidationRanges.waistCm)
    val hrvIsValid = hrv.isBlank() || (hrvValue != null && hrvValue in ValidationRanges.hrvMs)
    val stressIsValid = stress.isBlank() || (stressValue != null && stressValue in ValidationRanges.percentage)
    val bodyBatteryMaxIsValid = bodyBatteryMax.isBlank() || (bodyBatteryMaxValue != null && bodyBatteryMaxValue in ValidationRanges.percentage)
    val bodyBatteryMinIsValid = bodyBatteryMin.isBlank() || (bodyBatteryMinValue != null && bodyBatteryMinValue in ValidationRanges.percentage)
    val sleepScoreIsValid = sleepScore.isBlank() || (sleepScoreValue != null && sleepScoreValue in ValidationRanges.percentage)

    val formIsValid =
        weightIsValid && waistIsValid && hrvIsValid &&
            stressIsValid && bodyBatteryMaxIsValid && bodyBatteryMinIsValid && sleepScoreIsValid

    val currentInput = ManualEntryInput(
        weightKg = weightValue,
        waistCm = waistValue,
        hrvMs = hrvValue,
        stress = stressValue,
        bodyBatteryMax = bodyBatteryMaxValue,
        bodyBatteryMin = bodyBatteryMinValue,
        sleepScore = sleepScoreValue,
        morningNote = morningNote.trim().ifBlank { null },
        eveningNote = eveningNote.trim().ifBlank { null },
        sleepReflection = sleepReflection.trim().ifBlank { null },
        sleepFactors = sleepFactors,
        dayTag = dayTag,
        nutritionLevel = nutritionLevel,
        habitTags = habitTags
    )
    // Slik skjemaet var da det ble åpnet - forskjell betyr ulagrede endringer.
    val originalInput = remember(initial?.date) { currentInput }
    val save: () -> Unit = { onSave(currentInput) }
    var showUnsaved by remember { mutableStateOf(false) }
    val back: () -> Unit = { if (currentInput != originalInput) showUnsaved = true else onDismiss() }
    SubPage(
        title = stringResource(R.string.entry_dialog_title),
        onBack = back,
        actions = {
            TextButton(onClick = save, enabled = formIsValid) { Text(stringResource(R.string.action_save)) }
        }
    ) { padding ->
        // Inne i siden, så spørsmålet legger seg over den og ikke bak.
        if (showUnsaved) {
            UnsavedChangesDialog(
                canSave = formIsValid,
                onSave = { showUnsaved = false; save() },
                onDiscard = { showUnsaved = false; onDismiss() },
                onCancel = { showUnsaved = false }
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {

            EntrySectionHeader(stringResource(R.string.entry_section_night))

            OutlinedTextField(
                value = sleepReflection,
                onValueChange = { sleepReflection = it },
                label = { Text(stringResource(R.string.label_sleep_reflection)) },
                placeholder = { Text(stringResource(R.string.placeholder_sleep_reflection)) },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )

            SleepFactorSelector(selected = sleepFactors, onChange = { sleepFactors = it })

            SleepFactorSuggestions(
                previousDayHabits = previousDay.habitTagSet(),
                selected = sleepFactors,
                onAdd = { sleepFactors = sleepFactors + it }
            )

            HorizontalDivider(Modifier.padding(vertical = 4.dp))

            EntrySectionHeader(stringResource(R.string.entry_section_day))

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DayTags.all.forEach { tag ->
                    FilterChip(
                        selected = dayTag == tag,
                        onClick = { dayTag = if (dayTag == tag) null else tag },
                        label = { Text(dayTagLabel(tag)) }
                    )
                }
            }

            OutlinedTextField(
                value = morningNote,
                onValueChange = { morningNote = it },
                label = { Text(stringResource(R.string.label_morning_plan)) },
                placeholder = { Text(stringResource(R.string.placeholder_morning_plan)) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                weight,
                { weight = it },
                label = { Text(stringResource(R.string.label_weight)) },
                singleLine = true,
                isError = !weightIsValid,
                supportingText = {
                    if (!weightIsValid) Text(stringResource(R.string.error_weight_range))
                }
            )
            OutlinedTextField(
                waist,
                { waist = it },
                label = { Text(stringResource(R.string.label_waist)) },
                singleLine = true,
                isError = !waistIsValid,
                supportingText = {
                    if (!waistIsValid) Text(stringResource(R.string.error_waist_range))
                }
            )
            OutlinedTextField(
                sleepScore,
                { sleepScore = it },
                label = { Text(stringResource(R.string.label_sleep_score)) },
                singleLine = true,
                isError = !sleepScoreIsValid,
                supportingText = {
                    if (!sleepScoreIsValid) Text(stringResource(R.string.error_percentage_range))
                }
            )
            OutlinedTextField(
                hrv,
                { hrv = it },
                label = { Text(stringResource(R.string.label_hrv)) },
                singleLine = true,
                isError = !hrvIsValid,
                supportingText = {
                    if (!hrvIsValid) Text(stringResource(R.string.error_hrv_range))
                }
            )
            OutlinedTextField(
                bodyBatteryMax,
                { bodyBatteryMax = it },
                label = { Text(stringResource(R.string.label_body_battery_high)) },
                singleLine = true,
                isError = !bodyBatteryMaxIsValid,
                supportingText = {
                    if (!bodyBatteryMaxIsValid) Text(stringResource(R.string.error_percentage_range))
                }
            )

            HorizontalDivider(Modifier.padding(vertical = 4.dp))

            EntrySectionHeader(stringResource(R.string.entry_section_evening))

            Text(
                text = stringResource(R.string.nutrition_section_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NutritionLevel.all.forEach { level ->
                    FilterChip(
                        selected = nutritionLevel == level,
                        onClick = { nutritionLevel = if (nutritionLevel == level) null else level },
                        label = { Text(nutritionLevelLabel(level)) }
                    )
                }
            }

            HabitTagSelector(selected = habitTags, onChange = { habitTags = it })

            OutlinedTextField(
                value = eveningNote,
                onValueChange = { eveningNote = it },
                label = { Text(stringResource(R.string.label_evening_summary)) },
                placeholder = { Text(stringResource(R.string.placeholder_evening_summary)) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                stress,
                { stress = it },
                label = { Text(stringResource(R.string.label_stress)) },
                singleLine = true,
                isError = !stressIsValid,
                supportingText = {
                    if (!stressIsValid) Text(stringResource(R.string.error_percentage_range))
                }
            )
            OutlinedTextField(
                bodyBatteryMin,
                { bodyBatteryMin = it },
                label = { Text(stringResource(R.string.label_body_battery_low)) },
                singleLine = true,
                isError = !bodyBatteryMinIsValid,
                supportingText = {
                    if (!bodyBatteryMinIsValid) Text(stringResource(R.string.error_percentage_range))
                }
            )


            Button(onClick = save, enabled = formIsValid, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
    if (showDeleteConfirm) {

        DeleteConfirmDialog(

            onConfirm = {
                showDeleteConfirm = false
                onDelete()
            },

            onDismiss = {
                showDeleteConfirm = false
            }
        )
    }
}

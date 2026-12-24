package no.healthlog.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import no.healthlog.app.data.HealthDay
import no.healthlog.app.data.habitTagSet
import no.healthlog.app.data.manualOverrideSet
import no.healthlog.app.ui.SubPage
import no.healthlog.app.ui.UnsavedChangesDialog

/**
 * Registreringsskjemaet: både "Registrer i dag" og redigering av en dag fra Historikk.
 *
 * [day] er dagen slik den ligger i databasen akkurat nå, og kan endre seg mens siden er
 * åpen - se mergeDayForm for hvordan det du har skrevet beholdes.
 *
 * @param onDelete null = ingen slett-knapp (Registrer i dag)
 * @param onResetField null = skjul de automatiske verdiene fra Health Connect
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayFormPage(
    title: String,
    day: HealthDay?,
    /** Dagen før - vane-merkene der gir forslag til årsaker for natten. */
    previousDay: HealthDay?,
    isPast: Boolean,
    onDismiss: () -> Unit,
    onSave: (baseline: DayForm, form: DayForm) -> Unit,
    onDelete: (() -> Unit)? = null,
    onResetField: ((String) -> Unit)? = null
) {
    var baseline by rememberSaveable { mutableStateOf(day.toDayForm()) }
    var form by rememberSaveable { mutableStateOf(baseline) }
    val latest = day.toDayForm()
    LaunchedEffect(latest) {
        if (latest != baseline) {
            form = mergeDayForm(form, baseline, latest)
            baseline = latest
        }
    }

    var showUnsaved by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    val save: () -> Unit = { onSave(baseline, form) }
    val back: () -> Unit = { if (form.differsFrom(baseline)) showUnsaved = true else onDismiss() }

    // Lokal kopi, så "Tilbakestill" forsvinner med en gang du trykker.
    var overrides by remember(day?.manualOverrides) { mutableStateOf(day.manualOverrideSet()) }
    val resetHint: @Composable (String) -> Unit = { field ->
        if (onResetField != null && field in overrides) {
            TextButton(
                onClick = {
                    overrides = overrides - field
                    // Feltet regnes som urørt igjen, så den ferske verdien vises når den
                    // er hentet - og Lagre skriver ikke tilbake det gamle tallet.
                    form = form.withFieldFrom(baseline, field)
                    onResetField(field)
                },
                contentPadding = PaddingValues(0.dp)
            ) {
                Text(stringResource(R.string.action_reset_to_health_connect), style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    SubPage(
        title = title,
        onBack = back,
        actions = {
            if (onDelete != null) {
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            TextButton(onClick = save, enabled = form.isValid) { Text(stringResource(R.string.action_save)) }
        }
    ) { padding ->
        // Inne i siden, så spørsmålene legger seg over den og ikke bak.
        if (showUnsaved) {
            UnsavedChangesDialog(
                canSave = form.isValid,
                onSave = { showUnsaved = false; save() },
                onDiscard = { showUnsaved = false; onDismiss() },
                onCancel = { showUnsaved = false }
            )
        }
        if (showDeleteConfirm && onDelete != null) {
            DeleteConfirmDialog(
                onConfirm = { showDeleteConfirm = false; onDelete() },
                onDismiss = { showDeleteConfirm = false }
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
            NoteField(
                form.sleepReflection, { form = form.copy(sleepReflection = it) },
                R.string.label_sleep_reflection, R.string.placeholder_sleep_reflection, minLines = 2
            )
            SleepFactorSelector(selected = form.sleepFactors, onChange = { form = form.copy(sleepFactors = it) })
            SleepFactorSuggestions(
                previousDayHabits = previousDay.habitTagSet(),
                selected = form.sleepFactors,
                onAdd = { form = form.copy(sleepFactors = form.sleepFactors + it) }
            )

            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            EntrySectionHeader(stringResource(R.string.entry_section_day))
            ChipRow(DayTags.all, form.dayTag, { dayTagLabel(it) }) { form = form.copy(dayTag = it) }
            NoteField(
                form.morningNote, { form = form.copy(morningNote = it) },
                R.string.label_morning_plan,
                if (isPast) R.string.placeholder_morning_plan_past else R.string.placeholder_morning_plan,
                minLines = 3
            )
            NumberField(
                form.weight, { form = form.copy(weight = it) }, stringResource(R.string.label_weight),
                form.weightIsValid, R.string.error_weight_range, decimal = true
            )
            resetHint("weightKg")
            NumberField(
                form.waist, { form = form.copy(waist = it) }, stringResource(R.string.label_waist),
                form.waistIsValid, R.string.error_waist_range, decimal = true
            )
            NumberField(
                form.sleepScore, { form = form.copy(sleepScore = it) }, stringResource(R.string.label_sleep_score),
                form.sleepScoreIsValid, R.string.error_percentage_range
            )
            NumberField(
                form.hrv, { form = form.copy(hrv = it) }, stringResource(R.string.label_hrv),
                form.hrvIsValid, R.string.error_hrv_range, decimal = true
            )
            NumberField(
                form.bodyBatteryMax, { form = form.copy(bodyBatteryMax = it) }, stringResource(R.string.label_body_battery_high),
                form.bodyBatteryMaxIsValid, R.string.error_percentage_range
            )

            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            EntrySectionHeader(stringResource(R.string.entry_section_evening))
            Text(
                text = stringResource(if (isPast) R.string.nutrition_section_label_history else R.string.nutrition_section_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ChipRow(NutritionLevel.all, form.nutritionLevel, { nutritionLevelLabel(it) }) { form = form.copy(nutritionLevel = it) }
            HabitTagSelector(selected = form.habitTags, onChange = { form = form.copy(habitTags = it) })
            NoteField(
                form.eveningNote, { form = form.copy(eveningNote = it) },
                R.string.label_evening_summary,
                if (isPast) R.string.placeholder_evening_summary_past else R.string.placeholder_evening_summary,
                minLines = 3
            )
            NumberField(
                form.stress, { form = form.copy(stress = it) }, stringResource(R.string.label_stress),
                form.stressIsValid, R.string.error_percentage_range
            )
            NumberField(
                form.bodyBatteryMin, { form = form.copy(bodyBatteryMin = it) }, stringResource(R.string.label_body_battery_low),
                form.bodyBatteryMinIsValid, R.string.error_percentage_range
            )

            if (onResetField != null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(
                    text = stringResource(R.string.edit_health_connect_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.edit_health_connect_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NumberField(
                    form.steps, { form = form.copy(steps = it) }, stringResource(R.string.metric_label_steps),
                    form.stepsIsValid, R.string.error_generic_range
                )
                resetHint("steps")
                NumberField(
                    form.activeMinutes, { form = form.copy(activeMinutes = it) }, stringResource(R.string.metric_label_active_minutes),
                    form.activeMinutesIsValid, R.string.error_generic_range
                )
                resetHint("activeMinutes")
                NumberField(
                    form.sleepMinutes, { form = form.copy(sleepMinutes = it) }, stringResource(R.string.label_sleep_minutes),
                    form.sleepMinutesIsValid, R.string.error_generic_range
                )
                resetHint("sleepMinutes")
                NumberField(
                    form.restingHeartRate, { form = form.copy(restingHeartRate = it) }, stringResource(R.string.metric_label_resting_hr),
                    form.restingHeartRateIsValid, R.string.error_generic_range
                )
                resetHint("restingHeartRate")
                NumberField(
                    form.avgHeartRate, { form = form.copy(avgHeartRate = it) }, stringResource(R.string.metric_label_avg_heart_rate),
                    form.avgHeartRateIsValid, R.string.error_generic_range
                )
                resetHint("avgHeartRate")
                NumberField(
                    form.trainingMinutes, { form = form.copy(trainingMinutes = it) }, stringResource(R.string.metric_label_training),
                    form.trainingMinutesIsValid, R.string.error_generic_range
                )
                resetHint("trainingMinutes")

                var trainingTypeExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = trainingTypeExpanded, onExpandedChange = { trainingTypeExpanded = it }) {
                    OutlinedTextField(
                        value = form.trainingType?.let { trainingTypeLabel(it) } ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.label_training_type)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = trainingTypeExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = trainingTypeExpanded, onDismissRequest = { trainingTypeExpanded = false }) {
                        TrainingType.all.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(trainingTypeLabel(type)) },
                                onClick = {
                                    form = form.copy(trainingType = type)
                                    trainingTypeExpanded = false
                                }
                            )
                        }
                    }
                }
                resetHint("trainingType")

                Text(stringResource(R.string.label_training_intensity), style = MaterialTheme.typography.labelMedium)
                ChipRow(
                    listOf(TrainingIntensity.LIGHT, TrainingIntensity.MODERATE, TrainingIntensity.VIGOROUS),
                    form.trainingIntensity,
                    { trainingIntensityLabel(it) }
                ) { form = form.copy(trainingIntensity = it) }
                resetHint("trainingIntensity")
            }

            Button(onClick = save, enabled = form.isValid, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (isPast) R.string.action_save_changes else R.string.action_save))
            }
        }
    }
}

@Composable
private fun NoteField(value: String, onChange: (String) -> Unit, labelRes: Int, placeholderRes: Int, minLines: Int) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(labelRes)) },
        placeholder = { Text(stringResource(placeholderRes)) },
        minLines = minLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    isValid: Boolean,
    errorRes: Int,
    decimal: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        isError = !isValid,
        supportingText = { if (!isValid) Text(stringResource(errorRes)) }
    )
}

/** Ett valg blant flere; trykk på det valgte fjerner det. */
@Composable
private fun ChipRow(options: List<String>, selected: String?, label: @Composable (String) -> String, onSelect: (String?) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(if (selected == option) null else option) },
                label = { Text(label(option)) }
            )
        }
    }
}

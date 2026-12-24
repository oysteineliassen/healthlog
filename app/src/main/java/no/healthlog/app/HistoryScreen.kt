package no.healthlog.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import no.healthlog.app.data.HealthDay
import no.healthlog.app.data.habitTagSet
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", norwegianLocale)

private fun monthLabel(month: YearMonth): String =
    month.format(monthFormatter).replaceFirstChar { it.titlecase(norwegianLocale) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    days: List<HealthDay>,
    onOpenDay: (LocalDate) -> Unit
) {
    val sorted = days.sortedByDescending { it.date }

    var selectedTagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedTrainingTypes by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var selectedHabitFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val allHabitTags = remember(sorted) { sorted.flatMap { it.habitTagSet() }.distinct().sorted() }

    val filteredSorted = remember(sorted, selectedTagFilter, searchQuery, selectedTrainingTypes, selectedHabitFilter) {
        sorted.filter { day ->
            (selectedTagFilter == null || day.dayTag == selectedTagFilter) &&
                (searchQuery.isBlank() ||
                    day.morningNote?.contains(searchQuery, ignoreCase = true) == true ||
                    day.eveningNote?.contains(searchQuery, ignoreCase = true) == true ||
                    day.sleepReflection?.contains(searchQuery, ignoreCase = true) == true) &&
                (selectedTrainingTypes.isEmpty() || day.trainingType in selectedTrainingTypes) &&
                (selectedHabitFilter == null || selectedHabitFilter in day.habitTagSet())
        }
    }

    val groupedByMonth = remember(filteredSorted) {
        filteredSorted.groupBy { day ->
            runCatching { YearMonth.from(LocalDate.parse(day.date)) }.getOrNull()
        }
    }
    val sortedMonths = remember(groupedByMonth) {
        groupedByMonth.keys.filterNotNull().sortedDescending()
    }

    var expandedMonths by remember { mutableStateOf(setOf(YearMonth.now())) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(
            top = 28.dp,
            bottom = 32.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            var showDatePicker by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )

                IconButton(onClick = { showDatePicker = true }) {
                    Icon(Icons.Default.DateRange, contentDescription = stringResource(R.string.action_jump_to_date))
                }
            }

            if (showDatePicker) {
                val pickerState = rememberDatePickerState()
                DatePickerDialog(
                    onDismissRequest = { showDatePicker = false },
                    confirmButton = {
                        TextButton(onClick = {
                            pickerState.selectedDateMillis?.let { millis ->
                                onOpenDay(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                            }
                            showDatePicker = false
                        }) {
                            Text(stringResource(R.string.action_ok))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDatePicker = false }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                ) {
                    DatePicker(state = pickerState)
                }
            }

            Text(
                text = stringResource(R.string.history_entry_count, filteredSorted.size),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.history_search_placeholder)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear_search))
                        }
                    }
                },
                singleLine = true
            )

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedTagFilter == null,
                    onClick = { selectedTagFilter = null },
                    label = { Text(stringResource(R.string.history_filter_all)) }
                )
                DayTags.all.forEach { tag ->
                    FilterChip(
                        selected = selectedTagFilter == tag,
                        onClick = { selectedTagFilter = if (selectedTagFilter == tag) null else tag },
                        label = { Text(dayTagLabel(tag)) }
                    )
                }
            }

            // Egne vane-merker - vises bare når minst ett merke er brukt.
            if (allHabitTags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allHabitTags.forEach { tag ->
                        FilterChip(
                            selected = selectedHabitFilter == tag,
                            onClick = { selectedHabitFilter = if (selectedHabitFilter == tag) null else tag },
                            label = { Text(tag) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            var trainingFilterExpanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { trainingFilterExpanded = true }) {
                    Text(
                        if (selectedTrainingTypes.isEmpty()) {
                            stringResource(R.string.history_filter_training_button)
                        } else {
                            stringResource(R.string.history_filter_training_button_count, selectedTrainingTypes.size)
                        }
                    )
                }
                DropdownMenu(
                    expanded = trainingFilterExpanded,
                    onDismissRequest = { trainingFilterExpanded = false }
                ) {
                    TrainingType.all.forEach { type ->
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = type in selectedTrainingTypes,
                                        onCheckedChange = null
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(trainingTypeLabel(type))
                                }
                            },
                            onClick = {
                                selectedTrainingTypes = if (type in selectedTrainingTypes) {
                                    selectedTrainingTypes - type
                                } else {
                                    selectedTrainingTypes + type
                                }
                            }
                        )
                    }
                    if (selectedTrainingTypes.isNotEmpty()) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history_filter_training_clear)) },
                            onClick = { selectedTrainingTypes = emptySet() }
                        )
                    }
                }
            }
        }

        item {
            var showCalendar by rememberSaveable { mutableStateOf(true) }
            val rotation by animateFloatAsState(if (showCalendar) 180f else 0f, label = "calendar_chevron")

            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showCalendar = !showCalendar }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.history_calendar_toggle),
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = if (showCalendar) stringResource(R.string.month_collapse) else stringResource(R.string.month_expand),
                        modifier = Modifier.rotate(rotation)
                    )
                }

                if (showCalendar) {
                    Spacer(Modifier.height(8.dp))
                    CalendarHeatMap(days = days, onDayClick = onOpenDay)
                }
            }
        }

        if (filteredSorted.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(
                        text = if (selectedTagFilter != null || selectedHabitFilter != null) {
                            stringResource(R.string.history_empty_filtered)
                        } else {
                            stringResource(R.string.history_empty)
                        },
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        }

        sortedMonths.forEach { month ->
            val monthDays = groupedByMonth[month].orEmpty()
            val isExpanded = month in expandedMonths

            item(key = "header-$month") {
                MonthHeader(
                    month = month,
                    count = monthDays.size,
                    expanded = isExpanded,
                    onToggle = {
                        expandedMonths =
                            if (isExpanded) expandedMonths - month else expandedMonths + month
                    }
                )
            }

            if (isExpanded) {
                items(
                    items = monthDays,
                    key = { day -> day.date }
                ) { day ->
                    HistoryDayCard(day = day, onOpen = {
                        runCatching { LocalDate.parse(day.date) }.getOrNull()?.let(onOpenDay)
                    })
                }
            }
        }
    }
}

@Composable
private fun MonthHeader(
    month: YearMonth,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onToggle() }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${monthLabel(month)} · $count",
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleMedium
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) stringResource(R.string.month_collapse) else stringResource(R.string.month_expand),
            modifier = Modifier.rotate(rotation)
        )
    }
}

/**
 * Én dag i Historikk: dato, merker, de viktigste tallene på én linje og starten på
 * notatet. Trykk åpner dagen (alle tall og notater, redigering og sletting).
 */
@Composable
private fun HistoryDayCard(
    day: HealthDay,
    onOpen: () -> Unit
) {
    val date = runCatching { LocalDate.parse(day.date) }.getOrNull()
    val weekday = date?.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", java.util.Locale.getDefault()))
        ?.replaceFirstChar { it.titlecase(java.util.Locale.getDefault()) }
    val formattedDate = date?.format(dateFormatter) ?: day.date

    val numbers = listOfNotNull(
        day.sleepMinutes?.let { "${stringResource(R.string.metric_label_sleep)} ${formatDuration(it)}" },
        day.hrvMs?.let { "HRV ${it.toInt()}" },
        day.steps?.let { "${"%,d".format(it)} ${stringResource(R.string.history_steps_short)}" },
        day.weightKg?.let { "%.1f kg".format(it) }
    ).joinToString(" · ")
    val note = listOfNotNull(day.sleepReflection, day.eveningNote, day.morningNote)
        .firstOrNull { it.isNotBlank() }
    val tags = listOfNotNull(
        day.dayTag?.let { dayTagLabel(it) },
        day.nutritionLevel?.let { nutritionLevelLabel(it) }
    ) + day.habitTagSet()

    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(weekday ?: formattedDate, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (weekday != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(formattedDate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (numbers.isNotEmpty()) {
                    Text(numbers, style = MaterialTheme.typography.bodyMedium)
                }
                if (tags.isNotEmpty()) {
                    Text(
                        tags.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (note != null) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

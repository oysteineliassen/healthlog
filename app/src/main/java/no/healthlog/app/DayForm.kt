package no.healthlog.app

import no.healthlog.app.data.HealthDay
import no.healthlog.app.data.habitTagSet
import no.healthlog.app.data.manualOverrideSet
import no.healthlog.app.data.sleepFactorSet
import no.healthlog.app.data.toHabitTagsString
import no.healthlog.app.data.toManualOverridesString
import no.healthlog.app.data.toSleepFactorsString
import java.io.Serializable

/**
 * Innholdet i registreringsskjemaet (se DayFormPage), slik det står i feltene. Tall er
 * tekst til de lagres, så halvskrevne verdier ikke forsvinner. Serializable fordi
 * rememberSaveable skal kunne ta vare på det ved rotasjon.
 *
 * Skjemaet lagres alltid sammen med [HealthDay] slik den var da feltene sist ble fylt ut
 * ("baseline"): bare det du faktisk har endret skrives (applyDayForm), og kommer det
 * nye data mens du skriver, oppdateres bare feltene du ikke har rørt (mergeDayForm).
 */
data class DayForm(
    val sleepReflection: String = "",
    val sleepFactors: List<String> = emptyList(),
    val dayTag: String? = null,
    val morningNote: String = "",
    val weight: String = "",
    val waist: String = "",
    val sleepScore: String = "",
    val hrv: String = "",
    val bodyBatteryMax: String = "",
    val nutritionLevel: String? = null,
    val habitTags: List<String> = emptyList(),
    val eveningNote: String = "",
    val stress: String = "",
    val bodyBatteryMin: String = "",
    val steps: String = "",
    val activeMinutes: String = "",
    val sleepMinutes: String = "",
    val restingHeartRate: String = "",
    val avgHeartRate: String = "",
    val trainingMinutes: String = "",
    val trainingType: String? = null,
    val trainingIntensity: String? = null
) : Serializable {

    val weightValue: Double? get() = decimal(weight)
    val waistValue: Double? get() = decimal(waist)
    val hrvValue: Double? get() = decimal(hrv)

    val weightIsValid get() = weight.isBlank() || weightValue?.let { it in ValidationRanges.weightKg } == true
    val waistIsValid get() = waist.isBlank() || waistValue?.let { it in ValidationRanges.waistCm } == true
    val hrvIsValid get() = hrv.isBlank() || hrvValue?.let { it in ValidationRanges.hrvMs } == true
    val sleepScoreIsValid get() = isWhole(sleepScore, ValidationRanges.percentage)
    val stressIsValid get() = isWhole(stress, ValidationRanges.percentage)
    val bodyBatteryMaxIsValid get() = isWhole(bodyBatteryMax, ValidationRanges.percentage)
    val bodyBatteryMinIsValid get() = isWhole(bodyBatteryMin, ValidationRanges.percentage)
    val stepsIsValid get() = isWhole(steps, 0..Int.MAX_VALUE)
    val activeMinutesIsValid get() = isWhole(activeMinutes, 0..1440)
    val sleepMinutesIsValid get() = isWhole(sleepMinutes, 0..1440)
    val restingHeartRateIsValid get() = isWhole(restingHeartRate, 20..220)
    val avgHeartRateIsValid get() = isWhole(avgHeartRate, 20..220)
    val trainingMinutesIsValid get() = isWhole(trainingMinutes, 0..1440)

    val isValid: Boolean
        get() = weightIsValid && waistIsValid && hrvIsValid && sleepScoreIsValid && stressIsValid &&
            bodyBatteryMaxIsValid && bodyBatteryMinIsValid && stepsIsValid && activeMinutesIsValid &&
            sleepMinutesIsValid && restingHeartRateIsValid && avgHeartRateIsValid && trainingMinutesIsValid

    /** Samme innhold skrevet likt ("85,50 " og "85.5" er samme vekt) - til sammenligning. */
    private fun normalized() = copy(
        sleepReflection = sleepReflection.trim(),
        sleepFactors = sleepFactors.sorted(),
        morningNote = morningNote.trim(),
        eveningNote = eveningNote.trim(),
        habitTags = habitTags.sorted(),
        weight = number(weight),
        waist = number(waist),
        hrv = number(hrv),
        sleepScore = number(sleepScore),
        stress = number(stress),
        bodyBatteryMax = number(bodyBatteryMax),
        bodyBatteryMin = number(bodyBatteryMin),
        steps = number(steps),
        activeMinutes = number(activeMinutes),
        sleepMinutes = number(sleepMinutes),
        restingHeartRate = number(restingHeartRate),
        avgHeartRate = number(avgHeartRate),
        trainingMinutes = number(trainingMinutes)
    )

    fun differsFrom(other: DayForm): Boolean = normalized() != other.normalized()

    /** Setter ett felt (navnet fra manualOverrides) tilbake til verdien i [baseline]. */
    fun withFieldFrom(baseline: DayForm, field: String): DayForm = when (field) {
        "weightKg" -> copy(weight = baseline.weight)
        "steps" -> copy(steps = baseline.steps)
        "activeMinutes" -> copy(activeMinutes = baseline.activeMinutes)
        "sleepMinutes" -> copy(sleepMinutes = baseline.sleepMinutes)
        "restingHeartRate" -> copy(restingHeartRate = baseline.restingHeartRate)
        "avgHeartRate" -> copy(avgHeartRate = baseline.avgHeartRate)
        "trainingMinutes" -> copy(trainingMinutes = baseline.trainingMinutes)
        "trainingType" -> copy(trainingType = baseline.trainingType)
        "trainingIntensity" -> copy(trainingIntensity = baseline.trainingIntensity)
        else -> this
    }

    private companion object {
        const val serialVersionUID = 1L
    }
}

private fun decimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

private fun isWhole(text: String, range: IntRange): Boolean =
    text.isBlank() || text.trim().toIntOrNull()?.let { it in range } == true

private fun number(text: String): String = decimal(text)?.toString() ?: text.trim()

/** 85.0 -> "85", 85.5 -> "85.5". */
private fun numberText(value: Double?): String = when {
    value == null -> ""
    value % 1.0 == 0.0 -> value.toLong().toString()
    else -> value.toString()
}

fun HealthDay?.toDayForm(): DayForm = DayForm(
    sleepReflection = this?.sleepReflection.orEmpty(),
    sleepFactors = sleepFactorSet().toList(),
    dayTag = this?.dayTag,
    morningNote = this?.morningNote.orEmpty(),
    weight = numberText(this?.weightKg),
    waist = numberText(this?.waistCm),
    sleepScore = this?.sleepScore?.toString().orEmpty(),
    hrv = numberText(this?.hrvMs),
    bodyBatteryMax = this?.bodyBatteryMax?.toString().orEmpty(),
    nutritionLevel = this?.nutritionLevel,
    habitTags = habitTagSet().toList(),
    eveningNote = this?.eveningNote.orEmpty(),
    stress = this?.stress?.toString().orEmpty(),
    bodyBatteryMin = this?.bodyBatteryMin?.toString().orEmpty(),
    steps = this?.steps?.toString().orEmpty(),
    activeMinutes = this?.activeMinutes?.toString().orEmpty(),
    sleepMinutes = this?.sleepMinutes?.toString().orEmpty(),
    restingHeartRate = this?.restingHeartRate?.toString().orEmpty(),
    avgHeartRate = this?.avgHeartRate?.toString().orEmpty(),
    trainingMinutes = this?.trainingMinutes?.toString().orEmpty(),
    trainingType = this?.trainingType,
    trainingIntensity = this?.trainingIntensity
)

/**
 * Dagen fikk nye data mens skjemaet var åpent (synken ble ferdig, eller raden kom først nå
 * fra databasen): felter du ikke har rørt følger med til [latest], det du har skrevet står.
 */
fun mergeDayForm(form: DayForm, baseline: DayForm, latest: DayForm): DayForm {
    fun <T> pick(yours: T, before: T, now: T): T = if (yours == before) now else yours
    return DayForm(
        sleepReflection = pick(form.sleepReflection, baseline.sleepReflection, latest.sleepReflection),
        sleepFactors = pick(form.sleepFactors, baseline.sleepFactors, latest.sleepFactors),
        dayTag = pick(form.dayTag, baseline.dayTag, latest.dayTag),
        morningNote = pick(form.morningNote, baseline.morningNote, latest.morningNote),
        weight = pick(form.weight, baseline.weight, latest.weight),
        waist = pick(form.waist, baseline.waist, latest.waist),
        sleepScore = pick(form.sleepScore, baseline.sleepScore, latest.sleepScore),
        hrv = pick(form.hrv, baseline.hrv, latest.hrv),
        bodyBatteryMax = pick(form.bodyBatteryMax, baseline.bodyBatteryMax, latest.bodyBatteryMax),
        nutritionLevel = pick(form.nutritionLevel, baseline.nutritionLevel, latest.nutritionLevel),
        habitTags = pick(form.habitTags, baseline.habitTags, latest.habitTags),
        eveningNote = pick(form.eveningNote, baseline.eveningNote, latest.eveningNote),
        stress = pick(form.stress, baseline.stress, latest.stress),
        bodyBatteryMin = pick(form.bodyBatteryMin, baseline.bodyBatteryMin, latest.bodyBatteryMin),
        steps = pick(form.steps, baseline.steps, latest.steps),
        activeMinutes = pick(form.activeMinutes, baseline.activeMinutes, latest.activeMinutes),
        sleepMinutes = pick(form.sleepMinutes, baseline.sleepMinutes, latest.sleepMinutes),
        restingHeartRate = pick(form.restingHeartRate, baseline.restingHeartRate, latest.restingHeartRate),
        avgHeartRate = pick(form.avgHeartRate, baseline.avgHeartRate, latest.avgHeartRate),
        trainingMinutes = pick(form.trainingMinutes, baseline.trainingMinutes, latest.trainingMinutes),
        trainingType = pick(form.trainingType, baseline.trainingType, latest.trainingType),
        trainingIntensity = pick(form.trainingIntensity, baseline.trainingIntensity, latest.trainingIntensity)
    )
}

/**
 * Skriver endringene i skjemaet inn på dagen slik den er lagret NÅ ([old]). Et felt som er
 * likt i [form] og [baseline] er ikke rørt, og beholder den lagrede verdien - også når en
 * synk har oppdatert den i mellomtiden. Et tømt felt slettes.
 *
 * Felter Health Connect også fyller ut merkes som beskyttet når du endrer eller tømmer
 * dem, så neste synk ikke tar tilbake den gamle verdien.
 */
fun applyDayForm(
    old: HealthDay?,
    date: String,
    baseline: DayForm,
    form: DayForm,
    /** true for dagens registrering: ingen valgte merker betyr da "ingen", ikke "ubesvart". */
    confirmsHabits: Boolean
): HealthDay {
    val base = old ?: HealthDay(date = date)
    val overrides = old.manualOverrideSet().toMutableSet()

    fun <T> pick(yours: T?, before: T?, stored: T?, protect: String? = null): T? {
        if (yours == before) return stored
        if (protect != null && yours != stored) overrides += protect
        return yours
    }
    fun whole(yours: String, before: String, stored: Int?, protect: String? = null): Int? =
        pick(yours.trim().toIntOrNull(), before.trim().toIntOrNull(), stored, protect)
    fun text(yours: String, before: String, stored: String?): String? =
        pick(yours.trim().ifBlank { null }, before.trim().ifBlank { null }, stored)

    val hrv = pick(form.hrvValue, baseline.hrvValue, base.hrvMs)
    // Health Connect fyller bare inn HRV der den mangler - en slettet verdi må derfor
    // beskyttes for ikke å komme tilbake.
    if (hrv == null && base.hrvMs != null) overrides += "hrvMs"

    val updated = base.copy(
        sleepReflection = text(form.sleepReflection, baseline.sleepReflection, base.sleepReflection),
        morningNote = text(form.morningNote, baseline.morningNote, base.morningNote),
        eveningNote = text(form.eveningNote, baseline.eveningNote, base.eveningNote),
        dayTag = pick(form.dayTag, baseline.dayTag, base.dayTag),
        nutritionLevel = pick(form.nutritionLevel, baseline.nutritionLevel, base.nutritionLevel),
        sleepFactors = form.sleepFactors.toSet().toSleepFactorsString(),
        // null = ubesvart, "" = ingen merker (se HealthDay). Retter du bare et tall på en
        // gammel dag, skal ikke det telle som at du har svart på vanene.
        habitTags = if (form.habitTags.isEmpty() && base.habitTags == null && !confirmsHabits) null
        else form.habitTags.toSet().toHabitTagsString(),
        waistCm = pick(form.waistValue, baseline.waistValue, base.waistCm),
        hrvMs = hrv,
        sleepScore = whole(form.sleepScore, baseline.sleepScore, base.sleepScore),
        stress = whole(form.stress, baseline.stress, base.stress),
        bodyBatteryMax = whole(form.bodyBatteryMax, baseline.bodyBatteryMax, base.bodyBatteryMax),
        bodyBatteryMin = whole(form.bodyBatteryMin, baseline.bodyBatteryMin, base.bodyBatteryMin),
        weightKg = pick(form.weightValue, baseline.weightValue, base.weightKg, "weightKg"),
        steps = whole(form.steps, baseline.steps, base.steps, "steps"),
        activeMinutes = whole(form.activeMinutes, baseline.activeMinutes, base.activeMinutes, "activeMinutes"),
        sleepMinutes = whole(form.sleepMinutes, baseline.sleepMinutes, base.sleepMinutes, "sleepMinutes"),
        restingHeartRate = whole(form.restingHeartRate, baseline.restingHeartRate, base.restingHeartRate, "restingHeartRate"),
        avgHeartRate = whole(form.avgHeartRate, baseline.avgHeartRate, base.avgHeartRate, "avgHeartRate"),
        trainingMinutes = whole(form.trainingMinutes, baseline.trainingMinutes, base.trainingMinutes, "trainingMinutes"),
        trainingType = pick(form.trainingType, baseline.trainingType, base.trainingType, "trainingType"),
        trainingIntensity = pick(form.trainingIntensity, baseline.trainingIntensity, base.trainingIntensity, "trainingIntensity"),
        source = "manual"
    )
    return updated.copy(manualOverrides = overrides.toManualOverridesString())
}

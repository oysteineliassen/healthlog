package no.healthlog.app

import android.content.Context
import no.healthlog.app.data.HealthDay
import java.time.LocalDate
import kotlin.math.roundToInt

enum class HealthScoreCriterionType { SLEEP, HRV, STRESS, STEPS, BODY_BATTERY }

/** Høyeste poeng per måling. */
const val HEALTH_SCORE_MAX_POINTS = 20

/** Færre målinger enn dette sier for lite til at dagen får en score. */
const val HEALTH_SCORE_MIN_CRITERIA = 3

/**
 * Ett kriterium i helse-scoren. [points] er null når målingen mangler, og da teller den
 * ikke med. [isPending] = finnes, men teller først når dagen er over (dagens skritt).
 */
data class HealthScoreCriterion(val type: HealthScoreCriterionType, val points: Int?, val isPending: Boolean = false)

data class HealthScoreBreakdown(
    /** 0-100, eller null når dagen har for få målinger. */
    val total: Int?,
    val criteria: List<HealthScoreCriterion>,
    /** HRV-spennet poengene er gradert over - vises i detaljvisningen. */
    val hrvRange: HrvScoreRange
) {
    val counted: Int get() = criteria.count { it.points != null }
    /** Alle fem målingene er med - kravet for å kunne bli rekord. */
    val isComplete: Boolean get() = counted == criteria.size
}

/**
 * Regner ut helse-scoren med DINE mål og ditt HRV-nivå. Alle steder som viser en score
 * (I dag, kalenderen, rekorder, oppsummeringer, treneren, widgeten) går gjennom denne, så
 * samme dag alltid får samme tall.
 *
 * Hver måling gir 0-20 poeng, gradert mellom en "faregrense" (0) og målet (20). Scoren er
 * andelen av poengene som var mulige med målingene som FINNES: en dag uten HRV-tall er
 * ikke en dårlig dag, den mangler bare et tall. Med alle fem målingene er scoren summen.
 */
class HealthScorer(
    private val sleepGoalMinutes: Int = 480,
    private val stepsGoal: Int = 8000,
    private val hrvRange: HrvScoreRange = HrvScoreRange.GENERIC,
    private val today: LocalDate = LocalDate.now()
) {
    fun score(day: HealthDay?): Int? = breakdown(day).total

    fun breakdown(day: HealthDay?): HealthScoreBreakdown {
        // Under 75 % av søvnmålet (6 t ved 8 t) regnes som en reell helserisiko, ikke
        // bare "litt lite" - derfor 0 poeng der.
        val sleep = day?.sleepMinutes?.let { graded(it.toDouble(), sleepGoalMinutes * 0.75, sleepGoalMinutes.toDouble()) }
        // Full uttelling ved snittet ditt (se personalHrvScoreRange).
        val hrv = day?.hrvMs?.let { graded(it, hrvRange.floor, hrvRange.goal) }
        // Lavere er bedre: 20 poeng ved 30 eller under, 0 ved 70 eller over.
        val stress = day?.stress?.let { graded(-it.toDouble(), -70.0, -30.0) }
        // Under 30 % av skrittmålet regnes dagen som i praksis stillesittende.
        val steps = day?.steps?.let { graded(it.toDouble(), stepsGoal * 0.3, stepsGoal.toDouble()) }
        // Dagens skritt er ikke ferdig talt: 500 skritt kl. 8 skal ikke dra ned scoren. De
        // teller når målet er nådd, ellers fra i morgen.
        val stepsPending = steps != null && steps < HEALTH_SCORE_MAX_POINTS && day.date == today.toString()
        val bodyBattery = day?.bodyBatteryMax?.let { graded(it.toDouble(), 40.0, 75.0) }

        val criteria = listOf(
            HealthScoreCriterion(HealthScoreCriterionType.SLEEP, sleep),
            HealthScoreCriterion(HealthScoreCriterionType.HRV, hrv),
            HealthScoreCriterion(HealthScoreCriterionType.STRESS, stress),
            HealthScoreCriterion(HealthScoreCriterionType.STEPS, if (stepsPending) null else steps, isPending = stepsPending),
            HealthScoreCriterion(HealthScoreCriterionType.BODY_BATTERY, bodyBattery)
        )
        val points = criteria.mapNotNull { it.points }
        val total = if (points.size < HEALTH_SCORE_MIN_CRITERIA) null
        else (points.sum() * 100.0 / (points.size * HEALTH_SCORE_MAX_POINTS)).roundToInt()
        return HealthScoreBreakdown(total, criteria, hrvRange)
    }

    /**
     * Gradert uttelling mellom [floor] (0 poeng) og [goal] (full uttelling). Under [floor]
     * gis ingen poeng i det hele tatt - ingen trøstepremie for en reell risiko.
     */
    private fun graded(value: Double, floor: Double, goal: Double): Int {
        if (goal <= floor) return if (value >= goal) HEALTH_SCORE_MAX_POINTS else 0
        return (((value - floor) / (goal - floor)).coerceIn(0.0, 1.0) * HEALTH_SCORE_MAX_POINTS).roundToInt()
    }

    companion object {
        /** Med målene fra innstillingene og HRV-nivået fra [allDays]. */
        fun forUser(context: Context, allDays: List<HealthDay>): HealthScorer = HealthScorer(
            sleepGoalMinutes = GoalPreferences.getSleepGoalMinutes(context),
            stepsGoal = GoalPreferences.getStepsGoal(context),
            hrvRange = personalHrvScoreRange(allDays)
        )
    }
}

fun healthScoreStatus(context: Context, score: Int?): String = context.getString(
    when {
        score == null -> R.string.health_score_status_missing
        score >= 80 -> R.string.health_score_status_great
        score >= 60 -> R.string.health_score_status_good
        score >= 40 -> R.string.health_score_status_ok
        else -> R.string.health_score_status_poor
    }
)

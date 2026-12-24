package no.healthlog.app

import no.healthlog.app.data.HealthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HealthScoreTest {

    private val today = LocalDate.of(2026, 12, 9)
    private val scorer = HealthScorer(sleepGoalMinutes = 480, stepsGoal = 8000, today = today)
    private val full = HealthDay(
        date = "2026-12-08", sleepMinutes = 480, hrvMs = 40.0, stress = 30, steps = 8000, bodyBatteryMax = 75
    )

    @Test
    fun `all five measurements at goal give 100`() {
        assertEquals(100, scorer.score(full))
        assertTrue(scorer.breakdown(full).isComplete)
    }

    @Test
    fun `all five at the danger limit give 0`() {
        assertEquals(0, scorer.score(full.copy(sleepMinutes = 360, hrvMs = 20.0, stress = 70, steps = 2400, bodyBatteryMax = 40)))
    }

    @Test
    fun `points are graded between limit and goal`() {
        // Halvveis mellom 6 og 8 timer: 10 av 20 poeng, resten fullt.
        assertEquals(90, scorer.score(full.copy(sleepMinutes = 420)))
        assertEquals(90, scorer.score(full.copy(stress = 50)))
    }

    @Test
    fun `missing measurements do not lower the score`() {
        assertEquals(100, scorer.score(full.copy(hrvMs = null, stress = null)))
        // 10 + 20 + 20 av 60 mulige.
        assertEquals(83, scorer.score(full.copy(sleepMinutes = 420, hrvMs = null, stress = null)))
        assertFalse(scorer.breakdown(full.copy(hrvMs = null)).isComplete)
    }

    @Test
    fun `too few measurements give no score`() {
        assertNull(scorer.score(null))
        assertNull(scorer.score(HealthDay(date = "2026-12-08")))
        assertNull(scorer.score(HealthDay(date = "2026-12-08", sleepMinutes = 480, steps = 9000)))
    }

    @Test
    fun `steps for today count only once the goal is reached`() {
        val morning = full.copy(date = today.toString(), steps = 500)
        val breakdown = scorer.breakdown(morning)
        assertEquals(100, breakdown.total)
        assertTrue(breakdown.criteria.first { it.type == HealthScoreCriterionType.STEPS }.isPending)
        assertEquals(4, breakdown.counted)
        assertTrue(scorer.breakdown(full.copy(date = today.toString())).isComplete)
        // I går er dagen over, og de få skrittene teller.
        assertEquals(80, scorer.score(full.copy(steps = 500)))
    }

    @Test
    fun `your own goals are used`() {
        val own = HealthScorer(sleepGoalMinutes = 420, stepsGoal = 6000, today = today)
        assertEquals(100, own.score(full.copy(sleepMinutes = 420, steps = 6000)))
    }
}

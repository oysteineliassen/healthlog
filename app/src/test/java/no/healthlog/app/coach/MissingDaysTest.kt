package no.healthlog.app.coach

import no.healthlog.app.data.HealthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MissingDaysTest {

    private val today = LocalDate.of(2026, 12, 24)

    private fun day(ago: Long, complete: Boolean = true) = HealthDay(
        date = today.minusDays(ago).toString(),
        steps = 9000,
        sleepScore = 70.takeIf { complete },
        hrvMs = 35.0.takeIf { complete },
        stress = 30.takeIf { complete },
        bodyBatteryMax = 60.takeIf { complete },
        bodyBatteryMin = 10.takeIf { complete }
    )

    @Test
    fun `lists the days without numbers, newest first`() {
        val days = (4L..20L).map { day(it) } + day(2, complete = false)
        val missing = missingDays(days, today)
        // I går og for tre dager siden finnes ikke i det hele tatt, for to dager siden er tom.
        assertEquals(listOf(1L, 2L, 3L).map { today.minusDays(it) }, missing.map { it.date })
        assertEquals(ManualMetric.entries.toSet(), missing.first().metrics)
    }

    @Test
    fun `today is never missing`() {
        val days = (1L..20L).map { day(it) }
        assertTrue(missingDays(days, today).isEmpty())
    }

    @Test
    fun `a metric you do not use is not asked for`() {
        val days = (1L..20L).map { day(it).copy(hrvMs = null, stress = if (it == 5L) null else 30) }
        assertEquals(listOf(MissingDay(today.minusDays(5), setOf(ManualMetric.STRESS))), missingDays(days, today))
    }

    @Test
    fun `half a Body Battery reading counts as missing`() {
        val days = (1L..20L).map { if (it == 1L) day(it).copy(bodyBatteryMin = null) else day(it) }
        assertEquals(setOf(ManualMetric.BODY_BATTERY), missingDays(days, today).single().metrics)
    }

    @Test
    fun `nothing is asked for before you started or when nothing is tracked`() {
        assertTrue(missingDays(emptyList(), today).isEmpty())
        assertTrue(missingDays((1L..20L).map { day(it, complete = false) }, today).isEmpty())
        // Begynte for fire dager siden: dagene før det er ikke hull.
        assertEquals(1, missingDays((2L..4L).map { day(it) }, today).size)
    }
}

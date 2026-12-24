package no.healthlog.app

import no.healthlog.app.data.HealthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthViewModelTest {

    @Test
    fun `weightChange returns null with fewer than two measurements`() {
        assertNull(weightChange(emptyList()))
        assertNull(weightChange(listOf(HealthDay(date = "2026-09-16", weightKg = 80.0))))
    }

    @Test
    fun `weightChange returns difference between first and last of last 14 days`() {
        val days = (1..5).map { i ->
            HealthDay(date = "2026-09-0$i", weightKg = 80.0 + i)
        }
        // Sortert stigende: 81, 82, 83, 84, 85 -> siste minus første = 4.0
        assertEquals(4.0, weightChange(days)!!, 0.0001)
    }

    @Test
    fun `weightChange sorts by date regardless of input order`() {
        val days = listOf(
            HealthDay(date = "2026-09-03", weightKg = 83.0),
            HealthDay(date = "2026-09-01", weightKg = 80.0),
            HealthDay(date = "2026-09-02", weightKg = 81.0)
        )
        assertEquals(3.0, weightChange(days)!!, 0.0001)
    }

    @Test
    fun `weightChange ignores days without a weight value`() {
        val days = listOf(
            HealthDay(date = "2026-09-01", weightKg = 80.0),
            HealthDay(date = "2026-09-02", weightKg = null),
            HealthDay(date = "2026-09-03", weightKg = 82.0)
        )
        assertEquals(2.0, weightChange(days)!!, 0.0001)
    }
}

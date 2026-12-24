package no.healthlog.app.garmin

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SyncWindowTest {

    private val today = LocalDate.of(2026, 12, 24)

    @Test
    fun `a sync from yesterday fetches the usual three days`() {
        assertEquals(LocalDate.of(2026, 12, 21), syncStartDate(today.minusDays(1), today))
        assertEquals(LocalDate.of(2026, 12, 22), syncStartDate(today, today))
    }

    @Test
    fun `a longer gap is fetched from where the last sync stopped`() {
        assertEquals(LocalDate.of(2026, 12, 12), syncStartDate(LocalDate.of(2026, 12, 14), today))
    }

    @Test
    fun `never further back than Health Connect allows`() {
        val oldest = today.minusDays(28)
        assertEquals(oldest, syncStartDate(null, today))
        assertEquals(oldest, syncStartDate(LocalDate.of(2026, 1, 1), today))
    }

    @Test
    fun `a clock set back does not stop the sync`() {
        assertEquals(today.minusDays(2), syncStartDate(today.plusDays(10), today))
    }
}

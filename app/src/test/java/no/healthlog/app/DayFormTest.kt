package no.healthlog.app

import no.healthlog.app.data.HealthDay
import no.healthlog.app.data.manualOverrideSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayFormTest {

    private val date = "2026-12-09"
    private val stored = HealthDay(
        date = date, weightKg = 85.5, hrvMs = 35.0, stress = 18, steps = 5000, restingHeartRate = 61,
        morningNote = "Tur", updatedAt = 0
    )

    private fun save(old: HealthDay?, baseline: DayForm, form: DayForm, confirmsHabits: Boolean = false) =
        applyDayForm(old, date, baseline, form, confirmsHabits)

    @Test
    fun `text written before the day arrives from the sync is kept`() {
        val empty = (null as HealthDay?).toDayForm()
        val typed = empty.copy(morningNote = "Skitur", weight = "85,2")
        val merged = mergeDayForm(typed, empty, stored.toDayForm())
        assertEquals("Skitur", merged.morningNote)
        assertEquals("85,2", merged.weight)
        // Felter du ikke har rørt fylles ut.
        assertEquals("5000", merged.steps)
        assertEquals("35", merged.hrv)
    }

    @Test
    fun `untouched fields keep what a sync stored in the meantime`() {
        val baseline = stored.toDayForm()
        val form = baseline.copy(eveningNote = "Bra dag")
        val result = save(stored.copy(steps = 9200), baseline, form)
        assertEquals(9200, result.steps)
        assertEquals("Bra dag", result.eveningNote)
        // Skrittene er ikke låst - neste synk kan fortsatt oppdatere dem.
        assertFalse("steps" in result.manualOverrideSet())
    }

    @Test
    fun `a cleared number is deleted and stays deleted after the next sync`() {
        val baseline = stored.toDayForm()
        val result = save(stored, baseline, baseline.copy(stress = "", hrv = " ", restingHeartRate = ""))
        assertNull(result.stress)
        assertNull(result.hrvMs)
        assertNull(result.restingHeartRate)
        assertEquals(setOf("hrvMs", "restingHeartRate"), result.manualOverrideSet())
    }

    @Test
    fun `a changed number is stored and protected from the sync`() {
        val baseline = stored.toDayForm()
        val result = save(stored, baseline, baseline.copy(steps = "7000", weight = "84,9"))
        assertEquals(7000, result.steps)
        assertEquals(84.9, result.weightKg!!, 0.0)
        assertEquals(setOf("steps", "weightKg"), result.manualOverrideSet())
    }

    @Test
    fun `saving after a reset does not bring the old number back`() {
        val corrected = stored.copy(steps = 100, manualOverrides = "steps")
        val baseline = corrected.toDayForm()
        // Tilbakestill: feltet regnes som urørt, og databasen har fått det ferske tallet.
        val form = baseline.copy(steps = "100").withFieldFrom(baseline, "steps")
        val result = save(stored.copy(steps = 8000, manualOverrides = null), baseline, form)
        assertEquals(8000, result.steps)
        assertTrue(result.manualOverrideSet().isEmpty())
    }

    @Test
    fun `only real differences count as unsaved changes`() {
        val baseline = stored.toDayForm()
        assertFalse(baseline.copy(weight = "85,50", morningNote = "Tur ").differsFrom(baseline))
        assertTrue(baseline.copy(weight = "85,4").differsFrom(baseline))
        assertTrue(baseline.copy(stress = "").differsFrom(baseline))
    }

    @Test
    fun `habits are only recorded as none when the form is today's entry`() {
        val baseline = stored.toDayForm()
        assertNull(save(stored, baseline, baseline.copy(stress = "20")).habitTags)
        assertEquals("", save(stored, baseline, baseline, confirmsHabits = true).habitTags)
        assertEquals("Alkohol", save(stored, baseline, baseline.copy(habitTags = listOf("Alkohol"))).habitTags)
    }

    @Test
    fun `out of range numbers make the form invalid`() {
        assertTrue(DayForm().isValid)
        assertTrue(DayForm(weight = "85,5", stress = "18").isValid)
        assertFalse(DayForm(stress = "118").isValid)
        assertFalse(DayForm(weight = "abc").isValid)
        assertFalse(DayForm(sleepMinutes = "7,5").isValid)
    }

    @Test
    fun `a new day is created from the form`() {
        val empty = DayForm()
        val result = save(null, empty, empty.copy(stress = "25"))
        assertEquals(date, result.date)
        assertEquals(25, result.stress)
    }
}

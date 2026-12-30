package no.healthlog.app.garmin

import no.healthlog.app.data.HealthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bruker en oppdiktet eksport (se SyntheticGarminExport) i norsk tid. Filene og
 * fasit-tallene er kontrollert mot Garmins egen FIT SDK (Python).
 */
class GarminFitImportTest {

    private val date = SyntheticGarminExport.date

    private fun summary(): List<GarminDayData> =
        summarizeGarminFiles(extractFitFiles(SyntheticGarminExport.zip()).map(::decodeFit), SyntheticGarminExport.zone)

    @Test
    fun `all fit files in the zip are found and decoded`() {
        val files = extractFitFiles(SyntheticGarminExport.zip())
        assertEquals(SyntheticGarminExport.FIT_FILE_COUNT, files.size)
        files.forEach { assertTrue(decodeFit(it).isNotEmpty()) }
    }

    @Test
    fun `one export gives exactly one day, without stray days from the minutes around midnight`() {
        val days = summary()
        assertEquals(listOf(date), days.map { it.date })
    }

    @Test
    fun `sleep score, stages and duration come from the sleep file`() {
        val day = summary().single()
        assertEquals(76, day.sleepScore)
        assertEquals(62, day.deepSleepMinutes)
        assertEquals(231, day.lightSleepMinutes)
        assertEquals(84, day.remSleepMinutes)
        assertEquals(23, day.sleepAwakeMinutes)
        assertEquals(377, day.sleepMinutes) // dyp + lett + REM
    }

    @Test
    fun `hrv, resting heart rate, stress and body battery`() {
        val day = summary().single()
        assertEquals(52.5, day.hrvMs!!, 0.01)
        assertEquals(61, day.restingHeartRate)
        assertEquals(33, day.stress) // uten negative verdier og uten å telle overlappet to ganger
        assertEquals(88, day.bodyBatteryMax)
        assertEquals(19, day.bodyBatteryMin)
    }

    @Test
    fun `merge overwrites with garmin values but keeps manually corrected fields and other data`() {
        val old = HealthDay(
            date = date.toString(),
            steps = 9000,
            stress = 40,
            restingHeartRate = 50,
            eveningNote = "Fin dag",
            manualOverrides = "restingHeartRate"
        )
        val merged = mergeGarminDay(old, summary().single())
        assertEquals(33, merged.stress)
        assertEquals(50, merged.restingHeartRate) // rettet manuelt - beholdes
        assertEquals(9000, merged.steps)
        assertEquals("Fin dag", merged.eveningNote)
        assertEquals(76, merged.sleepScore)
    }

    @Test
    fun `merge into an empty day creates it`() {
        val merged = mergeGarminDay(null, GarminDayData(date, hrvMs = 44.0))
        assertEquals(date.toString(), merged.date)
        assertEquals(44.0, merged.hrvMs!!, 0.01)
        assertNull(merged.stress)
    }

    @Test
    fun `non-fit content is ignored`() {
        assertTrue(extractFitFiles("hei".toByteArray()).isEmpty())
    }
}

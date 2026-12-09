package no.healthlog.app.screenshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Linjene er satt opp med plasseringer fra ekte skjermbilder av Garmin Connect
 * (891 px brede, uka 3.–9. desember).
 */
class GarminScreenshotParserTest {

    private val today = LocalDate.of(2026, 12, 9)

    private fun line(text: String, x: Int, y: Int, w: Int = 120, h: Int = 34) =
        OcrLine(text, x, y - h / 2, x + w, y + h / 2)

    /** Ukedag og dato til venstre, slik hvert kort starter. */
    private fun dayLabel(weekday: String, date: String, y: Int) =
        listOf(line(weekday, 70, y), line(date, 70, y + 42, w = 140))

    @Test
    fun readsSleepScoreAndDuration() {
        val lines = listOf(
            line("Søvn", 104, 203),
            line("3.–9. des.", 380, 455),
            line("Gjennomsnittlig sengetid", 35, 540, w = 280)
        ) + dayLabel("onsdag", "9. desember", 677) + listOf(
            line("64", 584, 677, w = 32), line("Poengsum", 495, 719), line("5t", 796, 677, w = 26), line("Varighet", 728, 719)
        ) + dayLabel("tirsdag", "8. desember", 856) + listOf(
            line("40", 584, 856, w = 32), line("Poengsum", 495, 898), line("3t 8m", 729, 856, w = 92), line("Varighet", 728, 898)
        ) + dayLabel("torsdag", "3. desember", 1751) + listOf(
            line("70", 584, 1751, w = 32), line("Poengsum", 495, 1793), line("6t 34m", 729, 1751, w = 92), line("Varighet", 728, 1793)
        )
        val parsed = parseGarminScreenshot(lines, today)
        assertEquals(GarminScreen.SLEEP, parsed.screen)
        val byDate = parsed.days.associateBy { it.date }
        assertEquals(64, byDate[LocalDate.of(2026, 12, 9)]!!.sleepScore)
        assertEquals(300, byDate[LocalDate.of(2026, 12, 9)]!!.sleepMinutes)
        assertEquals(188, byDate[LocalDate.of(2026, 12, 8)]!!.sleepMinutes)
        assertEquals(394, byDate[LocalDate.of(2026, 12, 3)]!!.sleepMinutes)
        assertEquals(70, byDate[LocalDate.of(2026, 12, 3)]!!.sleepScore)
    }

    @Test
    fun takesNightlyHrvNotSevenDayAverage() {
        val lines = listOf(
            line("Pulsvariasjonsstatus", 157, 204, w = 320),
            line("3.–9. des.", 378, 307),
            line("33 ms", 35, 410), line("Søvn - gjennomsnittlig", 35, 448, w = 250),
            line("31 ms", 463, 410), line("Våken - gjennomsnittlig", 463, 448, w = 260)
        ) + dayLabel("onsdag", "9. des.", 610) + listOf(
            line("● 33 ms", 404, 595), line("7 d gjenno", 404, 634), line("msnitt", 404, 672),
            line("35 ms", 738, 595, w = 84), line("Gjennomsnitt", 663, 634, w = 160), line("over natten", 690, 672)
        ) + dayLabel("lørdag", "5. des.", 1389) + listOf(
            line("■ 30 ms", 404, 1374), line("7 d gjenno", 404, 1413),
            line("40 ms", 738, 1374, w = 84), line("Gjennomsnitt", 663, 1413, w = 160)
        )
        val parsed = parseGarminScreenshot(lines, today)
        assertEquals(GarminScreen.HRV, parsed.screen)
        val byDate = parsed.days.associateBy { it.date }
        assertEquals(35.0, byDate[LocalDate.of(2026, 12, 9)]!!.hrvMs!!, 0.0)
        assertEquals(40.0, byDate[LocalDate.of(2026, 12, 5)]!!.hrvMs!!, 0.0)
        assertEquals(2, parsed.days.size)
    }

    @Test
    fun readsStressWithoutTheWeeklyAverage() {
        val lines = listOf(
            line("Stress", 104, 203),
            line("3.–9. des.", 380, 455),
            line("31", 35, 518, w = 40), line("Gjennomsnittlig stressnivå", 35, 557, w = 300)
        ) + dayLabel("onsdag", "9. desember", 695) + listOf(line("18", 672, 715, w = 38)) +
            dayLabel("mandag", "7. desember", 1053) + listOf(line("41", 672, 1073, w = 38))
        val parsed = parseGarminScreenshot(lines, today)
        assertEquals(GarminScreen.STRESS, parsed.screen)
        assertEquals(listOf(18, 41), parsed.days.sortedByDescending { it.date }.map { it.stress })
    }

    @Test
    fun readsBodyBatteryHighAndLow() {
        val lines = listOf(
            line("Body Battery", 104, 203, w = 200),
            line("Daglig høyt", 305, 541), line("Daglig lavt", 513, 541)
        ) + dayLabel("onsdag", "9. desember", 695) + listOf(
            line("65", 584, 695, w = 32), line("Høyt", 563, 737, w = 52), line("9", 806, 695, w = 16), line("Lavt", 774, 737, w = 48)
        ) + dayLabel("torsdag", "3. desember", 1769) + listOf(
            line("52", 584, 1769, w = 32), line("Høyt", 563, 1811, w = 52), line("14", 794, 1769, w = 28), line("Lavt", 774, 1811, w = 48)
        )
        val parsed = parseGarminScreenshot(lines, today)
        assertEquals(GarminScreen.BODY_BATTERY, parsed.screen)
        val byDate = parsed.days.associateBy { it.date }
        assertEquals(65, byDate[LocalDate.of(2026, 12, 9)]!!.bodyBatteryMax)
        assertEquals(9, byDate[LocalDate.of(2026, 12, 9)]!!.bodyBatteryMin)
        assertEquals(52, byDate[LocalDate.of(2026, 12, 3)]!!.bodyBatteryMax)
        assertEquals(14, byDate[LocalDate.of(2026, 12, 3)]!!.bodyBatteryMin)
    }

    @Test
    fun bodyBatteryKeepsTheHighValueWhenTheLowOneIsMissing() {
        // Tekstgjenkjenningen fant ikke det ensifrede "9" på første kort.
        val lines = listOf(line("Body Battery", 104, 203, w = 200)) +
            dayLabel("onsdag", "9. desember", 695) + listOf(
                line("65", 584, 695, w = 32), line("Høyt", 563, 737, w = 52), line("Lavt", 774, 737, w = 48)
            ) + dayLabel("tirsdag", "8. desember", 874) + listOf(
                line("40", 584, 874, w = 32), line("Høyt", 563, 916, w = 52), line("5", 806, 874, w = 16), line("Lavt", 774, 916, w = 48)
            )
        val byDate = parseGarminScreenshot(lines, today).days.associateBy { it.date }
        assertEquals(65, byDate[LocalDate.of(2026, 12, 9)]!!.bodyBatteryMax)
        assertNull(byDate[LocalDate.of(2026, 12, 9)]!!.bodyBatteryMin)
        assertEquals(40, byDate[LocalDate.of(2026, 12, 8)]!!.bodyBatteryMax)
        assertEquals(5, byDate[LocalDate.of(2026, 12, 8)]!!.bodyBatteryMin)
    }

    @Test
    fun singleDigitReadAsLookalikeLetterIsStillUsed() {
        val lines = listOf(line("Body Battery", 104, 203, w = 200)) +
            dayLabel("onsdag", "9. desember", 695) + listOf(
                line("65", 584, 695, w = 32), line("Høyt", 563, 737, w = 52), line("g", 806, 695, w = 16), line("Lavt", 774, 737, w = 48)
            )
        val day = parseGarminScreenshot(lines, today).days.single()
        assertEquals(65, day.bodyBatteryMax)
        assertEquals(9, day.bodyBatteryMin)
    }

    @Test
    fun mergesScreenshotsPerDay() {
        val d = LocalDate.of(2026, 12, 9)
        val merged = mergeScreenshotDays(
            listOf(
                ParsedScreenshot(GarminScreen.SLEEP, listOf(ScreenshotDay(d, sleepScore = 64))),
                ParsedScreenshot(GarminScreen.STRESS, listOf(ScreenshotDay(d, stress = 18)))
            )
        )
        assertEquals(1, merged.size)
        assertEquals(64, merged[0].sleepScore)
        assertEquals(18, merged[0].stress)
    }

    @Test
    fun dateInTheFutureBelongsToLastYear() {
        assertEquals(LocalDate.of(2025, 12, 30), parseDate("30. desember", today))
        assertNull(parseDate("3.–9. des.", today))
        assertNull(parseDate("7 d gjenno", today))
    }

    @Test
    fun unknownScreenGivesNothing() {
        val parsed = parseGarminScreenshot(listOf(line("Hei", 0, 0)), today)
        assertNull(parsed.screen)
        assertTrue(parsed.days.isEmpty())
    }
}

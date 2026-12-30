package no.healthlog.app.screenshot

import no.healthlog.app.data.HealthDay
import no.healthlog.app.data.manualOverrideSet
import no.healthlog.app.data.toManualOverridesString
import java.time.LocalDate
import kotlin.math.abs

/**
 * Leser ukeslistene i Garmin Connect (Søvn, Pulsvariasjonsstatus, Stress, Body Battery)
 * fra tekstgjenkjenningen av et skjermbilde. Ren Kotlin uten Android, så den kan testes
 * med linjene slik ML Kit gir dem: tekst pluss plassering på bildet.
 *
 * Hvert dagskort har en ukedag og en dato ("9. desember") til venstre og tallene til
 * høyre. Datoene er ankere: alt som står i samme kort som en dato hører til den dagen.
 * Har listen to tall per dag, avgjør etikettene i kortene ("Høyt"/"Lavt" osv.) hvilken
 * kolonne som er hvilken - et tall som ikke ble lest skal aldri erstattes av naboen.
 */

/** Én tekstlinje fra tekstgjenkjenningen, med plassering i piksler. */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

/** Et utsnitt av bildet, i piksler. */
data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int)

enum class GarminScreen { SLEEP, HRV, STRESS, BODY_BATTERY }

/** Verdiene for én dag. Null = ikke på skjermbildet, eller ikke lest. */
data class ScreenshotDay(
    val date: LocalDate,
    val sleepScore: Int? = null,
    val sleepMinutes: Int? = null,
    val hrvMs: Double? = null,
    val stress: Int? = null,
    val bodyBatteryMax: Int? = null,
    val bodyBatteryMin: Int? = null
) {
    /** Slår sammen to lesinger av samme dag; verdiene i [other] vinner der begge har en. */
    fun merge(other: ScreenshotDay) = ScreenshotDay(
        date = date,
        sleepScore = other.sleepScore ?: sleepScore,
        sleepMinutes = other.sleepMinutes ?: sleepMinutes,
        hrvMs = other.hrvMs ?: hrvMs,
        stress = other.stress ?: stress,
        bodyBatteryMax = other.bodyBatteryMax ?: bodyBatteryMax,
        bodyBatteryMin = other.bodyBatteryMin ?: bodyBatteryMin
    )

    /** true når denne listen skulle gitt flere tall for dagen enn den gjorde. */
    fun isIncomplete(screen: GarminScreen): Boolean = when (screen) {
        GarminScreen.SLEEP -> sleepScore == null
        GarminScreen.HRV -> hrvMs == null
        GarminScreen.STRESS -> stress == null
        GarminScreen.BODY_BATTERY -> bodyBatteryMax == null || bodyBatteryMin == null
    }

    val isEmpty: Boolean
        get() = listOf(sleepScore, sleepMinutes, hrvMs, stress, bodyBatteryMax, bodyBatteryMin).all { it == null }

    /**
     * Stress og Body Battery gjelder hele døgnet, og er ikke ferdige før dagen er over.
     * Søvnscore og HRV gjelder natten, og er endelige fra morgenen av.
     */
    val hasDaytimeValues: Boolean get() = stress != null || bodyBatteryMax != null || bodyBatteryMin != null

    fun withoutDaytimeValues() = copy(stress = null, bodyBatteryMax = null, bodyBatteryMin = null)

    /** Dagen med tallene fra skjermbildet lagt inn. Tall som mangler lar det gamle stå. */
    fun applyTo(old: HealthDay?): HealthDay {
        val base = old ?: HealthDay(date = date.toString())
        val newSleep = sleepMinutes?.takeIf { base.sleepMinutes == null }
        val overrides = old.manualOverrideSet() +
            setOfNotNull("hrvMs".takeIf { hrvMs != null }, "sleepMinutes".takeIf { newSleep != null })
        return base.copy(
            sleepScore = sleepScore ?: base.sleepScore,
            sleepMinutes = newSleep ?: base.sleepMinutes,
            hrvMs = hrvMs ?: base.hrvMs,
            stress = stress ?: base.stress,
            bodyBatteryMax = bodyBatteryMax ?: base.bodyBatteryMax,
            bodyBatteryMin = bodyBatteryMin ?: base.bodyBatteryMin,
            manualOverrides = overrides.toManualOverridesString()
        )
    }
}

/**
 * Resultatet for ett skjermbilde: hvilken liste det var, dagene som ble funnet (også de
 * uten lesbare tall), og hvor på bildet tallene for hver dag står.
 */
data class ParsedScreenshot(
    val screen: GarminScreen?,
    val days: List<ScreenshotDay>,
    val valueRegions: Map<LocalDate, Region> = emptyMap(),
    /** [screen] er en gjetning som må bekreftes: bildet har bare datoer og tall, ingen tekst som sier hva de er. */
    val isGuess: Boolean = false
)

private val MONTHS = listOf(
    "jan", "feb", "mar", "apr", "mai", "jun", "jul", "aug", "sep", "okt", "nov", "des"
)
private val ENGLISH_MONTHS = mapOf("may" to 5, "oct" to 10, "dec" to 12)

// "9. desember", "9. des.", "9 Dec" - men ikke "3.–9. des." i overskriften.
private val DATE = Regex("""(?<![\d–-])(\d{1,2})\.?\s+([a-zæøå]{3,})\.?""")
// Ringen ved siden av stresstallet kan bli lest som et tegn etter tallet ("18 O").
private val PLAIN_NUMBER = Regex("""^\D{0,2}(\d{1,3})(?:\s+\D{1,2})?$""")
private val MS_VALUE = Regex("""(\d{1,3})\s*ms""")
private val DURATION = Regex("""^(\d{1,2})\s*[th](?:\s*(\d{1,2})\s*m(?:in)?)?$""")

// Etikettene under tallene, brukt til å finne kolonnene.
private val SCORE_LABEL = Regex("""^(poengsum|score)$""")
private val DURATION_LABEL = Regex("""^(varighet|duration)$""")
private val NIGHT_LABEL = Regex("""^(gjennomsnitt|over natten|overnight.*)$""")
private val WEEK_LABEL = Regex("""^7\s?d.*$""")
private val HIGH_LABEL = Regex("""^(høyt|high)$""")
private val LOW_LABEL = Regex("""^(lavt|low)$""")

/**
 * Hvilken liste bildet viser, eller null. Søvn, HRV og Body Battery kjennes også igjen på
 * etikettene i dagskortene, så overskriften trenger ikke være med. Stresslisten har ingen
 * etiketter - se readGarminScreenshot for hva som skjer da.
 */
fun detectScreen(lines: List<OcrLine>): GarminScreen? {
    val all = lines.joinToString("\n") { it.text.lowercase() }
    fun hasLabel(label: Regex) = lines.any { label.matches(it.text.trim().lowercase()) }
    return when {
        "pulsvariasjon" in all || "over natten" in all || "hrv" in all || "overnight" in all -> GarminScreen.HRV
        "body battery" in all || (hasLabel(HIGH_LABEL) && hasLabel(LOW_LABEL)) -> GarminScreen.BODY_BATTERY
        "stressnivå" in all || "stress level" in all || lines.any { it.text.trim().equals("stress", ignoreCase = true) } ->
            GarminScreen.STRESS
        "poengsum" in all || "varighet" in all || "søvn" in all || "sleep" in all -> GarminScreen.SLEEP
        else -> null
    }
}

/** Datoen i en linje, eller null. Året er det siste der datoen ikke ligger etter [today]. */
internal fun parseDate(text: String, today: LocalDate): LocalDate? {
    val line = text.lowercase().trim()
    if ('–' in line || '-' in line) return null
    val m = DATE.find(line) ?: return null
    val day = m.groupValues[1].toInt()
    val word = m.groupValues[2]
    val month = MONTHS.indexOfFirst { word.startsWith(it) }.takeIf { it >= 0 }?.plus(1)
        ?: ENGLISH_MONTHS.entries.firstOrNull { word.startsWith(it.key) }?.value
        ?: return null
    return listOf(today.year, today.year - 1)
        .mapNotNull { year -> runCatching { LocalDate.of(year, month, day) }.getOrNull() }
        .firstOrNull { !it.isAfter(today) }
}

fun parseGarminScreenshot(
    lines: List<OcrLine>,
    today: LocalDate = LocalDate.now(),
    /** Listen det antas å være når bildet selv ikke sier det. */
    assumed: GarminScreen? = null
): ParsedScreenshot {
    val screen = detectScreen(lines) ?: assumed ?: return ParsedScreenshot(null, emptyList())
    val anchors = lines.mapNotNull { line -> parseDate(line.text, today)?.let { line to it } }
        .distinctBy { it.second }
        .sortedBy { it.first.centerY }
    if (anchors.isEmpty()) return ParsedScreenshot(screen, emptyList())

    // Avstanden mellom to kort som står rett under hverandre (den minste), så vi vet hvor
    // langt opp og ned et kort strekker seg. Ett kort alene: anslått fra linjehøyden.
    val lineHeight = anchors.first().first.let { it.bottom - it.top }.coerceAtLeast(10)
    val spacing = anchors.zipWithNext { a, b -> b.first.centerY - a.first.centerY }
        .filter { it > lineHeight }
        .minOrNull() ?: (lineHeight * 5)
    val rightEdge = lines.maxOf { it.right }

    val regions = anchors.associate { (anchor, date) ->
        date to Region(
            left = anchor.right,
            top = (anchor.centerY - spacing * 0.6).toInt(),
            right = rightEdge,
            bottom = (anchor.centerY + spacing * 0.4).toInt()
        )
    }
    fun linesIn(r: Region) = lines.filter { it.centerY > r.top && it.centerY < r.bottom && it.left > r.left }
    val cardLines = regions.values.flatMap(::linesIn)

    val days = anchors.map { (_, date) ->
        val inCard = linesIn(regions.getValue(date))
        when (screen) {
            GarminScreen.SLEEP -> {
                val columns = Columns.of(cardLines, SCORE_LABEL, DURATION_LABEL)
                val scores = inCard.mapNotNull { l -> plainNumber(l.text)?.takeIf { it in 0..100 }?.let { l.centerX to it } }
                val minutes = inCard.firstNotNullOfOrNull { duration(it.text) }?.takeIf { it in 1..24 * 60 }
                // Er varigheten feillest som et tall ("5t" -> "51"), står det i feil kolonne.
                val score = if (columns != null) columns.first(scores) else scores.firstOrNull()?.second
                ScreenshotDay(date, sleepScore = score, sleepMinutes = minutes)
            }
            GarminScreen.HRV -> {
                // 7-dagers snitt i midten, natten til høyre. Bare natten skal lagres.
                val values = inCard.mapNotNull { l ->
                    MS_VALUE.find(l.text)?.let { l.centerX to it.groupValues[1].toInt() }
                }.filter { it.second in 5..250 }.sortedBy { it.first }
                val columns = Columns.of(cardLines, WEEK_LABEL, NIGHT_LABEL)
                val night = if (columns != null) columns.second(values) else values.takeIf { it.size >= 2 }?.last()?.second
                ScreenshotDay(date, hrvMs = night?.toDouble())
            }
            GarminScreen.STRESS ->
                ScreenshotDay(date, stress = inCard.firstNotNullOfOrNull { l -> plainNumber(l.text)?.takeIf { it in 0..100 } })
            GarminScreen.BODY_BATTERY -> {
                val values = inCard.mapNotNull { l -> (plainNumber(l.text) ?: lookalikeDigit(l.text))?.let { l.centerX to it } }
                    .filter { it.second in 0..100 }
                    .sortedBy { it.first }
                val columns = Columns.of(cardLines, HIGH_LABEL, LOW_LABEL)
                when {
                    columns != null ->
                        ScreenshotDay(date, bodyBatteryMax = columns.first(values), bodyBatteryMin = columns.second(values))
                    // Uten etiketter: høyt står til venstre for lavt.
                    values.size >= 2 ->
                        ScreenshotDay(date, bodyBatteryMax = values.first().second, bodyBatteryMin = values.last().second)
                    else -> ScreenshotDay(date)
                }
            }
        }
    }
    return ParsedScreenshot(screen, days, regions)
}

/** De to tallkolonnene i en liste, gitt ved midten av etikettene (medianen over kortene). */
private class Columns(private val firstX: Int, private val secondX: Int) {
    private fun isFirst(x: Int) = abs(x - firstX) <= abs(x - secondX)
    fun first(values: List<Pair<Int, Int>>): Int? = values.firstOrNull { isFirst(it.first) }?.second
    fun second(values: List<Pair<Int, Int>>): Int? = values.lastOrNull { !isFirst(it.first) }?.second

    companion object {
        fun of(lines: List<OcrLine>, first: Regex, second: Regex): Columns? {
            fun column(label: Regex) = lines.filter { label.matches(it.text.trim().lowercase()) }
                .map { it.centerX }.sorted().let { it.getOrNull(it.size / 2) }
            return Columns(column(first) ?: return null, column(second) ?: return null)
        }
    }
}

/**
 * Leser et skjermbilde med [read] (utsnitt - null er hele bildet - og forstørrelse gir
 * linjer i bildets egne koordinater), og prøver igjen der tall mangler: først hele bildet
 * i dobbel størrelse, så bare tallene for hver dag som fortsatt mangler noe, kraftig
 * forstørret. Første lesing vinner alltid; nye forsøk fyller bare hull.
 *
 * Et bilde uten overskrift der dagene bare har ett tall hver, kan være stresslisten, men
 * også f.eks. hvilepuls. Da leses det som stress og merkes [ParsedScreenshot.isGuess].
 */
fun readGarminScreenshot(
    today: LocalDate = LocalDate.now(),
    read: (region: Region?, scale: Int) -> List<OcrLine>
): ParsedScreenshot {
    val firstLines = read(null, 1)
    var result = parseGarminScreenshot(firstLines, today)
    if (result.screen == null) {
        val guess = parseGarminScreenshot(firstLines, today, assumed = GarminScreen.STRESS)
        if (guess.days.none { it.stress != null }) return result
        result = guess.copy(isGuess = true)
    }
    val screen = result.screen ?: return result
    fun incomplete() = result.days.filter { it.isIncomplete(screen) }

    if (result.days.isEmpty() || incomplete().isNotEmpty()) {
        val second = parseGarminScreenshot(read(null, 2), today, assumed = screen)
        if (second.screen == screen) result = fillHoles(result, second)
    }
    for (day in incomplete()) {
        val region = result.valueRegions[day.date] ?: continue
        val more = parseGarminScreenshot(firstLines + read(region, 4), today, assumed = screen)
        result = fillHoles(result, more.copy(days = more.days.filter { it.date == day.date }))
    }
    return result
}

private fun fillHoles(first: ParsedScreenshot, second: ParsedScreenshot): ParsedScreenshot {
    val extra = second.days.associateBy { it.date }
    val known = first.days.map { it.date }.toSet()
    return first.copy(
        days = first.days.map { day -> extra[day.date]?.merge(day) ?: day } + second.days.filter { it.date !in known },
        valueRegions = second.valueRegions + first.valueRegions
    )
}

/**
 * Deler et høyt bilde i overlappende striper (topp til bunn) på høyst [maxHeight]. Et
 * rullebilde med en måned kan være 5000 piksler høyt, og blir for tungt å forstørre i ett.
 * [overlap] må være høyere enn en tekstlinje, så hver linje er hel i minst én stripe.
 */
internal fun strips(height: Int, maxHeight: Int, overlap: Int): List<IntRange> {
    require(overlap in 0 until maxHeight)
    if (height <= maxHeight) return listOf(0..height)
    val starts = generateSequence(0) { it + maxHeight - overlap }.takeWhile { it + overlap < height }
    return starts.map { it..minOf(it + maxHeight, height) }.toList()
}

/**
 * Fjerner linjer som er lest to ganger der stripene overlapper: samme tekst på samme sted.
 * Et tall som sto dobbelt kunne ellers sett ut som to tall i samme kort.
 */
internal fun withoutDuplicates(lines: List<OcrLine>): List<OcrLine> {
    val kept = mutableListOf<OcrLine>()
    for (line in lines) {
        val seen = kept.any {
            it.text == line.text && abs(it.centerX - line.centerX) <= 8 && abs(it.centerY - line.centerY) <= 8
        }
        if (!seen) kept += line
    }
    return kept
}

/** Slår sammen dagene fra flere skjermbilder, én rad per dato, nyeste dato først. */
fun mergeScreenshotDays(parsed: List<ParsedScreenshot>): List<ScreenshotDay> =
    parsed.flatMap { it.days }
        .groupBy { it.date }
        .map { (_, sameDate) -> sameDate.reduce { acc, d -> acc.merge(d) } }
        .sortedByDescending { it.date }

// Et ensifret tall som står helt alene leses noen ganger som en bokstav som ligner
// ("9" -> "g"). Bare for Body Battery: på stresslisten er en ensom "O" ringen, ikke 0.
private val LOOKALIKE_DIGITS = mapOf(
    "g" to 9, "q" to 9, "o" to 0, "O" to 0, "l" to 1, "I" to 1, "|" to 1, "S" to 5, "s" to 5, "B" to 8, "Z" to 2
)

private fun lookalikeDigit(text: String): Int? = LOOKALIKE_DIGITS[text.trim()]

private fun plainNumber(text: String): Int? = PLAIN_NUMBER.find(text.trim())?.groupValues?.get(1)?.toInt()

private fun duration(text: String): Int? {
    val m = DURATION.find(text.trim().lowercase()) ?: return null
    return m.groupValues[1].toInt() * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
}

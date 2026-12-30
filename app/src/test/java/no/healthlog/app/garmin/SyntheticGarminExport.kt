package no.healthlog.app.garmin

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * En OPPDIKTET Garmin Connect-eksport for én dag, bygget opp som en ekte: én zip med flere
 * .fit-filer, der måledataene er fordelt på flere "wellness"-filer som overlapper litt.
 * Ingen tall her kommer fra en ekte person eller klokke.
 *
 * Fella-tilfellene fra ekte eksporter er med: ett minutt fra kvelden før, ett minutt og en
 * hvilepuls fra midnatt dagen etter, negative stressverdier under aktivitet, ugyldige
 * verdier, ukjente meldinger, lister og tekst, og filer med omvendt byterekkefølge.
 */
object SyntheticGarminExport {

    val date: LocalDate = LocalDate.of(2026, 6, 16)
    val zone: ZoneId = ZoneId.of("Europe/Oslo")
    const val FIT_FILE_COUNT = 6

    /** Søvnfasene i rekkefølge: fase (1 våken, 2 lett, 3 dyp, 4 REM) til minutter. */
    private val sleepLevels = listOf(
        2 to 41, 3 to 38, 2 to 60, 4 to 22, 1 to 9, 2 to 55, 3 to 24, 2 to 35, 4 to 62, 1 to 14, 2 to 40
    )

    private const val UINT8 = 0x02
    private const val ENUM = 0x00
    private const val SINT8 = 0x01
    private const val SINT16 = 0x83
    private const val UINT16 = 0x84
    private const val UINT32 = 0x86
    private const val UINT32Z = 0x8C
    private const val STRING = 0x07

    private const val INVALID_UINT8 = 0xFFL
    private const val INVALID_SINT8 = 0x7FL

    fun zip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
            entry("1001_WELLNESS.fit", wellness(minutes = -1..480, restingHr = listOf(480 to (60L to INVALID_UINT8))))
            // Overlapper den forrige med en time.
            entry("1002_WELLNESS.fit", wellness(minutes = 420..1000, restingHr = listOf(900 to (59L to 63L))))
            entry("1003_WELLNESS.fit", wellness(minutes = 1001..1440, restingHr = listOf(1320 to (58L to 61L), 1440 to (58L to 70L))))
            entry("1004_METRICS.fit", fitFile(bigEndian = true) { unknownMessage() })
            entry("1005_SLEEP_DATA.fit", sleep())
            entry("1006_HRV_STATUS.fit", hrv())
            entry("lesmeg.txt", "ikke en FIT-fil".toByteArray())
        }
        return out.toByteArray()
    }

    /** Stress og Body Battery hvert minutt; [minutes] er minutter etter midnatt på [date]. */
    private fun wellness(minutes: IntRange, restingHr: List<Pair<Int, Pair<Long, Long>>>) = fitFile {
        unknownMessage()
        restingHr.forEach { (minute, values) ->
            message(211, Triple(253, UINT32, at(minute)), Triple(0, UINT8, values.first), Triple(1, UINT8, values.second))
        }
        // En hendelse som ikke er søvn.
        message(21, Triple(253, UINT32, at(minutes.first)), Triple(2, UINT16, 5L), Triple(0, ENUM, 54L), Triple(1, ENUM, 3L))
        minutes.forEach { m ->
            message(
                227,
                Triple(1, UINT32, at(m)), Triple(0, SINT16, stressAt(m)), Triple(2, SINT8, 0L),
                Triple(3, SINT8, bodyBatteryAt(m)), Triple(4, SINT8, 0L)
            )
        }
    }

    /** Natt 18, dag 40, og hvert femte minutt på dagen er "aktivitet" (negativt). */
    private fun stressAt(minute: Int): Long = when {
        minute < 0 || minute >= 1440 -> 99
        minute < 420 -> 18
        minute % 5 == 0 -> -2
        else -> 40
    }

    /** Lader fra 40 til 88 om natten og tappes til 19 ved midnatt. Noen minutter mangler. */
    private fun bodyBatteryAt(minute: Int): Long = when {
        minute < 0 || minute >= 1440 -> 5
        minute % 97 == 0 -> INVALID_SINT8
        minute < 420 -> 40L + minute * 48 / 420
        else -> 88L - (minute - 420) * 69 / 1019
    }

    private fun sleep() = fitFile {
        var minute = -30 // 23:30 kvelden før
        message(21, Triple(253, UINT32, at(minute)), Triple(2, UINT16, 0L), Triple(0, ENUM, 74L), Triple(1, ENUM, 0L))
        sleepLevels.forEach { (level, length) ->
            message(275, Triple(253, UINT32, at(minute)), Triple(0, ENUM, level.toLong()))
            minute += length
        }
        message(21, Triple(253, UINT32, at(minute)), Triple(2, UINT16, 0L), Triple(0, ENUM, 74L), Triple(1, ENUM, 1L))
        // Delscorer og totalen (felt 6).
        message(346, *(0..11).map { Triple(it, UINT8, if (it == 6) 76L else 50L + it) }.toTypedArray())
    }

    private fun hrv() = fitFile {
        message(
            370,
            Triple(253, UINT32, at(370)),
            Triple(0, UINT16, 49L * 128), // ukesnitt - skal ikke brukes
            Triple(1, UINT16, 6720L), // siste natt: 52,5 ms
            Triple(2, UINT16, 81L * 128)
        )
    }

    private fun at(minute: Int): Long {
        val local: LocalDateTime = date.atStartOfDay().plusMinutes(minute.toLong())
        return local.atZone(zone).toEpochSecond() - FIT_EPOCH_OFFSET_SECONDS
    }

    private fun fitFile(bigEndian: Boolean = false, content: FitWriter.() -> Unit): ByteArray =
        FitWriter(bigEndian).apply {
            // Produsent 255 = "development", så filen ikke gir seg ut for å være fra en klokke.
            message(
                0,
                Triple(3, UINT32Z, 12345L), Triple(4, UINT32, at(0)), Triple(1, UINT16, 255L),
                Triple(2, UINT16, 1L), Triple(0, ENUM, 32L)
            )
            content()
        }.toByteArray()

    /** Melding og felter appen ikke kjenner: en liste og en tekst som skal hoppes over. */
    private fun FitWriter.unknownMessage() {
        raw(0xFF00, listOf(Triple(0, UINT8, byteArrayOf(1, 2, 3)), Triple(1, STRING, "test\u0000".toByteArray())))
    }

    /** Skriver FIT-poster med én lokal meldingstype som omdefineres når formatet skifter. */
    private class FitWriter(private val bigEndian: Boolean) {
        private val data = ByteArrayOutputStream()
        private var current: Any? = null

        fun message(global: Int, vararg fields: Triple<Int, Int, Long>) =
            raw(global, fields.map { (number, type, value) -> Triple(number, type, number(value, sizeOf(type))) })

        fun raw(global: Int, fields: List<Triple<Int, Int, ByteArray>>) {
            val layout = global to fields.map { (number, type, bytes) -> Triple(number, type, bytes.size) }
            if (layout != current) {
                data.write(byteArrayOf(0x40, 0, if (bigEndian) 1 else 0))
                data.write(number(global.toLong(), 2))
                data.write(fields.size)
                fields.forEach { (number, type, bytes) ->
                    data.write(number)
                    data.write(bytes.size)
                    data.write(type)
                }
                current = layout
            }
            data.write(0)
            fields.forEach { data.write(it.third) }
        }

        fun toByteArray(): ByteArray {
            val body = data.toByteArray()
            val header = byteArrayOf(14, 0x20) + littleEndian(2100, 2) + littleEndian(body.size.toLong(), 4) + ".FIT".toByteArray()
            val file = header + littleEndian(crc(header), 2) + body
            return file + littleEndian(crc(file), 2)
        }

        private fun number(value: Long, size: Int): ByteArray =
            littleEndian(value, size).let { if (bigEndian) it.reversedArray() else it }

        private fun littleEndian(value: Long, size: Int) = ByteArray(size) { (value shr (8 * it)).toByte() }

        private fun sizeOf(type: Int) = when (type) {
            UINT16, SINT16 -> 2
            UINT32, UINT32Z -> 4
            else -> 1
        }

        /** CRC-16 (polynom 0xA001), som FIT-formatet krever. */
        private fun crc(bytes: ByteArray): Long {
            var crc = 0
            for (b in bytes) {
                crc = crc xor (b.toInt() and 0xFF)
                repeat(8) { crc = if (crc and 1 != 0) (crc shr 1) xor 0xA001 else crc shr 1 }
            }
            return crc.toLong()
        }
    }
}

package fi.dmfixer.core

import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ecc200Test {
    private val realText = "PCBA;200043-C;DAR;2635;0001"

    @Test
    fun symbolTableIsConsistentWithPlacement() {
        for (s in Symbols.all) {
            val pm = Placement.get(s.coreRows, s.coreCols)
            assertEquals(s.dataCw + s.eccCw, pm.codewordCount, "koko ${s.name}")
            assertEquals(0, s.eccCw % s.blocks, "lohkot ${s.name}")
        }
    }

    @Test
    fun decodesRealPhotographedCode() {
        val r = Ecc200Decoder.decode(evidence(TestVectors.REAL_20), 20, 20)
        assertNotNull(r)
        assertEquals(realText, r.text)
        assertEquals(0, r.errors)
        assertEquals(0, r.erasures)
        assertTrue("PAD" in r.modes)
    }

    @Test
    fun encoderReproducesRealCodeExactly() {
        val m = Ecc200Encoder.encode(realText, 20, 20)
        assertNotNull(m)
        assertEquals(TestVectors.REAL_20, rowsOf(m))
    }

    @Test
    fun encoderMatchesPythonReferenceForAllVectors() {
        for (v in TestVectors.ENCODED) {
            val m = Ecc200Encoder.encode(v.text, v.rows, v.cols)
            assertNotNull(m, "${v.rows}x${v.cols}")
            assertEquals(v.matrix, rowsOf(m), "${v.rows}x${v.cols} ${v.text}")
        }
    }

    @Test
    fun roundTripsAllVectorSizes() {
        for (v in TestVectors.ENCODED) {
            val r = Ecc200Decoder.decode(evidence(v.matrix), v.rows, v.cols)
            assertNotNull(r, "${v.rows}x${v.cols}")
            assertEquals(v.text, r.text, "${v.rows}x${v.cols}")
        }
    }

    @Test
    fun encoderRoundTripsEverySymbolSize() {
        for (s in Symbols.all) {
            val text = "AB12".repeat(minOf(s.dataCw / 4, 6)).ifEmpty { "A" }
            val m = Ecc200Encoder.encode(text, s.rows, s.cols)
            assertNotNull(m, s.name)
            val r = Ecc200Decoder.decode(evidence(m), s.rows, s.cols)
            assertNotNull(r, s.name)
            assertEquals(text, r.text, s.name)
        }
    }

    @Test
    fun correctsRandomHardModuleErrors() {
        val rnd = Random(11)
        val cells = interiorCells(20, 20)
        for (nflip in listOf(3, 5)) {
            repeat(30) {
                val e = evidence(TestVectors.REAL_20)
                for ((r, c) in cells.shuffled(rnd).take(nflip)) e[r][c] = -e[r][c]
                val d = Ecc200Decoder.decode(e, 20, 20)
                assertNotNull(d, "nflip=$nflip")
                assertEquals(realText, d.text)
            }
        }
    }

    @Test
    fun correctsUncertainModulesAsErasures() {
        val rnd = Random(12)
        val cells = interiorCells(20, 20)
        repeat(30) {
            val e = evidence(TestVectors.REAL_20)
            for ((r, c) in cells.shuffled(rnd).take(12)) e[r][c] = -0.3f * e[r][c]   // väärä merkki, matala luottamus
            val d = Ecc200Decoder.decode(e, 20, 20)
            assertNotNull(d)
            assertEquals(realText, d.text)
            assertTrue(d.erasures > 0)
        }
    }

    @Test
    fun recoversFromBlankedBlock() {
        val e = evidence(TestVectors.REAL_20)
        for (r in 4 until 10) for (c in 6 until 12) e[r][c] = 0f
        val d = Ecc200Decoder.decode(e, 20, 20)
        assertNotNull(d)
        assertEquals(realText, d.text)
    }

    @Test
    fun noiseNeverDecodes() {
        val rnd = Random(13)
        var falsePositives = 0
        for (s in Symbols.all) repeat(15) {
            val e = Array(s.rows) { FloatArray(s.cols) { rnd.nextFloat() * 2f - 1f } }
            if (Ecc200Decoder.decode(e, s.rows, s.cols) != null) falsePositives++
        }
        assertEquals(0, falsePositives)
    }

    @Test
    fun wrongSizeIsRejected() {
        assertNull(Ecc200Decoder.decode(evidence(TestVectors.REAL_20), 18, 18))
        assertNull(Ecc200Decoder.decode(evidence(TestVectors.REAL_20), 19, 19))
    }

    @Test
    fun asciiCodewordsPairDigits() {
        assertContentEquals(intArrayOf(131, 134), Ecc200Encoder.asciiCodewords("0104"))
        assertContentEquals(intArrayOf('A'.code + 1, 130 + 12, 'B'.code + 1), Ecc200Encoder.asciiCodewords("A12B"))
        assertContentEquals(intArrayOf('1'.code + 1, 'A'.code + 1, '2'.code + 1), Ecc200Encoder.asciiCodewords("1A2"))
    }

    @Test
    fun symbolParsing() {
        assertEquals(20, Symbols.parse("20")!!.rows)
        assertEquals(18, Symbols.parse("8x18")!!.cols)
        assertNull(Symbols.parse("19"))
    }
}

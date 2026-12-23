package fi.dmfixer.vision

import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.Symbols
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class EvidenceAccumulatorTest {

    private val info = Symbols.find(20, 20)!!

    @Test
    fun noisyFramesConverge() {
        val text = "HELLO;123456"
        val m = assertNotNull(Ecc200Encoder.encode(text, 20, 20))
        val acc = EvidenceAccumulator(info)
        val rnd = Random(42)
        // 15 % moduuleista kääntyy satunnaisesti per ruutu; keskiarvo + RS palauttaa datan.
        repeat(8) {
            val e = Array(20) { r ->
                FloatArray(20) { c ->
                    val sign = if (m[r][c]) 1f else -1f
                    val flipped = rnd.nextFloat() < 0.15f
                    (if (flipped) -sign else sign) * (0.5f + 0.4f * rnd.nextFloat())
                }
            }
            acc.add(3f, e)
        }
        assertEquals(8, acc.frames)
        val res = assertNotNull(acc.decode(), "kertyvä evidenssi ei dekoodautunut")
        assertEquals(text, res.text)
    }

    @Test
    fun singleCleanFrameDecodes() {
        val text = "ONE-FRAME"
        val m = assertNotNull(Ecc200Encoder.encode(text, 20, 20))
        val geo = SymbolGeometry.of(info)
        val a = assertNotNull(geo.analyze(listOf(Render.plain(m))))
        val acc = EvidenceAccumulator(info)
        acc.add(a.dp, a.evidence)
        assertEquals(text, assertNotNull(acc.decode()).text)
    }

    @Test
    fun resetClearsEverything() {
        val acc = EvidenceAccumulator(info)
        acc.add(3f, Array(20) { FloatArray(20) { 0.5f } })
        assertEquals(1, acc.frames)
        acc.reset()
        assertEquals(0, acc.frames)
        assertNull(acc.evidence())
        assertNull(acc.decode())
    }

    @Test
    fun nonPositiveDpIsIgnored() {
        val acc = EvidenceAccumulator(info)
        acc.add(0f, Array(20) { FloatArray(20) { 1f } })
        acc.add(-2f, Array(20) { FloatArray(20) { 1f } })
        assertEquals(0, acc.frames)
        assertNull(acc.evidence())
    }
}
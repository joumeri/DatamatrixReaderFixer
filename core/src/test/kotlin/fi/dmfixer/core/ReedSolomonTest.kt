package fi.dmfixer.core

import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ReedSolomonTest {
    private fun codeword(rnd: Random, nd: Int, nec: Int): IntArray {
        val data = IntArray(nd) { rnd.nextInt(256) }
        return data + ReedSolomon.encode(data, nec)
    }

    @Test
    fun cleanCodewordHasZeroSyndromes() {
        val cw = codeword(Random(1), 22, 18)
        assertEquals(true, ReedSolomon.syndromes(cw, 18).all { it == 0 })
        assertEquals(0, ReedSolomon.correct(cw, 18)!!.errors)
    }

    @Test
    fun correctsUnknownErrorsUpToHalfCapacity() {
        val rnd = Random(2)
        repeat(200) {
            val cw = codeword(rnd, 22, 18)
            val bad = cw.copyOf()
            val nerr = rnd.nextInt(1, 10)
            val pos = (0 until cw.size).shuffled(rnd).take(nerr)
            for (p in pos) bad[p] = bad[p] xor rnd.nextInt(1, 256)
            val r = ReedSolomon.correct(bad, 18)
            assertNotNull(r, "nerr=$nerr")
            assertContentEquals(cw, r.codeword)
            assertEquals(nerr, r.errors)
        }
    }

    @Test
    fun correctsErasuresUpToFullCapacity() {
        val rnd = Random(3)
        repeat(100) {
            val cw = codeword(rnd, 22, 18)
            val bad = cw.copyOf()
            val pos = (0 until cw.size).shuffled(rnd).take(rnd.nextInt(1, 19))
            for (p in pos) bad[p] = rnd.nextInt(256)
            val r = ReedSolomon.correct(bad, 18, pos)
            assertNotNull(r)
            assertContentEquals(cw, r.codeword)
        }
    }

    @Test
    fun correctsMixedErrorsAndErasures() {
        val rnd = Random(4)
        repeat(100) {
            val cw = codeword(rnd, 22, 18)
            val bad = cw.copyOf()
            val all = (0 until cw.size).shuffled(rnd)
            val era = all.take(6)
            val err = all.drop(6).take(5)           // 2*5 + 6 = 16 <= 18
            for (p in era) bad[p] = rnd.nextInt(256)
            for (p in err) bad[p] = bad[p] xor rnd.nextInt(1, 256)
            val r = ReedSolomon.correct(bad, 18, era)
            assertNotNull(r)
            assertContentEquals(cw, r.codeword)
        }
    }

    @Test
    fun failsBeyondCapacity() {
        val rnd = Random(5)
        var accepted = 0
        repeat(200) {
            val cw = codeword(rnd, 22, 18)
            val bad = cw.copyOf()
            for (p in (0 until cw.size).shuffled(rnd).take(14)) bad[p] = bad[p] xor rnd.nextInt(1, 256)
            val r = ReedSolomon.correct(bad, 18, spare = 4)
            if (r != null && !r.codeword.contentEquals(cw)) accepted++   // väärä korjaus
        }
        assertEquals(0, accepted, "väärä korjaus hyväksyttiin")
    }

    @Test
    fun spareRuleRejectsBorderlineDecode() {
        val rnd = Random(6)
        val cw = codeword(rnd, 22, 18)
        val bad = cw.copyOf()
        val pos = (0 until cw.size).shuffled(rnd).take(9)    // 2*9 = 18 = nec
        for (p in pos) bad[p] = bad[p] xor rnd.nextInt(1, 256)
        assertNull(ReedSolomon.correct(bad, 18, spare = 4))
    }

    @Test
    fun worksForMultiBlockSizes() {
        val rnd = Random(7)
        for ((nd, nec) in listOf(3 to 5, 5 to 7, 62 to 36, 156 to 62, 155 to 62)) {
            val cw = codeword(rnd, nd, nec)
            val bad = cw.copyOf()
            bad[0] = bad[0] xor 0x5A
            val r = ReedSolomon.correct(bad, nec)
            assertNotNull(r, "nd=$nd nec=$nec")
            assertContentEquals(cw, r.codeword)
        }
    }
}

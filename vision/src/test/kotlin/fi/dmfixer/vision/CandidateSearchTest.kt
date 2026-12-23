package fi.dmfixer.vision

import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.Symbols
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CandidateSearchTest {

    private val info = Symbols.find(20, 20)!!

    @Test
    fun generatesPrefixRange() {
        val cands = assertNotNull(
            CandidateSearch.generate("H4520", 8, CandidateSearch.charset(true, false, false, false))
        )
        assertEquals(1000, cands.size)
        assertEquals("H4520000", cands.first())
        assertEquals("H4520999", cands.last())
    }

    @Test
    fun generationEdgeCases() {
        // Ei vapaita positioita -> pelkkä etuliite.
        assertEquals(listOf("ABC"), CandidateSearch.generate("ABC", 3, "0123456789"))
        // Etuliite pidempi kuin pituus -> mahdoton.
        assertNull(CandidateSearch.generate("ABCD", 3, "0123456789"))
        // Tyhjä merkistö vapaille positioille -> mahdoton.
        assertNull(CandidateSearch.generate("A", 4, ""))
        // Räjähdys: 36^8 >> 10 000.
        assertNull(CandidateSearch.generate("", 8, CandidateSearch.charset(true, true, false, false)))
    }

    @Test
    fun trueCandidateRanksFirst() {
        val truth = "H4520042"
        val m = assertNotNull(Ecc200Encoder.encode(truth, 20, 20))
        val geo = SymbolGeometry.of(info)
        val a = assertNotNull(geo.analyze(listOf(Render.plain(m))))
        val cands = assertNotNull(CandidateSearch.generate("H4520", 8, "0123456789"))
        val ranked = CandidateSearch.rank(a.evidence, info, cands, top = 5)
        assertEquals(truth, ranked.first().text)
        assertTrue(ranked.first().similarity > 0.99f, "paras: ${ranked.first().similarity}")
        // Seuraavat ovat selvästi huonompia.
        assertTrue(ranked[1].similarity < ranked.first().similarity - 0.05f)
    }

    @Test
    fun streamingSearchFindsTruthWithProgress() {
        val truth = "H4520777"
        val m = assertNotNull(Ecc200Encoder.encode(truth, 20, 20))
        val geo = SymbolGeometry.of(info)
        val a = assertNotNull(geo.analyze(listOf(Render.plain(m))))
        var lastDone = 0L
        var lastTotal = 0L
        val ranked = CandidateSearch.rankStreaming(
            "H4520", 8, "0123456789", a.evidence, info,
            onProgress = { d, t -> lastDone = d; lastTotal = t },
        )
        assertEquals(truth, ranked.first().text)
        assertEquals(1000L, lastDone)
        assertEquals(1000L, lastTotal)
        // Miljoona vaihtoehtoa sallittu (10^6), yli ei.
        assertEquals(1_000_000L, CandidateSearch.count("AB", 8, "0123456789"))
        assertNull(CandidateSearch.count("A", 8, "0123456789"))
        // Keskeytys toimii.
        val cancelled = CandidateSearch.rankStreaming(
            "H4520", 8, "0123456789", a.evidence, info, isCancelled = { true },
        )
        assertTrue(cancelled.isEmpty())
    }

    @Test
    fun heavilyDamagedRealWorldCase() {
        // Käyttäjän tapaus: 22 merkkiä, etuliite 20 -> ehdokkaat eroavat VAIN yhdellä
        // koodisanalla (viimeinen numeropari). 40 % moduuleista epäluotettavia ja
        // satunnaisesti väärin — painottamaton keskiarvo hautautuu ~50 %:iin.
        val truth = "200045-C:ABC:2645:0001"
        val m = assertNotNull(Ecc200Encoder.encode(truth, 20, 20))
        val geo = SymbolGeometry.of(info)
        val a = assertNotNull(geo.analyze(listOf(Render.plain(m))))
        val rnd = kotlin.random.Random(11)
        for (r in 1 until 19) for (c in 1 until 19) {
            if (rnd.nextFloat() < 0.4f) {
                a.evidence[r][c] = (if (rnd.nextBoolean()) 1f else -1f) * 0.1f
            }
        }
        val cands = assertNotNull(
            CandidateSearch.generate("200045-C:ABC:2645:00", 22, "0123456789")
        )
        assertEquals(100, cands.size)
        val ranked = CandidateSearch.rank(a.evidence, info, cands, top = 5)
        assertEquals(truth, ranked.first().text, "paras: ${ranked.first().text} ${ranked.first().similarity}")
        assertTrue(ranked.first().similarity > ranked[1].similarity)
    }

    @Test
    fun damagedEvidenceStillFindsTruth() {
        val truth = "H4520077"
        val m = assertNotNull(Ecc200Encoder.encode(truth, 20, 20))
        val geo = SymbolGeometry.of(info)
        val a = assertNotNull(geo.analyze(listOf(Render.plain(m))))
        // Vaurioita evidenssiä: 20 satunnaista moduulia menettää luottamuksen (0).
        val rnd = kotlin.random.Random(7)
        repeat(20) {
            val r = rnd.nextInt(1, 19)
            val c = rnd.nextInt(1, 19)
            a.evidence[r][c] = 0f
        }
        val cands = assertNotNull(CandidateSearch.generate("H4520", 8, "0123456789"))
        val ranked = CandidateSearch.rank(a.evidence, info, cands, top = 3)
        assertEquals(truth, ranked.first().text)
    }
}
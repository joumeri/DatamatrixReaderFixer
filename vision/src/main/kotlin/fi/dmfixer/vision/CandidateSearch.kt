package fi.dmfixer.vision

import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.SymbolInfo

/**
 * Ehdokashaku (Phase 4): käyttäjä antaa sisällön pituuden, merkistön ja tunnetut
 * alkumerkit; kaikki vaihtoehdot enkoodataan ja verrataan kertyneeseen evidenssiin.
 * Porttaus Python-viitteen Reader.rank-vertailusta: virhe = keskiarvo((1 - e*m)/2)
 * sisäalueella (ulkoreuna poistettu), samankaltaisuus = 1 - virhe. Puhdas Kotlin.
 */
object CandidateSearch {

    /** Yli tämän määrästä hakua ei tehdä (räjähdysvaara). */
    const val MAX_CANDIDATES = 1_000_000

    /** Erikoismerkit: tulostettava ASCII pl. numerot ja kirjaimet (sis. välilyönti). */
    const val SPECIAL = " !\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

    /**
     * Merkistö valinnoista. specialChars = käyttäjän valitsemat erikoismerkit
     * (suodatetaan tuettuihin, poistetaan duplikaatit).
     */
    fun charset(
        digits: Boolean,
        upper: Boolean,
        lower: Boolean,
        special: Boolean,
        specialChars: String = SPECIAL,
    ): String = buildString {
        if (digits) append("0123456789")
        if (upper) append("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        if (lower) append("abcdefghijklmnopqrstuvwxyz")
        if (special) append(specialChars.toList().distinct().filter { it in SPECIAL }.joinToString(""))
    }

    /**
     * Generoi kaikki prefix + vapaat positiot -yhdistelmät.
     * Palauttaa null jos parametrit ovat mahdottomat tai vaihtoehtoja yli MAX_CANDIDATES.
     */
    fun generate(prefix: String, length: Int, charset: String): List<String>? {
        val free = length - prefix.length
        if (free < 0) return null
        if (free == 0) return listOf(prefix)
        if (charset.isEmpty()) return null
        var count = 1L
        repeat(free) {
            count *= charset.length
            if (count > MAX_CANDIDATES) return null
        }
        val out = ArrayList<String>(count.toInt())
        val idx = IntArray(free)
        val buf = CharArray(free)
        while (true) {
            for (i in 0 until free) buf[i] = charset[idx[i]]
            out.add(prefix + String(buf))
            var p = free - 1
            while (p >= 0) {
                idx[p]++
                if (idx[p] < charset.length) break
                idx[p] = 0
                p--
            }
            if (p < 0) break
        }
        return out
    }

    class Match(val text: String, /** 0..1; 1 = täysin sama. */ val similarity: Float)

    /**
     * Vertaa ehdokkaat evidenssiin ja palauttaa parhaat.
     *
     * Luottamuspainotettu korrelaatio: jokainen sisäalueen moduuli painaa
     * luottamuksellaan |e|. Vaurioituneet (epävarmat) moduulit eivät siis vedä
     * prosenttia kohti 50 %:tä vaan luotettavat moduulit ratkaisevat — ehdokkaat
     * kun eroavat toisistaan usein vain yhdellä koodisanalla (8 moduulia).
     * sim = (Σ e·m / Σ|e| + 1) / 2: 1 = täysi täsmäys, 0.5 = ei signaalia.
     */
    fun rank(
        evidence: Array<FloatArray>,
        info: SymbolInfo,
        candidates: List<String>,
        top: Int = 10,
    ): List<Match> {
        val rows = info.rows
        val cols = info.cols
        val e = FloatArray((rows - 2) * (cols - 2))
        var i = 0
        var wsum = 0.0
        for (r in 1 until rows - 1) for (c in 1 until cols - 1) {
            val v = evidence[r][c].coerceIn(-1f, 1f)
            e[i++] = v
            wsum += kotlin.math.abs(v)
        }
        if (wsum < 1e-6) return emptyList()
        val out = ArrayList<Match>()
        for (text in candidates) {
            val m = Ecc200Encoder.encode(text, rows, cols) ?: continue  // ei mahdu symboliin
            var score = 0.0
            var j = 0
            for (r in 1 until rows - 1) for (c in 1 until cols - 1) {
                val mv = if (m[r][c]) 1.0 else -1.0
                score += e[j++] * mv
            }
            out.add(Match(text, ((score / wsum + 1.0) / 2.0).toFloat()))
        }
        return out.sortedByDescending { it.similarity }.take(top)
    }

    /** Vaihtoehtojen määrä tai null jos mahdoton / yli MAX_CANDIDATES. */
    fun count(prefix: String, length: Int, charset: String): Long? {
        val free = length - prefix.length
        if (free < 0) return null
        if (free == 0) return 1
        if (charset.isEmpty()) return null
        var c = 1L
        repeat(free) {
            c *= charset.length
            if (c > MAX_CANDIDATES) return null
        }
        return c
    }

    /**
     * Virtaava haku: ehdokkaita ei materialisoida listaksi (1M merkkijonoa veisi
     * satoja megatavuja) vaan enkoodataan ja pisteytetään lennossa; parhaat pidetään
     * top-K -keossa. onProgress raportoi edistymisen, isCancelled keskeyttää.
     */
    fun rankStreaming(
        prefix: String,
        length: Int,
        charset: String,
        evidence: Array<FloatArray>,
        info: SymbolInfo,
        top: Int = 10,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): List<Match> {
        val total = count(prefix, length, charset) ?: return emptyList()
        val rows = info.rows
        val cols = info.cols
        val e = FloatArray((rows - 2) * (cols - 2))
        var i = 0
        var wsum = 0.0
        for (r in 1 until rows - 1) for (c in 1 until cols - 1) {
            val v = evidence[r][c].coerceIn(-1f, 1f)
            e[i++] = v
            wsum += kotlin.math.abs(v)
        }
        if (wsum < 1e-6) return emptyList()
        val heap = java.util.PriorityQueue(top + 1, compareBy<Match> { it.similarity })
        val free = length - prefix.length
        val idx = IntArray(free)
        val buf = CharArray(free)
        var done = 0L
        while (true) {
            if (isCancelled()) break
            for (k in 0 until free) buf[k] = charset[idx[k]]
            val text = if (free == 0) prefix else prefix + String(buf)
            val m = Ecc200Encoder.encode(text, rows, cols)
            if (m != null) {
                var score = 0.0
                var j = 0
                for (r in 1 until rows - 1) for (c in 1 until cols - 1) {
                    score += e[j++] * (if (m[r][c]) 1.0 else -1.0)
                }
                heap.offer(Match(text, ((score / wsum + 1.0) / 2.0).toFloat()))
                if (heap.size > top) heap.poll()
            }
            done++
            if (done % 5000 == 0L) onProgress(done, total)
            if (free == 0) break
            var p = free - 1
            while (p >= 0) {
                idx[p]++
                if (idx[p] < charset.length) break
                idx[p] = 0
                p--
            }
            if (p < 0) break
        }
        onProgress(done, total)
        return heap.sortedByDescending { it.similarity }
    }

    /** Evidenssin keskimääräinen luottamus sisäalueella (0..1) — laadun mittari UI:lle. */
    fun evidenceQuality(evidence: Array<FloatArray>, info: SymbolInfo): Float {
        var sum = 0.0
        var n = 0
        for (r in 1 until info.rows - 1) for (c in 1 until info.cols - 1) {
            sum += kotlin.math.abs(evidence[r][c].coerceIn(-1f, 1f))
            n++
        }
        return if (n == 0) 0f else (sum / n).toFloat()
    }
}
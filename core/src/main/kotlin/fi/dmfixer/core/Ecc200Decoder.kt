package fi.dmfixer.core

/** Dekoodauksen tulos. */
class DecodeResult(
    val text: String,
    val modes: List<String>,
    /** RS:n korjaamat tuntemattomat virheet + poistot yhteensä. */
    val errors: Int,
    /** Poistoina käsiteltyjen (epäluotettavien) koodisanojen määrä. */
    val erasures: Int,
    val data: IntArray,
    val symbol: SymbolInfo,
)

/**
 * ECC 200 -dekooderi moduulievidenssistä.
 * Evidenssi: rows x cols, arvo > 0 = tumma moduuli, < 0 = vaalea; itseisarvo (0..1) = luottamus.
 * Matriisi on kanonisessa asennossa: yhtenäinen L vasemmalla ja alhaalla.
 */
object Ecc200Decoder {

    /** Datamoduulit (ilman reunakuvioita) yhdeksi matriisiksi (monialuesymboleille). */
    fun dataRegion(e: Array<FloatArray>, s: SymbolInfo): Array<FloatArray> {
        val rh = s.regionDataRows
        val rw = s.regionDataCols
        val out = Array(s.vRegions * rh) { FloatArray(s.hRegions * rw) }
        for (i in 0 until s.vRegions) for (j in 0 until s.hRegions)
            for (r in 0 until rh) for (c in 0 until rw)
                out[i * rh + r][j * rw + c] = e[i * (rh + 2) + 1 + r][j * (rw + 2) + 1 + c]
        return out
    }

    class Codewords(val values: IntArray, val confidence: FloatArray)

    fun codewords(e: Array<FloatArray>, s: SymbolInfo): Codewords {
        val core = dataRegion(e, s)
        val pm = Placement.get(s.coreRows, s.coreCols)
        val values = IntArray(pm.codewordCount)
        val conf = FloatArray(pm.codewordCount)
        for (cw in 1..pm.codewordCount) {
            var v = 0
            var m = 9f
            for (b in 1..8) {
                val x = core[pm.row(cw, b)][pm.col(cw, b)]
                v = (v shl 1) or (if (x > 0f) 1 else 0)
                m = minOf(m, kotlin.math.abs(x))
            }
            values[cw - 1] = v
            conf[cw - 1] = m
        }
        return Codewords(values, conf)
    }

    class RsOutcome(val data: IntArray, val errors: Int, val erasures: Int)

    /** Lohkot: kunkin lohkon koodisanojen indeksit (data + ecc, lomitettu). */
    private fun blockIndices(s: SymbolInfo): List<IntArray> {
        val nb = s.blocks
        return (0 until nb).map { b ->
            val di = (b until s.dataCw step nb).toList()
            val ei = (s.dataCw + b until s.dataCw + s.eccCw step nb).toList()
            (di + ei).toIntArray()
        }
    }

    /**
     * Reed–Solomon koko symbolille. Epäluotettavimpia koodisanoja kokeillaan poistoina
     * kasvavassa määrässä, kunnes korjaus onnistuu (varakapasiteetti-suojan kanssa).
     */
    fun correct(cws: IntArray, conf: FloatArray, s: SymbolInfo, maxEraseFrac: Double = 0.75): RsOutcome? {
        if (cws.size != s.dataCw + s.eccCw) return null
        val nec = s.eccPerBlock
        val blocks = blockIndices(s)
        val order = cws.indices.sortedBy { conf[it] }
        val maxEr = (nec * maxEraseFrac).toInt()
        val tried = HashSet<List<Int>>()
        val ks = intArrayOf(0, 1, 2, 3, 4, 6, 8, 10, 12, 16, 20, 24, 32, 40, 60, 90, 130, 200, 400)
        for (k in ks) {
            val low = order.take(k).filter { conf[it] < 0.9f }
            val key = low.sorted()
            if (!tried.add(key)) continue
            val lowSet = low.toHashSet()
            val out = cws.copyOf()
            var totalErr = 0
            var ok = true
            for (idx in blocks) {
                val blk = IntArray(idx.size) { cws[idx[it]] }
                var er = idx.indices.filter { idx[it] in lowSet }
                if (er.size > maxEr) er = er.sortedBy { conf[idx[it]] }.take(maxEr)
                val r = ReedSolomon.correct(blk, nec, er, spare = minOf(4, nec / 3))
                if (r == null) {
                    ok = false
                    break
                }
                totalErr += r.errors
                for (j in idx.indices) out[idx[j]] = r.codeword[j]
            }
            if (ok) return RsOutcome(out.copyOf(s.dataCw), totalErr, low.size)
        }
        return null
    }

    private fun plausible(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.none { it.code < 32 && it !in "\r\n\t\u001d\u001e\u0004" }
    }

    fun decode(e: Array<FloatArray>, rows: Int, cols: Int): DecodeResult? {
        val s = Symbols.find(rows, cols) ?: return null
        if (e.size != rows || e.any { it.size != cols }) return null
        val cw = codewords(e, s)
        val r = correct(cw.values, cw.confidence, s) ?: return null
        val dec = try {
            DataDecoder.decode(r.data)
        } catch (ex: RuntimeException) {
            return null
        }
        if (!plausible(dec.text)) return null
        return DecodeResult(dec.text, dec.modes, r.errors, r.erasures, r.data, s)
    }
}

package fi.dmfixer.vision

import fi.dmfixer.core.SymbolInfo
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Symbolin geometria + reunakuvion malli ja moduulinäytteistys.
 * Porttaus Python-viitteen Geometry-luokasta (tools/datamatrixFixer_reference.py).
 *
 * Puhdas Kotlin (ei OpenCV-riippuvuutta): syötteenä perspektiivikorjattu ja tasattu
 * harmaakuva FloatArrayna (0..255, koko W*H), jonka OpenCV-puoli tuottaa.
 *
 * Kanoninen asento: yhtenäinen L vasemmalla ja alhaalla, kellokuvio ylhäällä ja oikealla.
 */
class SymbolGeometry(val info: SymbolInfo) {

    val rows = info.rows
    val cols = info.cols
    val width = cols * K
    val height = rows * K
    val aspect = max(rows, cols).toFloat() / kotlin.math.min(rows, cols)

    /** Karkea sopivuus (auto-koon valintaan); -9 jos haku ei tuota mitään. */
    fun quickScore(blurs: List<FloatArray>): Float =
        search(blurs, OFFS_COARSE, SCALES_COARSE)?.dp ?: -9f

    class Analysis(val dp: Float, val evidence: Array<FloatArray>)

    /**
     * Täysi haku: siirtymä, mittakaava, rotaatio ja inversio. Palauttaa evidenssin
     * kanonisessa asennossa (+ = tumma, itseisarvo 0..1 = luottamus) tai null.
     */
    fun analyze(blurs: List<FloatArray>): Analysis? {
        val fit = search(blurs, OFFS, SCALES) ?: return null
        if (fit.lightMean - fit.darkMean < 1e-3f) return null
        return Analysis(fit.dp, evidence(blurs[fit.blurIndex], fit))
    }

    class Fit(
        val dp: Float,
        val blurIndex: Int,
        val ox: Float, val oy: Float,
        val sx: Float, val sy: Float,
        val rot: Int,
        val inverted: Boolean,
        val darkMean: Float, val lightMean: Float,
    )

    // Reunakuvion modulit kanonisessa asennossa (vain ulkoreuna, kuten Pythonissa).
    private val finderR: IntArray
    private val finderC: IntArray
    private val finderDark: BooleanArray
    private val darkCount: Int
    private val lightCount: Int

    // Sallitut rotaatiot: neliö 0..3, suorakulmio 0 ja 2 (90° kääntö vaihtaisi mitat).
    private val rotations = if (info.isSquare) intArrayOf(0, 1, 2, 3) else intArrayOf(0, 2)

    // Per rotaatio: reunamodulin lähdekoordinaatit ennen kiertoa.
    private val srcR: Array<IntArray>
    private val srcC: Array<IntArray>

    init {
        val dark = BooleanArray(rows * cols)
        val light = BooleanArray(rows * cols)
        for (r in 0 until rows) dark[r * cols] = true                       // vasen L
        for (c in 0 until cols) dark[(rows - 1) * cols + c] = true          // ala-L
        for (c in 1 until cols) (if (c % 2 == 0) dark else light)[c] = true // yläkello
        for (r in 0 until rows - 1) {                                       // oikea kello
            (if ((rows - 1 - r) % 2 == 0) dark else light)[r * cols + cols - 1] = true
        }
        val rs = ArrayList<Int>()
        val cs = ArrayList<Int>()
        val ds = ArrayList<Boolean>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c
            if (dark[i] || light[i]) {
                rs.add(r); cs.add(c); ds.add(dark[i])
            }
        }
        finderR = rs.toIntArray()
        finderC = cs.toIntArray()
        finderDark = ds.toBooleanArray()
        darkCount = finderDark.count { it }
        lightCount = finderDark.size - darkCount
        srcR = Array(rotations.size) { ri ->
            IntArray(finderR.size) { t -> srcRow(finderR[t], finderC[t], rotations[ri]) }
        }
        srcC = Array(rotations.size) { ri ->
            IntArray(finderR.size) { t -> srcCol(finderR[t], finderC[t], rotations[ri]) }
        }
    }

    /** np.rot90(v, k): kanonisen (i, j) lähde ennen kiertoa. k = 1, 3 vain neliöille. */
    private fun srcRow(i: Int, j: Int, k: Int): Int = when (k) {
        0 -> i
        1 -> j
        2 -> rows - 1 - i
        else -> rows - 1 - j
    }

    private fun srcCol(i: Int, j: Int, k: Int): Int = when (k) {
        0 -> j
        1 -> cols - 1 - i
        2 -> cols - 1 - j
        else -> i
    }

    /** Näytteistyskoordinaatit (Python Geometry.sample), pyöristys + rajaus. */
    private fun sampleCoords(n: Int, total: Int, scale: Float, off: Float): IntArray =
        IntArray(n) { i ->
            val x = total / 2.0 + ((i + 0.5) - n / 2.0) * K * scale + off * K
            Math.rint(x).toInt().coerceIn(0, total - 1)
        }

    /**
     * Hakee parhaan sovituksen reunakuvion d'-kontrastilla. Inversiota ei tarvitse
     * käydä läpi erikseen: arvoille 255-v pätee dp' = -dp ja keskiarvot peilautuvat.
     */
    fun search(blurs: List<FloatArray>, offs: FloatArray, scales: FloatArray): Fit? {
        var best: Fit? = null
        val n = finderR.size
        for ((bi, blur) in blurs.withIndex()) {
            for (ox in offs) for (oy in offs) for (sx in scales) for (sy in scales) {
                val xi = sampleCoords(cols, width, sx, ox)
                val yi = sampleCoords(rows, height, sy, oy)
                for (ri in rotations.indices) {
                    val sr = srcR[ri]
                    val sc = srcC[ri]
                    var sd = 0.0; var sd2 = 0.0; var sl = 0.0; var sl2 = 0.0
                    for (t in 0 until n) {
                        val v = blur[yi[sr[t]] * width + xi[sc[t]]].toDouble()
                        if (finderDark[t]) { sd += v; sd2 += v * v } else { sl += v; sl2 += v * v }
                    }
                    val dm = sd / darkCount
                    val lm = sl / lightCount
                    val dstd = sqrt(max(0.0, sd2 / darkCount - dm * dm))
                    val lstd = sqrt(max(0.0, sl2 / lightCount - lm * lm))
                    val dp = ((lm - dm) / (dstd + lstd + 1e-6)).toFloat()
                    val b = best
                    if (b == null || dp > b.dp) {
                        best = Fit(dp, bi, ox, oy, sx, sy, rotations[ri], false, dm.toFloat(), lm.toFloat())
                    }
                    if (-dp > best.dp) {
                        best = Fit(-dp, bi, ox, oy, sx, sy, rotations[ri], true,
                            (255.0 - dm).toFloat(), (255.0 - lm).toFloat())
                    }
                }
            }
        }
        return best
    }

    /** Koko moduulimatriisin evidenssi parhaalla sovituksella (Python analyze). */
    fun evidence(blur: FloatArray, fit: Fit): Array<FloatArray> {
        val xi = sampleCoords(cols, width, fit.sx, fit.ox)
        val yi = sampleCoords(rows, height, fit.sy, fit.oy)
        val thr = (fit.darkMean + fit.lightMean) / 2f
        val half = (fit.lightMean - fit.darkMean) / 2f
        return Array(rows) { i ->
            FloatArray(cols) { j ->
                val r = srcRow(i, j, fit.rot)
                val c = srcCol(i, j, fit.rot)
                var v = blur[yi[r] * width + xi[c]]
                if (fit.inverted) v = 255f - v
                ((thr - v) / half).coerceIn(-1f, 1f)
            }
        }
    }

    companion object {
        /** Pikseliä per moduuli perspektiivikorjatussa kuvassa. */
        const val K = 16
        val OFFS = floatArrayOf(-0.5f, -0.25f, 0f, 0.25f, 0.5f)
        val OFFS_COARSE = floatArrayOf(-0.3f, 0f, 0.3f)
        val SCALES = floatArrayOf(0.95f, 1.0f, 1.05f)
        val SCALES_COARSE = floatArrayOf(1.0f)

        private val cache = HashMap<Pair<Int, Int>, SymbolGeometry>()

        /** Jaettu instanssi per symbolikoko (maskit ja koordinaatit lasketaan kerran). */
        fun of(info: SymbolInfo): SymbolGeometry =
            cache.getOrPut(info.rows to info.cols) { SymbolGeometry(info) }
    }
}
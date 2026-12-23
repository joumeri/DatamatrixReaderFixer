package fi.dmfixer.vision

import android.os.SystemClock
import android.util.Log
import fi.dmfixer.core.DecodeResult
import fi.dmfixer.core.SymbolInfo
import fi.dmfixer.core.Symbols
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Korjausputki: harmaakuva -> nelikulmiot -> koon valinta / lukitus -> näytteistys
 * -> kertyvä evidenssi -> RS-dekoodaus (core). Python-viitteen auto_geometries +
 * Reader/Pool -logiikan porttaus. Ei säiettä tai kameraa — testattavissa kuvilla.
 */
class RepairPipeline {

    class Status(
        val sizeName: String?,
        val dp: Float,
        val frames: Int,
        /** Käsiteltyjen ruutujen määrä — näyttää että putki on elossa vaikka koodia ei löytyisi. */
        val processedFrames: Int = 0,
    )

    class RepairResult(val decode: DecodeResult, val frames: Int)

    private val accumulators = HashMap<String, EvidenceAccumulator>()
    private var locked: SymbolInfo? = null
    private var lostFrames = 0
    private var processedFrames = 0

    /** Käsin valittu symbolikoko: ohittaa auto-haun kokonaan. null = auto. */
    var forcedSize: SymbolInfo? = null
        set(value) {
            field = value
            reset()
        }

    var status = Status(null, 0f, 0)
        private set

    /** Käsittelee yhden ruudun. Palauttaa dekoodauksen tuloksen heti kun se onnistuu. */
    fun process(gray: Mat): RepairResult? {
        val t0 = SystemClock.elapsedRealtime()
        processedFrames++
        // Paikannus pienennetyllä kuvalla (kynnystys + kontuurit ovat kalliita);
        // warp ja näytteistys tehdään silti täyden resoluution kuvasta.
        val longest = maxOf(gray.rows(), gray.cols())
        val locateScale = minOf(1.0, LOCATE_MAX_SIDE.toDouble() / longest)
        val small = if (locateScale < 1.0) {
            Mat().also { Imgproc.resize(gray, it, Size(), locateScale, locateScale, Imgproc.INTER_AREA) }
        } else gray
        try {
            return processWith(gray, small, locateScale, t0)
        } finally {
            if (small !== gray) small.release()
        }
    }

    private fun processWith(gray: Mat, small: Mat, locateScale: Double, t0: Long): RepairResult? {
        // Nelikulmiot välimuistiin per kuvasuhde (Python quad_cache).
        val quadCache = HashMap<Int, List<Quad>>()
        fun quadsFor(aspect: Float): List<Quad> =
            quadCache.getOrPut((aspect * 100).roundToInt()) {
                QuadLocator.locate(small, aspect).map { q ->
                    Array(4) { Point(q[it].x / locateScale, q[it].y / locateScale) }
                }
            }

        val candidates: List<SymbolGeometry> =
            forcedSize?.let { listOf(SymbolGeometry.of(it)) }
                ?: locked?.let { listOf(SymbolGeometry.of(it)) }
                ?: selectSizes(gray, ::quadsFor)

        var result: RepairResult? = null
        var bestDp = -9f
        var bestGeo: SymbolGeometry? = null
        var bestFrames = 0
        for (geo in candidates) {
            val quads = quadsFor(geo.aspect)
            if (quads.isEmpty()) continue
            val blurs = Warper.warpedBlurs(gray, quads, geo)
            val a = geo.analyze(blurs) ?: continue
            val acc = accumulators.getOrPut(geo.info.name) { EvidenceAccumulator(geo.info) }
            acc.add(a.dp, a.evidence)
            if (a.dp > bestDp) {
                bestDp = a.dp
                bestGeo = geo
                bestFrames = acc.frames
            }
            if (result == null) {
                val res = acc.decode()
                if (res != null) result = RepairResult(res, acc.frames)
            }
        }

        if (result != null) {
            locked = result.decode.symbol
            lostFrames = 0
            // Vapauta muiden kokojen evidenssit.
            accumulators.keys.retainAll(setOf(result.decode.symbol.name))
        } else if (bestGeo == null) {
            lostFrames++
            if (lostFrames >= LOCK_LOST_LIMIT) {
                locked = null
                accumulators.clear()
            }
        }
        status = Status(
            bestGeo?.info?.name ?: locked?.name ?: forcedSize?.name,
            if (bestDp > -9f) bestDp else 0f,
            bestFrames,
            processedFrames,
        )
        Log.d(
            TAG,
            "ruutu $processedFrames: ${SystemClock.elapsedRealtime() - t0} ms, " +
                "ehdokkaat=${candidates.map { it.info.name }}, paras=${bestGeo?.info?.name} " +
                "d'=${"%.2f".format(bestDp)}, tulos=${result?.decode?.text != null}",
        )
        return result
    }

    /**
     * Karkea reunakuvion sovitus tunnetuille koille; top 3 yli kynnyksen.
     * Koot jotka eivät mahdu kuvan resoluutioon (alle 3 px/moduuli) ohitetaan ilman
     * warpia — muuten 144x144:n 2304x2304-warppaus joka ruudulla tukkisi putken.
     */
    private fun selectSizes(gray: Mat, quadsFor: (Float) -> List<Quad>): List<SymbolGeometry> {
        val scored = ArrayList<Pair<Float, SymbolGeometry>>()
        for (s in Symbols.all) {
            val geo = SymbolGeometry.of(s)
            val quads = quadsFor(geo.aspect)
            if (quads.isEmpty()) continue
            val maxSide = quads.maxOf { quadSide(it) }
            if (maxOf(s.rows, s.cols) * MIN_PX_PER_MODULE > maxSide) continue
            val score = geo.quickScore(Warper.warpedBlurs(gray, quads, geo))
            scored.add(score to geo)
        }
        return scored.sortedByDescending { it.first }
            .take(3)
            .filter { it.first > 0.5f }
            .map { it.second }
    }

    /** Nelikulmion keskimääräinen sivun pituus pikseleinä. */
    private fun quadSide(q: Quad): Double {
        var sum = 0.0
        for (i in 0..3) {
            val a = q[i]
            val b = q[(i + 1) % 4]
            val dx = b.x - a.x
            val dy = b.y - a.y
            sum += sqrt(dx * dx + dy * dy)
        }
        return sum / 4
    }

    fun reset() {
        accumulators.clear()
        locked = null
        lostFrames = 0
        processedFrames = 0
        status = Status(null, 0f, 0)
    }

    /** Paras kertynyt evidenssi ehdokashakua varten: käsin valittu / lukittu koko ensin. */
    fun bestEvidence(): Pair<SymbolInfo, Array<FloatArray>>? {
        val preferred = forcedSize ?: locked
        val acc = preferred?.let { accumulators[it.name] }
            ?: accumulators.values.maxByOrNull { it.frames }
            ?: return null
        val e = acc.evidence() ?: return null
        return acc.info to e
    }

    private companion object {
        const val TAG = "RepairPipeline"

        /** Näin monta tyhjää ruutua lukituksen jälkeen -> hae koko uudelleen. */
        const val LOCK_LOST_LIMIT = 10

        /** Alle tämän ei kannata näytteistää auto-haussa (suositus 5-6 px/moduuli). */
        const val MIN_PX_PER_MODULE = 3.0

        /** Paikannus ajetaan enintään tämän sivuisella kuvalla (nopeus). */
        const val LOCATE_MAX_SIDE = 1000
    }
}
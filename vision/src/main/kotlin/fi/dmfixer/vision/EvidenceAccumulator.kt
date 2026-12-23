package fi.dmfixer.vision

import fi.dmfixer.core.DecodeResult
import fi.dmfixer.core.Ecc200Decoder
import fi.dmfixer.core.SymbolInfo
import kotlin.math.min

/**
 * Kertyvä evidenssi yli ruutujen (Python Reader.add / E).
 * Paino = min(d', 5)^2: hyvät ruudut painavat enemmän, huonot eivät pilaa keskiarvoa.
 * Puhdas Kotlin — RS-dekoodaus delegoidaan core-moduulille.
 */
class EvidenceAccumulator(val info: SymbolInfo) {

    private val sum = Array(info.rows) { FloatArray(info.cols) }
    private var weight = 0.0

    var frames = 0
        private set

    fun add(dp: Float, evidence: Array<FloatArray>) {
        if (dp <= 0f) return
        val w = min(dp, 5f).toDouble().let { it * it }
        for (r in 0 until info.rows) {
            val row = sum[r]
            val e = evidence[r]
            for (c in 0 until info.cols) row[c] += (w * e[c]).toFloat()
        }
        weight += w
        frames++
    }

    /** Painotettu keskiarvo, rajattu ±1; null jos ei vielä ruutuja. */
    fun evidence(): Array<FloatArray>? {
        if (weight <= 0.0) return null
        val w = weight.toFloat()
        return Array(info.rows) { r ->
            FloatArray(info.cols) { c -> (sum[r][c] / w).coerceIn(-1f, 1f) }
        }
    }

    /** Yritä dekoodaus kertyneestä evidenssistä. */
    fun decode(): DecodeResult? = evidence()?.let { Ecc200Decoder.decode(it, info.rows, info.cols) }

    fun reset() {
        for (row in sum) row.fill(0f)
        weight = 0.0
        frames = 0
    }
}
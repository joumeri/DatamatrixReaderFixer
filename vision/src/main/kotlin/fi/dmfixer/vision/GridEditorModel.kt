package fi.dmfixer.vision

import fi.dmfixer.core.DecodeResult
import fi.dmfixer.core.Ecc200Decoder
import fi.dmfixer.core.ReedSolomon
import fi.dmfixer.core.SymbolInfo

/**
 * Manuaalisen moduuliruudukko-editorin tila (Phase 5). Puhdas Kotlin — ei OpenCV:tä.
 *
 * Perustana warpin näytteistämä evidenssi; käyttäjän napautukset kiertävät moduulin
 * tilaa AUTO -> DARK -> LIGHT -> UNKNOWN -> AUTO. Pakotettu arvo yliajaa näytteen
 * täydellä luottamuksella, UNKNOWN merkitään RS-poistoksi (epäluotettava).
 * Palaute lasketaan coren dekooderilla ja syndroomilla joka muutoksesta.
 */
class GridEditorModel(val info: SymbolInfo) {

    enum class Module { AUTO, DARK, LIGHT, UNKNOWN }

    /** Warpin evidenssi; asetus nollaa muokkaukset (ruudukko on uusi). */
    var base: Array<FloatArray> = Array(info.rows) { FloatArray(info.cols) }
        set(value) {
            require(value.size == info.rows && value.all { it.size == info.cols })
            field = value
            overrides.clear()
        }

    private val overrides = HashMap<Int, Module>()

    val overrideCount: Int get() = overrides.size

    fun moduleAt(r: Int, c: Int): Module = overrides[r * info.cols + c] ?: Module.AUTO

    /** Napautuskierto; palauttaa uuden tilan. */
    fun cycle(r: Int, c: Int): Module {
        val next = when (moduleAt(r, c)) {
            Module.AUTO -> Module.DARK
            Module.DARK -> Module.LIGHT
            Module.LIGHT -> Module.UNKNOWN
            Module.UNKNOWN -> Module.AUTO
        }
        set(r, c, next)
        return next
    }

    fun set(r: Int, c: Int, module: Module) {
        val key = r * info.cols + c
        if (module == Module.AUTO) overrides.remove(key) else overrides[key] = module
    }

    fun resetOverrides() = overrides.clear()

    /** Evidenssi muokkausten kanssa: pakotettu ±1, tuntematon 0. */
    fun evidence(): Array<FloatArray> = Array(info.rows) { r ->
        FloatArray(info.cols) { c ->
            when (moduleAt(r, c)) {
                Module.AUTO -> base[r][c]
                Module.DARK -> 1f
                Module.LIGHT -> -1f
                Module.UNKNOWN -> 0f
            }
        }
    }

    class Feedback(
        /** Dekoodattu tulos tai null jos RS ei korjaa. */
        val result: DecodeResult?,
        /** Lohkot joiden syndroomat eivät ole nollia (virheellisiä). */
        val badBlocks: Int,
        val blocks: Int,
        /** Matalan luottamuksen koodisanat (alle 0.9). */
        val uncertain: Int,
    )

    /** Live-palaute: dekoodausyritys + syndroomatilastot. */
    fun feedback(): Feedback {
        val e = evidence()
        val cw = Ecc200Decoder.codewords(e, info)
        val uncertain = cw.confidence.count { it < 0.9f }
        val result = Ecc200Decoder.decode(e, info.rows, info.cols)
        if (result != null) return Feedback(result, 0, info.blocks, uncertain)
        // Syndroomat lohkoittain (sama lomitus kuin Ecc200Decoder.blockIndices).
        var bad = 0
        for (b in 0 until info.blocks) {
            val di = (b until info.dataCw step info.blocks).toList()
            val ei = (info.dataCw + b until info.dataCw + info.eccCw step info.blocks).toList()
            val idx = di + ei
            val blk = IntArray(idx.size) { cw.values[idx[it]] }
            if (ReedSolomon.syndromes(blk, info.eccPerBlock).any { it != 0 }) bad++
        }
        return Feedback(null, bad, info.blocks, uncertain)
    }
}
package fi.dmfixer.vision

import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.Placement
import fi.dmfixer.core.Symbols
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GridEditorModelTest {

    private val info = Symbols.find(20, 20)!!

    private fun cleanModel(text: String): Pair<GridEditorModel, Array<BooleanArray>> {
        val m = assertNotNull(Ecc200Encoder.encode(text, 20, 20))
        val geo = SymbolGeometry.of(info)
        val a = assertNotNull(geo.analyze(listOf(Render.plain(m))))
        return GridEditorModel(info).apply { base = a.evidence } to m
    }

    @Test
    fun cleanBaseDecodes() {
        val (model, _) = cleanModel("EDITOR-CLEAN")
        val f = model.feedback()
        assertEquals("EDITOR-CLEAN", assertNotNull(f.result).text)
        assertEquals(0, f.badBlocks)
    }

    /** Yksi moduuli per koodisana (cw 1..n): varmistaa n eri vaurioitunutta koodisanaa. */
    private fun cellsHittingDistinctCodewords(n: Int): List<Pair<Int, Int>> {
        val pm = Placement.get(info.coreRows, info.coreCols)
        return (1..n).map { cw -> pm.row(cw, 1) + 1 to pm.col(cw, 1) + 1 }
    }

    @Test
    fun manualFixBeyondRsCapacity() {
        val text = "EDITOR-MANUAL-FIX"
        val (model, truth) = cleanModel(text)
        // Käännä 16 moduulia eri koodisanoista: yli RS:n korjauskapasiteetin (t = 9).
        val cells = cellsHittingDistinctCodewords(16)
        for ((r, c) in cells) model.base[r][c] = -model.base[r][c]
        val broken = model.feedback()
        assertNull(broken.result, "16 virheen ei pitäisi dekoodautua automaattisesti")
        assertTrue(broken.badBlocks >= 1)
        // Käyttäjä korjaa moduulit käsin totuuden mukaisiksi.
        for ((r, c) in cells) {
            model.set(r, c, if (truth[r][c]) GridEditorModel.Module.DARK else GridEditorModel.Module.LIGHT)
        }
        val fixed = model.feedback()
        assertEquals(text, assertNotNull(fixed.result, "käsin korjattu ei dekoodautunut").text)
        assertEquals(16, model.overrideCount)
    }

    @Test
    fun unknownMarksUseErasurePath() {
        val text = "EDITOR-ERASURE"
        val (model, truth) = cleanModel(text)
        // 12 TUMMAA moduulia eri koodisanoista: tuntematon luetaan bitiksi 0, joten
        // vaurio jää päälle ja RS:n on käsiteltävä ne poistoina (<= kapasiteetti 13).
        val pm = Placement.get(info.coreRows, info.coreCols)
        val cells = LinkedHashMap<Int, Pair<Int, Int>>()
        for (cw in 1..(info.dataCw + info.eccCw)) {
            for (b in 1..8) {
                val r = pm.row(cw, b) + 1
                val c = pm.col(cw, b) + 1
                if (truth[r][c] && cw !in cells) {
                    cells[cw] = r to c
                    break
                }
            }
            if (cells.size >= 12) break
        }
        assertEquals(12, cells.size)
        for ((r, c) in cells.values) model.base[r][c] = -model.base[r][c]
        assertNull(model.feedback().result)
        for ((r, c) in cells.values) model.set(r, c, GridEditorModel.Module.UNKNOWN)
        val f = model.feedback()
        assertEquals(text, assertNotNull(f.result, "poistopolku ei dekoodautunut").text)
        assertTrue(f.result.erasures > 0)
    }

    @Test
    fun tapCycleOrder() {
        val (model, _) = cleanModel("CYCLE")
        assertEquals(GridEditorModel.Module.AUTO, model.moduleAt(5, 5))
        assertEquals(GridEditorModel.Module.DARK, model.cycle(5, 5))
        assertEquals(1f, model.evidence()[5][5])
        assertEquals(GridEditorModel.Module.LIGHT, model.cycle(5, 5))
        assertEquals(-1f, model.evidence()[5][5])
        assertEquals(GridEditorModel.Module.UNKNOWN, model.cycle(5, 5))
        assertEquals(0f, model.evidence()[5][5])
        assertEquals(GridEditorModel.Module.AUTO, model.cycle(5, 5))
        assertEquals(0, model.overrideCount)
    }

    @Test
    fun newBaseResetsOverrides() {
        val (model, _) = cleanModel("RESET")
        model.set(5, 5, GridEditorModel.Module.DARK)
        assertEquals(1, model.overrideCount)
        model.base = Array(20) { FloatArray(20) }
        assertEquals(0, model.overrideCount)
        model.set(4, 4, GridEditorModel.Module.LIGHT)
        model.resetOverrides()
        assertEquals(0, model.overrideCount)
    }
}
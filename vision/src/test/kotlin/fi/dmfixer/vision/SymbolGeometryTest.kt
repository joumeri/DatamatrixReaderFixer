package fi.dmfixer.vision

import fi.dmfixer.core.Ecc200Decoder
import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.SymbolInfo
import fi.dmfixer.core.Symbols
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SymbolGeometryTest {

    private fun modules(text: String, rows: Int, cols: Int): Array<BooleanArray> =
        assertNotNull(Ecc200Encoder.encode(text, rows, cols), "enkoodaus epäonnistui $rows x $cols")

    private fun assertDecodes(geo: SymbolGeometry, img: FloatArray, expected: String) {
        val a = assertNotNull(geo.analyze(listOf(img)), "analyysi epäonnistui ${geo.info.name}")
        assertTrue(a.dp > 0.5f, "d' liian pieni: ${a.dp}")
        val res = assertNotNull(Ecc200Decoder.decode(a.evidence, geo.rows, geo.cols), "RS-dekoodaus epäonnistui")
        assertEquals(expected, res.text)
    }

    @Test
    fun cleanRenderDecodesAllSizes() {
        for (s in Symbols.all) {
            val geo = SymbolGeometry.of(s)
            val m = modules("A", s.rows, s.cols)
            val a = assertNotNull(geo.analyze(listOf(Render.plain(m))), "analyysi: ${s.name}")
            // Evidenssin etumerkkien on vastattava jokaista moduulia (myös reunakuvio).
            for (r in 0 until s.rows) for (c in 0 until s.cols) {
                val e = a.evidence[r][c]
                assertTrue(if (m[r][c]) e > 0.9f else e < -0.9f, "moduuli ($r,$c) ${s.name}: $e")
            }
            val res = assertNotNull(Ecc200Decoder.decode(a.evidence, s.rows, s.cols), "dekoodaus: ${s.name}")
            assertEquals("A", res.text, s.name)
        }
    }

    @Test
    fun rotationsAreRecovered() {
        val geo = SymbolGeometry.of(Symbols.find(20, 20)!!)
        val text = "PCBA;200043-C;DAR;2635;0001"
        val m = modules(text, 20, 20)
        for (k in 0..3) {
            assertDecodes(geo, Render.plain(Render.rotated(m, k)), text)
        }
    }

    @Test
    fun invertedRenderIsRecovered() {
        val geo = SymbolGeometry.of(Symbols.find(20, 20)!!)
        val text = "INVERTED-TEST"
        assertDecodes(geo, Render.plain(modules(text, 20, 20), dark = 220f, light = 30f), text)
    }

    @Test
    fun rectangularSymbolAndRot180() {
        val geo = SymbolGeometry.of(Symbols.find(8, 18)!!)
        val text = "ABC12"
        val m = modules(text, 8, 18)
        assertDecodes(geo, Render.plain(m), text)
        // 180°: rivejä ja sarakkeita käännetään (mitat säilyvät).
        val rot = Array(8) { i -> BooleanArray(18) { j -> m[7 - i][17 - j] } }
        assertDecodes(geo, Render.plain(rot), text)
    }

    @Test
    fun offsetAndScaleAreRecovered() {
        val geo = SymbolGeometry.of(Symbols.find(20, 20)!!)
        val text = "OFFSET+SCALE"
        val img = Render.transformed(modules(text, 20, 20), sx = 1.04f, sy = 0.96f, ox = 0.3f, oy = -0.25f)
        assertDecodes(geo, img, text)
    }

    @Test
    fun multiRegionSymbol() {
        val geo = SymbolGeometry.of(Symbols.find(32, 32)!!)
        val text = "MULTI-REGION 32x32 TEST;1234567890"
        assertDecodes(geo, Render.plain(modules(text, 32, 32)), text)
    }

    @Test
    fun quickScoreSeparatesSignalFromFlat() {
        val info: SymbolInfo = Symbols.find(20, 20)!!
        val geo = SymbolGeometry.of(info)
        val good = geo.quickScore(listOf(Render.plain(modules("A", 20, 20))))
        val flat = geo.quickScore(listOf(FloatArray(geo.width * geo.height) { 128f }))
        assertTrue(good > 0.5f, "hyvä kuva: $good")
        assertTrue(flat < 0.5f, "tasainen kuva: $flat")
    }
}
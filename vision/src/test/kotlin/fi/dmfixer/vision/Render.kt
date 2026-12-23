package fi.dmfixer.vision

/** Synteettisten "perspektiivikorjattujen" kuvien renderöinti testeille (ei OpenCV:tä). */
object Render {

    /** Moduulimatriisi -> K px/moduuli harmaakuva. */
    fun plain(
        modules: Array<BooleanArray>,
        dark: Float = 40f,
        light: Float = 210f,
    ): FloatArray {
        val rows = modules.size
        val cols = modules[0].size
        val w = cols * SymbolGeometry.K
        val h = rows * SymbolGeometry.K
        return FloatArray(w * h) { i ->
            val r = i / w / SymbolGeometry.K
            val c = (i % w) / SymbolGeometry.K
            if (modules[r][c]) dark else light
        }
    }

    /**
     * Renderöinti siirtymällä ja mittakaavalla: näytekoordinaatti on
     * x(c) = W/2 + ((c+0.5) - cols/2)*K*sx + ox*K (käänteiskuvaus pikselille).
     * Reunojen ulkopuolella vaalea tausta.
     */
    fun transformed(
        modules: Array<BooleanArray>,
        sx: Float = 1f, sy: Float = 1f,
        ox: Float = 0f, oy: Float = 0f,
        dark: Float = 40f,
        light: Float = 210f,
    ): FloatArray {
        val rows = modules.size
        val cols = modules[0].size
        val k = SymbolGeometry.K
        val w = cols * k
        val h = rows * k
        return FloatArray(w * h) { i ->
            val px = i % w
            val py = i / w
            val c = Math.floor((px - w / 2.0 - ox * k) / (k * sx) + cols / 2.0).toInt()
            val r = Math.floor((py - h / 2.0 - oy * k) / (k * sy) + rows / 2.0).toInt()
            if (r in 0 until rows && c in 0 until cols && modules[r][c]) dark else light
        }
    }

    /** np.rot90(m, k) neliömatriisille. */
    fun rotated(modules: Array<BooleanArray>, k: Int): Array<BooleanArray> {
        val n = modules.size
        require(n == modules[0].size)
        return when (k % 4) {
            0 -> modules
            1 -> Array(n) { i -> BooleanArray(n) { j -> modules[j][n - 1 - i] } }
            2 -> Array(n) { i -> BooleanArray(n) { j -> modules[n - 1 - i][n - 1 - j] } }
            else -> Array(n) { i -> BooleanArray(n) { j -> modules[n - 1 - j][i] } }
        }
    }
}
package fi.dmfixer.core

/**
 * ECC 200 -enkooderi (ASCII-tila). Tuottaa moduulimatriisin kanonisessa asennossa:
 * yhtenäinen L vasemmalla ja alhaalla, kellokuvio ylhäällä ja oikealla; true = tumma.
 * Käytetään ehdokkaiden vertailuun ja mallisovitukseen.
 */
object Ecc200Encoder {

    fun asciiCodewords(text: String): IntArray? {
        val out = ArrayList<Int>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isAsciiDigit() && i + 1 < text.length && text[i + 1].isAsciiDigit()) {
                out.add(130 + (c - '0') * 10 + (text[i + 1] - '0'))
                i += 2
            } else {
                val o = c.code
                if (o > 255) return null
                if (o > 127) {
                    out.add(235)
                    out.add(o - 127)
                } else {
                    out.add(o + 1)
                }
                i++
            }
        }
        return out.toIntArray()
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    private fun padTo(cw: IntArray, n: Int): IntArray? {
        if (cw.size > n) return null
        val out = cw.toMutableList()
        if (out.size < n) {
            out.add(129)
            while (out.size < n) {
                val r = (149 * (out.size + 1)) % 253 + 1
                val t = 129 + r
                out.add(if (t > 254) t - 254 else t)
            }
        }
        return out.toIntArray()
    }

    fun encode(text: String, rows: Int, cols: Int): Array<BooleanArray>? {
        val s = Symbols.find(rows, cols) ?: return null
        val raw = asciiCodewords(text) ?: return null
        val cw = padTo(raw, s.dataCw) ?: return null
        val nec = s.eccPerBlock
        val full = IntArray(s.dataCw + s.eccCw)
        for (b in 0 until s.blocks) {
            val di = (b until s.dataCw step s.blocks).toList()
            val ei = (s.dataCw + b until s.dataCw + s.eccCw step s.blocks).toList()
            val blk = IntArray(di.size) { cw[di[it]] }
            val ecc = ReedSolomon.encode(blk, nec)
            for (j in di.indices) full[di[j]] = blk[j]
            for (j in ei.indices) full[ei[j]] = ecc[j]
        }
        val pm = Placement.get(s.coreRows, s.coreCols)
        val core = Array(s.coreRows) { BooleanArray(s.coreCols) }
        val placed = Array(s.coreRows) { BooleanArray(s.coreCols) }
        for (c in 1..pm.codewordCount) for (b in 1..8) {
            val r = pm.row(c, b)
            val cc = pm.col(c, b)
            core[r][cc] = ((full[c - 1] shr (8 - b)) and 1) == 1
            placed[r][cc] = true
        }
        if (!placed[s.coreRows - 1][s.coreCols - 1]) {      // täytekuvio (fill pattern)
            core[s.coreRows - 1][s.coreCols - 1] = true
            core[s.coreRows - 2][s.coreCols - 2] = true
        }
        val out = Array(rows) { BooleanArray(cols) }
        val rh = s.regionDataRows
        val rw = s.regionDataCols
        for (i in 0 until s.vRegions) for (j in 0 until s.hRegions) {
            val r0 = i * (rh + 2)
            val c0 = j * (rw + 2)
            for (r in 0 until rh) for (c in 0 until rw)
                out[r0 + 1 + r][c0 + 1 + c] = core[i * rh + r][j * rw + c]
            for (r in 0 until rh + 2) out[r0 + r][c0] = true                      // vasen L
            for (c in 0 until rw + 2) out[r0 + rh + 1][c0 + c] = true             // alareuna L
            for (c in 0 until rw + 2) out[r0][c0 + c] = c % 2 == 0                // ylä-kello
            for (r in 0 until rh + 2) out[r0 + r][c0 + rw + 1] = (rh + 1 - r) % 2 == 0   // oikea kello
        }
        return out
    }
}

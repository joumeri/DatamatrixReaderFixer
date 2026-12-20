package fi.dmfixer.core

import java.util.concurrent.ConcurrentHashMap

/**
 * ECC 200 -sijoittelu (ISO/IEC 16022 liite F): kunkin koodisanan 8 bitin paikat datamatriisissa.
 * pos[(cw-1)*8 + (bit-1)] = rivi * ncol + sarake; bit 1 = MSB.
 */
class PlacementMap(val nrow: Int, val ncol: Int, val codewordCount: Int, val pos: IntArray) {
    fun row(cw: Int, bit: Int): Int = pos[(cw - 1) * 8 + (bit - 1)] / ncol
    fun col(cw: Int, bit: Int): Int = pos[(cw - 1) * 8 + (bit - 1)] % ncol
}

object Placement {
    private val cache = ConcurrentHashMap<Long, PlacementMap>()

    fun get(nrow: Int, ncol: Int): PlacementMap =
        cache.getOrPut(nrow.toLong() * 100000L + ncol) { compute(nrow, ncol) }

    private fun compute(nrow: Int, ncol: Int): PlacementMap {
        val arr = BooleanArray(nrow * ncol)
        val posList = HashMap<Int, Int>()   // (chr*8 + bit-1) -> position

        fun module(row0: Int, col0: Int, chr: Int, bit: Int) {
            var row = row0
            var col = col0
            if (row < 0) {
                row += nrow
                col += 4 - ((nrow + 4) % 8)
            }
            if (col < 0) {
                col += ncol
                row += 4 - ((ncol + 4) % 8)
            }
            arr[row * ncol + col] = true
            posList[(chr - 1) * 8 + (bit - 1)] = row * ncol + col
        }

        fun utah(row: Int, col: Int, chr: Int) {
            module(row - 2, col - 2, chr, 1)
            module(row - 2, col - 1, chr, 2)
            module(row - 1, col - 2, chr, 3)
            module(row - 1, col - 1, chr, 4)
            module(row - 1, col, chr, 5)
            module(row, col - 2, chr, 6)
            module(row, col - 1, chr, 7)
            module(row, col, chr, 8)
        }

        fun corner(chr: Int, cells: Array<IntArray>) {
            for (b in cells.indices) module(cells[b][0], cells[b][1], chr, b + 1)
        }

        var chr = 1
        var row = 4
        var col = 0
        while (true) {
            if (row == nrow && col == 0) {
                corner(chr, arrayOf(
                    intArrayOf(nrow - 1, 0), intArrayOf(nrow - 1, 1), intArrayOf(nrow - 1, 2),
                    intArrayOf(0, ncol - 2), intArrayOf(0, ncol - 1), intArrayOf(1, ncol - 1),
                    intArrayOf(2, ncol - 1), intArrayOf(3, ncol - 1)))
                chr++
            }
            if (row == nrow - 2 && col == 0 && ncol % 4 != 0) {
                corner(chr, arrayOf(
                    intArrayOf(nrow - 3, 0), intArrayOf(nrow - 2, 0), intArrayOf(nrow - 1, 0),
                    intArrayOf(0, ncol - 4), intArrayOf(0, ncol - 3), intArrayOf(0, ncol - 2),
                    intArrayOf(0, ncol - 1), intArrayOf(1, ncol - 1)))
                chr++
            }
            if (row == nrow - 2 && col == 0 && ncol % 8 == 4) {
                corner(chr, arrayOf(
                    intArrayOf(nrow - 3, 0), intArrayOf(nrow - 2, 0), intArrayOf(nrow - 1, 0),
                    intArrayOf(0, ncol - 2), intArrayOf(0, ncol - 1), intArrayOf(1, ncol - 1),
                    intArrayOf(2, ncol - 1), intArrayOf(3, ncol - 1)))
                chr++
            }
            if (row == nrow + 4 && col == 2 && ncol % 8 == 0) {
                corner(chr, arrayOf(
                    intArrayOf(nrow - 1, 0), intArrayOf(nrow - 1, ncol - 1), intArrayOf(0, ncol - 3),
                    intArrayOf(0, ncol - 2), intArrayOf(0, ncol - 1), intArrayOf(1, ncol - 3),
                    intArrayOf(1, ncol - 2), intArrayOf(1, ncol - 1)))
                chr++
            }
            do {
                if (row < nrow && col >= 0 && !arr[row * ncol + col]) {
                    utah(row, col, chr)
                    chr++
                }
                row -= 2
                col += 2
            } while (row >= 0 && col < ncol)
            row += 1
            col += 3
            do {
                if (row >= 0 && col < ncol && !arr[row * ncol + col]) {
                    utah(row, col, chr)
                    chr++
                }
                row += 2
                col -= 2
            } while (row < nrow && col >= 0)
            row += 3
            col += 1
            if (!(row < nrow || col < ncol)) break
        }
        val ncw = chr - 1
        val pos = IntArray(ncw * 8)
        for ((k, v) in posList) if (k < pos.size) pos[k] = v
        return PlacementMap(nrow, ncol, ncw, pos)
    }
}

package fi.dmfixer.core

internal fun evidence(matrix: List<String>): Array<FloatArray> =
    Array(matrix.size) { r -> FloatArray(matrix[r].length) { c -> if (matrix[r][c] == '1') 1f else -1f } }

internal fun evidence(matrix: Array<BooleanArray>): Array<FloatArray> =
    Array(matrix.size) { r -> FloatArray(matrix[r].size) { c -> if (matrix[r][c]) 1f else -1f } }

internal fun rowsOf(matrix: Array<BooleanArray>): List<String> =
    matrix.map { row -> row.joinToString("") { if (it) "1" else "0" } }

/** Kaikki datamoduulien (ei reunakuvio) sijainnit. */
internal fun interiorCells(rows: Int, cols: Int): List<Pair<Int, Int>> =
    (1 until rows - 1).flatMap { r -> (1 until cols - 1).map { c -> r to c } }

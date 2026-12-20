package fi.dmfixer.core

/**
 * ECC 200 -symbolin ominaisuudet (ISO/IEC 16022).
 * @param vRegions pystysuuntaisten datalueiden määrä, @param hRegions vaakasuuntaisten
 */
data class SymbolInfo(
    val rows: Int,
    val cols: Int,
    val vRegions: Int,
    val hRegions: Int,
    val dataCw: Int,
    val eccCw: Int,
    val blocks: Int,
) {
    val name: String get() = "${rows}x$cols"
    val isSquare: Boolean get() = rows == cols

    /** Yhden datalueen datamoduulien rivit/sarakkeet (ilman reunakuvioita). */
    val regionDataRows: Int get() = rows / vRegions - 2
    val regionDataCols: Int get() = cols / hRegions - 2

    /** Datamoduulien yhdistetty matriisi: sijoittelualgoritmin koko. */
    val coreRows: Int get() = vRegions * regionDataRows
    val coreCols: Int get() = hRegions * regionDataCols

    /** ECC-symbolien määrä per lohko. */
    val eccPerBlock: Int get() = eccCw / blocks
}

object Symbols {
    val all: List<SymbolInfo> = listOf(
        SymbolInfo(10, 10, 1, 1, 3, 5, 1), SymbolInfo(12, 12, 1, 1, 5, 7, 1),
        SymbolInfo(14, 14, 1, 1, 8, 10, 1), SymbolInfo(16, 16, 1, 1, 12, 12, 1),
        SymbolInfo(18, 18, 1, 1, 18, 14, 1), SymbolInfo(20, 20, 1, 1, 22, 18, 1),
        SymbolInfo(22, 22, 1, 1, 30, 20, 1), SymbolInfo(24, 24, 1, 1, 36, 24, 1),
        SymbolInfo(26, 26, 1, 1, 44, 28, 1), SymbolInfo(32, 32, 2, 2, 62, 36, 1),
        SymbolInfo(36, 36, 2, 2, 86, 42, 1), SymbolInfo(40, 40, 2, 2, 114, 48, 1),
        SymbolInfo(44, 44, 2, 2, 144, 56, 1), SymbolInfo(48, 48, 2, 2, 174, 68, 1),
        SymbolInfo(52, 52, 2, 2, 204, 84, 2), SymbolInfo(64, 64, 4, 4, 280, 112, 2),
        SymbolInfo(72, 72, 4, 4, 368, 144, 4), SymbolInfo(80, 80, 4, 4, 456, 192, 4),
        SymbolInfo(88, 88, 4, 4, 576, 224, 4), SymbolInfo(96, 96, 4, 4, 696, 272, 4),
        SymbolInfo(104, 104, 4, 4, 816, 336, 6), SymbolInfo(120, 120, 6, 6, 1050, 408, 6),
        SymbolInfo(132, 132, 6, 6, 1304, 496, 8), SymbolInfo(144, 144, 6, 6, 1558, 620, 10),
        SymbolInfo(8, 18, 1, 1, 5, 7, 1), SymbolInfo(8, 32, 1, 2, 10, 11, 1),
        SymbolInfo(12, 26, 1, 1, 16, 14, 1), SymbolInfo(12, 36, 1, 2, 22, 18, 1),
        SymbolInfo(16, 36, 1, 2, 32, 24, 1), SymbolInfo(16, 48, 1, 2, 49, 28, 1),
    )

    private val byDims = all.associateBy { it.rows to it.cols }

    fun find(rows: Int, cols: Int): SymbolInfo? = byDims[rows to cols]

    /** Jäsentää "20", "20x20" tai "8x18". */
    fun parse(text: String): SymbolInfo? {
        val t = text.trim().lowercase()
        val parts = t.split('x')
        val r = parts[0].toIntOrNull() ?: return null
        val c = if (parts.size > 1) parts[1].toIntOrNull() ?: return null else r
        return find(r, c)
    }
}

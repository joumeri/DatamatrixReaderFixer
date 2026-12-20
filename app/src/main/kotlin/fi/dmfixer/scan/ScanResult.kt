package fi.dmfixer.scan

import com.google.mlkit.vision.barcode.common.Barcode

/** Yksi luettu koodi. */
data class ScanResult(
    val format: String,
    val text: String,
    val timeMillis: Long = System.currentTimeMillis(),
) {
    val isDataMatrix: Boolean get() = format == "DataMatrix"
}

internal fun formatName(format: Int): String = when (format) {
    Barcode.FORMAT_DATA_MATRIX -> "DataMatrix"
    Barcode.FORMAT_QR_CODE -> "QR"
    Barcode.FORMAT_AZTEC -> "Aztec"
    Barcode.FORMAT_PDF417 -> "PDF417"
    Barcode.FORMAT_CODE_128 -> "Code 128"
    Barcode.FORMAT_CODE_39 -> "Code 39"
    Barcode.FORMAT_CODE_93 -> "Code 93"
    Barcode.FORMAT_CODABAR -> "Codabar"
    Barcode.FORMAT_EAN_13 -> "EAN-13"
    Barcode.FORMAT_EAN_8 -> "EAN-8"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_UPC_A -> "UPC-A"
    Barcode.FORMAT_UPC_E -> "UPC-E"
    else -> "Muu"
}

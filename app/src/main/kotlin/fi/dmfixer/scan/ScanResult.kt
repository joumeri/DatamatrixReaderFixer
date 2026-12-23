package fi.dmfixer.scan

import com.google.mlkit.vision.barcode.common.Barcode

/** Yksi luettu koodi. Korjaustilan tuloksissa mukana RS-tilastot. */
data class ScanResult(
    val format: String,
    val text: String,
    val timeMillis: Long = System.currentTimeMillis(),
    /** RS:n korjaamat virheet + poistot (korjaustila). */
    val errors: Int = 0,
    /** Poistoina käsitellyt epäluotettavat koodisanat (korjaustila). */
    val erasures: Int = 0,
    /** Kertyneiden ruutujen määrä; > 0 = korjaustilan tulos. */
    val frames: Int = 0,
    /** Sisällön tyyppi (Teksti, URL, Sähköposti…); null jos ei tiedossa. */
    val valueType: String? = null,
    /** Koodin alueen koko analyysikuvan pikseleinä; 0 jos ei tiedossa. */
    val boxWidth: Int = 0,
    val boxHeight: Int = 0,
    /** ECC 200 -symbolin koko (esim. "20x20"), vain korjaustilan tuloksissa. */
    val symbolSize: String? = null,
) {
    val isDataMatrix: Boolean get() = format.startsWith("DataMatrix")
    val repaired: Boolean get() = frames > 0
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

internal fun valueTypeName(type: Int): String? = when (type) {
    Barcode.TYPE_TEXT -> "Teksti"
    Barcode.TYPE_URL -> "URL"
    Barcode.TYPE_EMAIL -> "Sähköposti"
    Barcode.TYPE_PHONE -> "Puhelin"
    Barcode.TYPE_SMS -> "SMS"
    Barcode.TYPE_WIFI -> "WiFi"
    Barcode.TYPE_GEO -> "Sijainti"
    Barcode.TYPE_CONTACT_INFO -> "Yhteystieto"
    Barcode.TYPE_PRODUCT -> "Tuote"
    Barcode.TYPE_ISBN -> "ISBN"
    Barcode.TYPE_CALENDAR_EVENT -> "Kalenteri"
    Barcode.TYPE_DRIVER_LICENSE -> "Ajokortti"
    else -> null
}

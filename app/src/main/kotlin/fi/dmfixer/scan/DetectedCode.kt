package fi.dmfixer.scan

import android.graphics.Rect

/** Yksi kuvasta luettu koodi sijainteineen (koordinaatit pystyyn käännetyssä kuvassa). */
data class DetectedCode(
    val format: String,
    val text: String,
    /** ML Kitin rajaava suorakulmio kuvan pikseleinä; null jos ei tiedossa. */
    val box: Rect?,
    /** Sisällön tyyppi (Teksti, URL…); null jos ei tiedossa. */
    val valueType: String? = null,
)

/** Muunnos historianäyttöä varten. */
fun DetectedCode.toScanResult(): ScanResult = ScanResult(
    format = format,
    text = text,
    valueType = valueType,
    boxWidth = box?.width() ?: 0,
    boxHeight = box?.height() ?: 0,
)

/** Yhden ruudun lukutulokset: kaikki koodit + kuvan mitat koordinaattimuunnosta varten. */
data class FrameDetections(
    val codes: List<DetectedCode>,
    val imageWidth: Int,
    val imageHeight: Int,
)
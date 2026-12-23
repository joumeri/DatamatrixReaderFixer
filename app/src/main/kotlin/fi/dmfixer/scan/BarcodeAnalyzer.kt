package fi.dmfixer.scan

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/**
 * Lukee QR-, viivakoodi- ja DataMatrix-koodit ML Kitillä kameran kuvavirrasta.
 * Palauttaa kaikki ruudusta löydetyt koodit sijainteineen (FrameDetections),
 * jotta UI voi piirtää tekstit koodien päälle. Callbackit tulevat analyysisäikeessä.
 */
class BarcodeAnalyzer(
    private val onFrame: (FrameDetections) -> Unit,
    /** Kutsutaan kun kuvasta ei löytynyt yhtään koodia. */
    private val onNothing: () -> Unit = {},
) : ImageAnalysis.Analyzer {

    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
    )

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val media = imageProxy.image
        if (media == null) {
            imageProxy.close()
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val input = InputImage.fromMediaImage(media, rotation)
        // ML Kitin koordinaatit ovat pystyyn käännetyssä kuvassa.
        val uprightW = if (rotation % 180 != 0) media.height else media.width
        val uprightH = if (rotation % 180 != 0) media.width else media.height
        scanner.process(input)
            .addOnSuccessListener { codes ->
                val detected = codes.mapNotNull { b ->
                    val text = b.rawValue ?: b.displayValue ?: return@mapNotNull null
                    DetectedCode(formatName(b.format), text, b.boundingBox, valueTypeName(b.valueType))
                }
                if (detected.isEmpty()) onNothing()
                else onFrame(FrameDetections(detected, uprightW, uprightH))
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    fun close() = scanner.close()
}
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
 * Tulokset välitetään callbackille analyysisäikeessä.
 */
class BarcodeAnalyzer(
    private val onResults: (List<ScanResult>) -> Unit,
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
        val input = InputImage.fromMediaImage(media, imageProxy.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { codes ->
                val results = codes.mapNotNull { b ->
                    val text = b.rawValue ?: b.displayValue ?: return@mapNotNull null
                    ScanResult(formatName(b.format), text)
                }
                if (results.isEmpty()) onNothing() else onResults(results)
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    fun close() = scanner.close()
}

package fi.dmfixer.vision

import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import fi.dmfixer.core.SymbolInfo

/**
 * CameraX-analyyseri korjaustilaan: ajaa RepairPipelinea analyysisäikeessä,
 * kuristettuna ~4 ruutuun/s. Callbackit tulevat analyysisäikeessä — UI:n pitää
 * siirtää ne pääsäikeeseen. OpenCV pitää olla alustettu (OpenCVLoader.initLocal).
 */
class DataMatrixRepairAnalyzer(
    private val onProgress: (RepairPipeline.Status) -> Unit,
    private val onDecoded: (RepairPipeline.RepairResult) -> Unit,
    /** Käsin valittu symbolikoko; null = automaattinen haku. */
    forcedSize: SymbolInfo? = null,
    /** Kertynyt evidenssi joka ruudulta (ehdokashakua varten). */
    private val onEvidence: (SymbolInfo, Array<FloatArray>) -> Unit = { _, _ -> },
) : ImageAnalysis.Analyzer {

    private val pipeline = RepairPipeline().apply { this.forcedSize = forcedSize }
    private var lastRun = 0L
    private var lastText: String? = null

    override fun analyze(imageProxy: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastRun < MIN_INTERVAL_MS) return
            lastRun = now
            val gray = FrameGray.toGray(imageProxy)
            try {
                // Yksittäisen ruudun virhe ei saa tappaa analyysisäiettä.
                val result = try {
                    pipeline.process(gray)
                } catch (e: Exception) {
                    Log.e("RepairAnalyzer", "ruudun käsittely epäonnistui", e)
                    null
                }
                onProgress(pipeline.status)
                pipeline.bestEvidence()?.let { (info, e) -> onEvidence(info, e) }
                if (result != null && result.decode.text != lastText) {
                    lastText = result.decode.text
                    onDecoded(result)
                }
            } finally {
                gray.release()
            }
        } finally {
            imageProxy.close()
        }
    }

    /** Nollaa kertyvä evidenssi ja päästää saman koodin uudelleen läpi. */
    fun reset() {
        pipeline.reset()
        lastText = null
    }

    private companion object {
        const val MIN_INTERVAL_MS = 250L
    }
}
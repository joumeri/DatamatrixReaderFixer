package fi.dmfixer.ui

import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import fi.dmfixer.scan.BarcodeAnalyzer
import fi.dmfixer.scan.FrameDetections
import fi.dmfixer.scan.ScanResult
import fi.dmfixer.core.SymbolInfo
import fi.dmfixer.scan.toScanResult
import fi.dmfixer.vision.DataMatrixRepairAnalyzer
import fi.dmfixer.vision.RepairPipeline
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/** Pysäytetty ruutu: näyttökuva + siihen piirretyt lukutulokset. */
private class FrozenFrame(val bitmap: ImageBitmap, val detections: FrameDetections)

/**
 * CameraX-esikatselu + analyysi: normaalitilassa ML Kit, korjaustilassa
 * vision-moduulin DataMatrix-putki.
 *
 * @param showMode "Näytä": kun koodi luetaan, kuva pysäytetään ja luetut tekstit
 * piirretään koodien päälle. Kosketus jatkaa lukemista.
 */
@Composable
fun CameraPreview(
    activity: ComponentActivity,
    torchOn: Boolean,
    repairMode: Boolean,
    showMode: Boolean = false,
    /** Näytä: "Kuva" painettu — pysäytä seuraavaan ruutuun jossa koodeja. */
    captureRequested: Boolean = false,
    /** Korjaustila: käsin valittu symbolikoko; null = auto-haku. */
    repairSize: SymbolInfo? = null,
    onResults: (List<ScanResult>) -> Unit,
    /** Näytä: kuva pysähtyi — nämä koodit luetiin tästä ruudusta (korvaa listan). */
    onFrozenFrame: (List<ScanResult>) -> Unit = {},
    /** Näytä: käyttäjä kosketti jäädytettyä kuvaa — luku jatkuu, lista nollataan. */
    onResumeTap: () -> Unit = {},
    onRepairStatus: (RepairPipeline.Status) -> Unit = {},
    onRepairResult: (RepairPipeline.RepairResult) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val previewView = remember {
        PreviewView(activity).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(activity) }
    var frozen by remember { mutableStateOf<FrozenFrame?>(null) }
    // Tauko: analyysi ohittaa ruudut kunnes käyttäjä painaa "Jatka" tai koskettaa kuvaa.
    val paused = remember { AtomicBoolean(false) }
    // Luetaan callbackissa ilman kameran uudelleenbindausta.
    val captureState = rememberUpdatedState(captureRequested)

    // "Jatka" (tai Näytä pois): sulata kuva ja jatka lukemista.
    LaunchedEffect(captureRequested) {
        if (!captureRequested) {
            frozen = null
            paused.set(false)
        }
    }

    // Koon vaihto korjaustilassa: uusi analyyseri (nollaa evidenssin), kamera bindataan uudelleen.
    DisposableEffect(repairMode, showMode, repairSize) {
        frozen = null
        paused.set(false)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val inner: ImageAnalysis.Analyzer
        val closeAnalyzer: () -> Unit
        if (repairMode) {
            inner = DataMatrixRepairAnalyzer(
                onProgress = { s -> mainExecutor.execute { onRepairStatus(s) } },
                onDecoded = { r -> mainExecutor.execute { onRepairResult(r) } },
                forcedSize = repairSize,
            )
            closeAnalyzer = {}
        } else {
            val a = BarcodeAnalyzer(
                onFrame = { det ->
                    mainExecutor.execute {
                        if (showMode) {
                            // Näytä: live-kuva jatkuu kunnes "Kuva" on painettu; sitten
                            // pysäytetään seuraavaan ruutuun jossa koodeja (kaikki kuvan
                            // koodit tulevat samassa ruudussa). Lista korvataan — ei dedupia.
                            if (captureState.value && frozen == null) {
                                val bmp = previewView.bitmap
                                if (bmp != null) {
                                    paused.set(true)
                                    frozen = FrozenFrame(bmp.asImageBitmap(), det)
                                    onFrozenFrame(det.codes.map { it.toScanResult() })
                                }
                            }
                        } else {
                            onResults(det.codes.map { it.toScanResult() })
                        }
                    }
                },
            )
            inner = a
            closeAnalyzer = { a.close() }
        }
        val analyzer = ImageAnalysis.Analyzer { proxy ->
            if (paused.get()) proxy.close() else inner.analyze(proxy)
        }
        val providerFuture = ProcessCameraProvider.getInstance(activity)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            // Korkeampi analyysiresoluutio auttaa pienten DataMatrix-koodien luvussa.
            val selector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                )
                .build()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }
            provider.unbindAll()
            camera = provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, mainExecutor)

        onDispose {
            runCatching { providerFuture.get().unbindAll() }
            closeAnalyzer()
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(camera, torchOn) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torchOn)
    }

    // clipToBounds: PreviewView suurentaa TextureViewin FILL_CENTER-katkaisuun;
    // ilman rajausta kuva vuotaa Compose-rajapinnan ulkopuolelle muiden rivien päälle.
    Box(modifier.clipToBounds()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        frozen?.let { f ->
            FrozenOverlay(f) {
                frozen = null
                paused.set(false)
                onResumeTap()
            }
        }
    }
}

/** Pysäytetty kuva + luetut tekstit koodien päällä; kosketus jatkaa lukemista. */
@Composable
private fun FrozenOverlay(frame: FrozenFrame, onResume: () -> Unit) {
    val measurer = rememberTextMeasurer()
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onResume() } }
    ) {
        Image(
            bitmap = frame.bitmap,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(Modifier.fillMaxSize()) {
            // Analyysikuva -> näytön koordinaatit: sama FILL_CENTER-katkaisu kuin esikatselussa.
            val det = frame.detections
            val scale = max(size.width / det.imageWidth, size.height / det.imageHeight)
            val dx = (size.width - det.imageWidth * scale) / 2f
            val dy = (size.height - det.imageHeight * scale) / 2f
            for (code in det.codes) {
                val b = code.box ?: continue
                val l = b.left * scale + dx
                val t = b.top * scale + dy
                val r = b.right * scale + dx
                val bo = b.bottom * scale + dy
                drawRect(
                    color = Color(0xFF00E676),
                    topLeft = Offset(l, t),
                    size = androidx.compose.ui.geometry.Size(r - l, bo - t),
                    style = Stroke(width = 3f),
                )
                val label = code.text.replace('\n', ' ').let {
                    if (it.length > 48) it.take(47) + "…" else it
                }
                val measured = measurer.measure(
                    label,
                    style = TextStyle(fontSize = 13.sp, color = Color.White),
                )
                val pad = 6f
                val tw = measured.size.width + 2 * pad
                val th = measured.size.height + 2 * pad
                var ty = t - th - 4f
                if (ty < 0) ty = bo + 4f
                val tx = l.coerceIn(0f, max(0f, size.width - tw))
                drawRect(Color(0xCC000000), topLeft = Offset(tx, ty),
                    size = androidx.compose.ui.geometry.Size(tw, th))
                drawText(measured, topLeft = Offset(tx + pad, ty + pad))
            }
        }
        Text(
            "Jatka: paina Jatka tai kosketa kuvaa",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                .background(Color(0xCC000000), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
package fi.dmfixer.ui

import android.hardware.camera2.CameraCharacteristics
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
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
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max

/** Lukuikkuna "Kuva"-painalluksesta: tämän jälkeen pysäytetään ilman osumaa. */
private const val READ_WINDOW_MS = 3000L

/** Valittavissa oleva takakameran linssi (optinen "zoom"). */
class LensOption(val label: String, val focalLength: Float, val cameraId: String)

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
private fun focalOf(info: CameraInfo): Float? =
    Camera2Interop.getCameraCharacteristics(info)
        .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        ?.firstOrNull()

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
private fun lensSelector(cameraId: String): CameraSelector =
    Camera2Interop.getCameraSelectorFromCameraId(cameraId)

/** Takalinssit polttovälineen; "1×" = oletuskameran polttoväli. */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
private fun enumerateLenses(provider: ProcessCameraProvider): List<LensOption> {
    val back = provider.availableCameraInfos.filter {
        Camera2Interop.getCameraCharacteristics(it)
            .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    }
    val mainFocal = CameraSelector.DEFAULT_BACK_CAMERA.filter(provider.availableCameraInfos)
        .firstOrNull()?.let { focalOf(it) } ?: 5f
    return back.mapNotNull { info ->
        focalOf(info)?.let { f -> Triple(f, Camera2Interop.getCameraId(info), info) }
    }
        .distinctBy { it.first }
        .sortedBy { it.first }
        .map { (f, id, _) ->
            val ratio = f / mainFocal
            val label = if (abs(ratio - 1f) < 0.05f) "1×" else "%.1f×".format(ratio)
            LensOption(label, f, id)
        }
}

/** Pysäytetty ruutu: näyttökuva + lukutulokset (tyhjä lista = luku epäonnistui). */
private class FrozenFrame(
    val bitmap: ImageBitmap,
    val androidBitmap: android.graphics.Bitmap,
    val detections: FrameDetections,
)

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
    /** Kasvata laskuria → kaappaa nykyinen esikatseluruutu editoriin. */
    editorCaptureRequest: Int = 0,
    onEditorCapture: (android.graphics.Bitmap) -> Unit = {},
    onResults: (List<ScanResult>) -> Unit,
    /** Näytä: kuva pysähtyi. Tyhjä lista = luku epäonnistui → "Korjaa DataMatrix" esiin. */
    onFrozenFrame: (List<ScanResult>, android.graphics.Bitmap) -> Unit = { _, _ -> },
    /** Näytä: käyttäjä kosketti jäädytettyä kuvaa — luku jatkuu, lista nollataan. */
    onResumeTap: () -> Unit = {},
    onRepairStatus: (RepairPipeline.Status) -> Unit = {},
    onRepairResult: (RepairPipeline.RepairResult) -> Unit = {},
    /** Korjaustilan kertynyt evidenssi (ehdokashaku). */
    onRepairEvidence: (SymbolInfo, Array<FloatArray>) -> Unit = { _, _ -> },
    /** Valitun linssin polttoväli; null = oletuskamera. */
    selectedLensFocal: Float? = null,
    /** Digitaalinen zoom linssin sisällä (1 = ei zoomia). */
    zoomRatio: Float = 1f,
    /** Löydetyt takalinssit UI:ta varten. */
    onLensesAvailable: (List<LensOption>) -> Unit = {},
    /** Laitteen tukema zoom-alue valitulle kameralle. */
    onZoomRange: (Float, Float) -> Unit = { _, _ -> },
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
    // Lukuikkunan takaraja: jos koodia ei löydy tämän jälkeen, pysäytetään kuva
    // ilman tuloksia ja tarjotaan manuaalista korjausta.
    val captureDeadline = remember { AtomicLong(0) }
    // Kuva-napin painallushetken ruutu: manuaalinen korjaus käyttää TÄTÄ kuvaa,
    // ei lukuikkunan lopussa näkyvää (kamera/kohde ehtii liikkua).
    val pendingCapture = remember { java.util.concurrent.atomic.AtomicReference<android.graphics.Bitmap?>(null) }

    // "Jatka" (tai Näytä pois): sulata kuva ja jatka lukemista.
    LaunchedEffect(captureRequested) {
        if (captureRequested) {
            pendingCapture.set(previewView.bitmap)
            captureDeadline.set(android.os.SystemClock.elapsedRealtime() + READ_WINDOW_MS)
        } else {
            frozen = null
            paused.set(false)
            pendingCapture.set(null)
        }
    }

    // Tilan/linssin vaihto: uusi analyyseri ja kameran bindaus valitulla linssillä.
    DisposableEffect(repairMode, showMode, repairSize, selectedLensFocal) {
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
                onEvidence = { info, e -> mainExecutor.execute { onRepairEvidence(info, e) } },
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
                                    frozen = FrozenFrame(bmp.asImageBitmap(), bmp, det)
                                    onFrozenFrame(det.codes.map { it.toScanResult() }, bmp)
                                }
                            }
                        } else {
                            onResults(det.codes.map { it.toScanResult() })
                        }
                    }
                },
                onNothing = {
                    mainExecutor.execute {
                        // Lukuikkuna umpeutui ilman osumaa: pysäytä kuva ja signaloi
                        // epäonnistuminen (tyhjä lista) → "Korjaa DataMatrix" -nappi.
                        if (showMode && captureState.value && frozen == null &&
                            android.os.SystemClock.elapsedRealtime() > captureDeadline.get()
                        ) {
                            // Käytä painallushetken kuvaa — se on se mitä käyttäjä tähtäsi.
                            val bmp = pendingCapture.get() ?: previewView.bitmap
                            if (bmp != null) {
                                paused.set(true)
                                frozen = FrozenFrame(
                                    bmp.asImageBitmap(), bmp, FrameDetections(emptyList(), 0, 0)
                                )
                                onFrozenFrame(emptyList(), bmp)
                            }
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
            // Linssit (optinen zoom): enumeroidaan ja valitaan käyttäjän linssi.
            val lenses = runCatching { enumerateLenses(provider) }.getOrDefault(emptyList())
            onLensesAvailable(lenses)
            val chosen = lenses.firstOrNull { it.focalLength == selectedLensFocal }
            val cameraSelector = chosen?.let {
                runCatching { lensSelector(it.cameraId) }.getOrNull()
            } ?: CameraSelector.DEFAULT_BACK_CAMERA
            provider.unbindAll()
            val bound = runCatching {
                provider.bindToLifecycle(activity, cameraSelector, preview, analysis)
            }.getOrElse {
                // Kaikki linssit eivät ole bindattavissa — varapolku oletuskameraan.
                provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }
            camera = bound
            bound.cameraInfo.zoomState.value?.let { onZoomRange(it.minZoomRatio, it.maxZoomRatio) }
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

    // Digitaalinen zoom linssin sisällä, rajattuna laitteen tukemaan alueeseen.
    LaunchedEffect(camera, zoomRatio) {
        val c = camera ?: return@LaunchedEffect
        val zs = c.cameraInfo.zoomState.value
        val target = zoomRatio.coerceIn(zs?.minZoomRatio ?: 1f, zs?.maxZoomRatio ?: 1f)
        c.cameraControl.setZoomRatio(target)
    }

    // "Muokkaa käsin": kaappaa nykyinen näyttökuva editoria varten.
    LaunchedEffect(editorCaptureRequest) {
        if (editorCaptureRequest > 0) {
            previewView.bitmap?.let { onEditorCapture(it) }
        }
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
            if (det.imageWidth <= 0 || det.imageHeight <= 0) return@Canvas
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
        if (frame.detections.codes.isEmpty()) {
            Text(
                "Koodia ei voitu lukea",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0xCCB71C1C), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        Text(
            if (frame.detections.codes.isEmpty()) {
                "Paina Korjaa DataMatrix tai Jatka"
            } else {
                "Jatka: paina Jatka tai kosketa kuvaa"
            },
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                .background(Color(0xCC000000), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
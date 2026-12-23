package fi.dmfixer.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fi.dmfixer.core.Symbols
import fi.dmfixer.scan.ScanResult
import fi.dmfixer.vision.GridEditorModel
import fi.dmfixer.vision.SymbolGeometry
import fi.dmfixer.vision.Warper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point as CvPoint
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Phase 5: manuaalinen moduuliruudukko-editori.
 * Ylhäällä kaapattu kuva + raahattavat kulmat, alla moduuliruudukko (napautus kiertää
 * auto -> tumma -> vaalea -> tuntematon) ja live RS-palaute joka muutoksesta.
 */
@Composable
fun EditorScreen(
    bitmap: Bitmap,
    initialSizeName: String,
    onAccept: (ScanResult) -> Unit,
    onCancel: () -> Unit,
) {
    var sizeName by remember { mutableStateOf(initialSizeName) }
    val info = Symbols.parse(sizeName) ?: Symbols.find(20, 20)!!
    val geo = SymbolGeometry.of(info)

    // Harmaakuva OpenCV:lle kerran per kaappaus.
    val gray = remember(bitmap) {
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        val g = Mat()
        Imgproc.cvtColor(rgba, g, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        g
    }
    DisposableEffect(bitmap) { onDispose { gray.release() } }

    // Kulmat kuvan pikselikoordinaateissa; null kunnes alustettu.
    var quad by remember(bitmap) { mutableStateOf<Array<Offset>?>(null) }
    var model by remember { mutableStateOf<GridEditorModel?>(null) }
    var gridEvidence by remember { mutableStateOf<Array<FloatArray>?>(null) }
    var feedback by remember { mutableStateOf<GridEditorModel.Feedback?>(null) }
    var warpOk by remember { mutableStateOf(false) }
    var editVersion by remember { mutableIntStateOf(0) }
    var imgViewSize by remember { mutableStateOf(IntSize.Zero) }
    // Kuvan zoomaus/panorointi: viewPos = bitmapPos * imgScale + imgTrans.
    var imgScale by remember { mutableStateOf(0f) }
    var imgTrans by remember { mutableStateOf(Offset.Zero) }
    val bmpImage = remember(bitmap) { bitmap.asImageBitmap() }
    // Ehdokashaku editorin evidenssistä: käytetään AINA nykyistä muokattua
    // evidenssiä (ei kertakaappausta) — muokkaukset näkyvät vertailussa koko ajan.
    var showCandidates by remember { mutableStateOf(false) }
    val liveEvidence = remember(model, editVersion) {
        model?.let { it.info to it.evidence() }
    }

    // Aloituslaatikko: keskitetty, 25 % kuvan koosta — kulmat on helppo napata
    // keskeltä näyttöä (reunoilta raahaaminen on hankalaa).
    LaunchedEffect(bitmap) {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val side = 0.25f * min(w, h)
        val qw = if (info.cols >= info.rows) side * geo.aspect else side
        val qh = if (info.rows > info.cols) side * geo.aspect else side
        val cx = w / 2
        val cy = h / 2
        quad = arrayOf(
            Offset(cx - qw / 2, cy - qh / 2), Offset(cx + qw / 2, cy - qh / 2),
            Offset(cx + qw / 2, cy + qh / 2), Offset(cx - qw / 2, cy + qh / 2),
        )
    }

    // Warp + näytteistys: viiveellä (debounce) kulmien raahauksen ja koon vaihdon jälkeen.
    LaunchedEffect(quad, sizeName) {
        val q = quad ?: return@LaunchedEffect
        delay(250)
        val result = withContext(Dispatchers.Default) {
            val cvQuad = Array(4) { CvPoint(q[it].x.toDouble(), q[it].y.toDouble()) }
            val blurs = Warper.warpedBlurs(gray, listOf(cvQuad), geo)
            geo.analyze(blurs)
        }
        warpOk = result != null
        model = GridEditorModel(info).apply {
            base = result?.evidence ?: Array(info.rows) { FloatArray(info.cols) }
        }
        editVersion++
    }

    // Live RS-palaute joka muokkauksesta (debounce).
    LaunchedEffect(editVersion) {
        val m = model ?: return@LaunchedEffect
        delay(150)
        gridEvidence = m.evidence()
        feedback = withContext(Dispatchers.Default) { m.feedback() }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // Yläpaneeli: kuva (zoomattava/panoroitava) + raahattavat kulmat.
        Box(
            Modifier.weight(1.2f).fillMaxWidth().background(Color.Black).clipToBounds()
                .onSizeChanged {
                    imgViewSize = it
                    // Alusta/rajaa muunnos Fit-tilaan koon vaihtuessa.
                    val s0 = fitScale(it, bitmap)
                    imgScale = s0
                    imgTrans = Offset(
                        (it.width - bitmap.width * s0) / 2f,
                        (it.height - bitmap.height * s0) / 2f,
                    )
                }
        ) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(bitmap) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val s = imgScale
                        if (s <= 0f) return@awaitEachGesture
                        val t = imgTrans
                        val q = quad
                        // Kulmakahva etusijalla; muuten panorointi/zoomaus.
                        val hit = q?.indices?.minByOrNull { i ->
                            val vx = q[i].x * s + t.x - down.position.x
                            val vy = q[i].y * s + t.y - down.position.y
                            vx * vx + vy * vy
                        }?.takeIf { i ->
                            val vx = q[i].x * s + t.x - down.position.x
                            val vy = q[i].y * s + t.y - down.position.y
                            vx * vx + vy * vy < 110f * 110f
                        }
                        down.consume()
                        if (hit != null) {
                            drag(down.id) { change ->
                                val delta = change.positionChange()
                                val qq = quad ?: return@drag
                                val nq = qq.copyOf()
                                nq[hit] = Offset(
                                    (qq[hit].x + delta.x / imgScale).coerceIn(0f, bitmap.width.toFloat() - 1f),
                                    (qq[hit].y + delta.y / imgScale).coerceIn(0f, bitmap.height.toFloat() - 1f),
                                )
                                quad = nq
                                change.consume()
                            }
                        } else {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.all { !it.pressed }) break
                                val zoomC = event.calculateZoom()
                                val panC = event.calculatePan()
                                if (zoomC != 1f || panC != Offset.Zero) {
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    val s0 = fitScale(imgViewSize, bitmap)
                                    val newS = (imgScale * zoomC).coerceIn(s0, s0 * 10f)
                                    val actual = newS / imgScale
                                    imgScale = newS
                                    imgTrans = clampTranslation(
                                        centroid + (imgTrans - centroid) * actual + panC,
                                        newS, imgViewSize, bitmap,
                                    )
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                }
            ) {
                val s = imgScale
                if (s <= 0f) return@Canvas
                val t = imgTrans
                drawImage(
                    image = bmpImage,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(bitmap.width, bitmap.height),
                    dstOffset = IntOffset(t.x.roundToInt(), t.y.roundToInt()),
                    dstSize = IntSize(
                        (bitmap.width * s).roundToInt().coerceAtLeast(1),
                        (bitmap.height * s).roundToInt().coerceAtLeast(1),
                    ),
                    filterQuality = FilterQuality.Medium,
                )
                val q = quad ?: return@Canvas
                fun v(o: Offset) = Offset(o.x * s + t.x, o.y * s + t.y)
                for (i in 0..3) {
                    drawLine(Color(0xFF00E676), v(q[i]), v(q[(i + 1) % 4]), strokeWidth = 4f)
                }
                for (i in 0..3) {
                    // Isot kahvat (vakiokoko näytöllä zoomista riippumatta).
                    drawCircle(Color(0xFF00E676), radius = 30f, center = v(q[i]))
                    drawCircle(Color.White, radius = 12f, center = v(q[i]))
                }
            }
            Text(
                "Nipistä = zoom · raahaa taustaa = panoroi · kulmat = siirrä",
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Color(0x99000000))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        // Kontrollit: koko, muokkausten tyhjennys, peruuta / hyväksy.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SizePicker(selected = sizeName, onSelect = { sizeName = it }, includeAuto = false)
            TextButton(
                onClick = { model?.resetOverrides(); editVersion++ },
                enabled = editVersion >= 0 && (model?.overrideCount ?: 0) > 0,
            ) { Text("Tyhjennä") }
            TextButton(onClick = onCancel) { Text("Peruuta") }
            Button(
                onClick = {
                    val r = feedback?.result ?: return@Button
                    onAccept(
                        ScanResult(
                            format = "DataMatrix (käsin)",
                            text = r.text,
                            errors = r.errors,
                            erasures = r.erasures,
                            frames = 1,
                            symbolSize = info.name,
                        )
                    )
                },
                enabled = feedback?.result != null,
            ) { Text("Hyväksy") }
        }
        // Ehdokashaku tästä ruudukosta: kulmat on kohdistettu käsin, joten
        // evidenssi on luotettava vaikka automaattinen putki epäonnistuisi.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { showCandidates = true },
                enabled = warpOk && model != null,
            ) { Text("Ehdokkaat") }
            Text(
                "Hae sisältöehdokkaat tästä kohdistetusta ruudukosta",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
        }
        if (showCandidates) {
            CandidateDialog(evidence = liveEvidence, onDismiss = { showCandidates = false })
        }

        // Alapaneeli: moduuliruudukko, napautus kiertää tilaa.
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color(0xFF455A64))
        ) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(model) {
                    detectTapGestures { pos ->
                        val m = model ?: return@detectTapGestures
                        // Koon vaihdon aikana malli on vielä vanhasta koosta — älä osu.
                        if (m.info != info) return@detectTapGestures
                        val cell = min(size.width / m.info.cols, size.height / m.info.rows)
                        if (cell <= 0f) return@detectTapGestures
                        val ox = (size.width - cell * m.info.cols) / 2f
                        val oy = (size.height - cell * m.info.rows) / 2f
                        val c = ((pos.x - ox) / cell).toInt()
                        val r = ((pos.y - oy) / cell).toInt()
                        if (r in 0 until m.info.rows && c in 0 until m.info.cols) {
                            m.cycle(r, c)
                            editVersion++
                        }
                    }
                }
            ) {
                val e = gridEvidence ?: return@Canvas
                val m = model ?: return@Canvas
                // Koon vaihto: evidenssi on hetken vanhasta koosta. Piirrä aina
                // mallin OMILLA mitoilla äläkä uuden koon mitoilla (OOB-kaatuminen).
                if (m.info != info || e.size != m.info.rows) return@Canvas
                val rows = m.info.rows
                val cols = m.info.cols
                val cell = min(size.width / cols, size.height / rows)
                val ox = (size.width - cell * cols) / 2f
                val oy = (size.height - cell * rows) / 2f
                for (r in 0 until rows) for (c in 0 until cols) {
                    val v = e[r][c]
                    val tl = Offset(ox + c * cell, oy + r * cell)
                    val sz = Size(cell, cell)
                    val base = if (v > 0f) Color.Black else Color.White
                    drawRect(base.copy(alpha = abs(v).coerceIn(0.12f, 1f)), topLeft = tl, size = sz)
                    when (m.moduleAt(r, c)) {
                        GridEditorModel.Module.DARK, GridEditorModel.Module.LIGHT ->
                            drawRect(Color(0xFFFF9800), topLeft = tl, size = sz, style = Stroke(2f))
                        GridEditorModel.Module.UNKNOWN ->
                            drawRect(Color(0xFFFFEB3B), topLeft = tl, size = sz, style = Stroke(2f))
                        GridEditorModel.Module.AUTO -> Unit
                    }
                }
            }
        }

        // Live-palaute.
        val f = feedback
        val res = f?.result
        Surface(
            color = if (res != null) Color(0xFF1B5E20) else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    res != null -> "✓ ${res.text} · ${res.errors} virhettä · ${res.erasures} poistoa"
                    !warpOk -> "Koodia ei näy alueella — siirrä kulmia koodin päälle"
                    f != null -> "Ei dekoodaudu · ${f.badBlocks}/${f.blocks} lohkoa virheellisiä · ${f.uncertain} epävarmaa koodisanaa"
                    else -> "Lasketaan…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (res != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** ContentScale.Fit-kerroin: bitmap -> näkymä. */
private fun fitScale(view: IntSize, bitmap: Bitmap): Float =
    if (view.width == 0 || view.height == 0) 0f
    else min(view.width.toFloat() / bitmap.width, view.height.toFloat() / bitmap.height)

/** Pidä kuva näkymän sisällä: isot zoomit reunoihin asti, pienet keskitettynä. */
private fun clampTranslation(t: Offset, s: Float, view: IntSize, bitmap: Bitmap): Offset {
    val w = bitmap.width * s
    val h = bitmap.height * s
    val tx = if (w <= view.width) (view.width - w) / 2f else t.x.coerceIn(view.width - w, 0f)
    val ty = if (h <= view.height) (view.height - h) / 2f else t.y.coerceIn(view.height - h, 0f)
    return Offset(tx, ty)
}
package fi.dmfixer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fi.dmfixer.scan.ScanResult

private const val MAX_HISTORY = 50
private const val DEDUP_MILLIS = 1500L

/** Pääruutu: kamera ylhäällä, tulokset alla. */
@Composable
fun ScannerScreen(activity: ComponentActivity, openCvReady: Boolean = true) {
    val history = remember { mutableStateListOf<ScanResult>() }
    var torchOn by remember { mutableStateOf(false) }
    // Käsin-editori — kaapattu kuva; ei-null = editori näkyvissä.
    var editorBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editorCapture by remember { mutableIntStateOf(0) }
    var showOn by remember { mutableStateOf(false) }
    // Näytä: "Kuva" painettu (odottaa koodia tai kuva on pysäytetty) vs. live-odotus.
    var capturing by remember { mutableStateOf(false) }
    var frozenActive by remember { mutableStateOf(false) }
    // Luku epäonnistui Näytä-tilassa: "Korjaa DataMatrix" tulee näkyviin.
    var captureFailed by remember { mutableStateOf(false) }
    var frozenBitmap by remember { mutableStateOf<Bitmap?>(null) }
    // Optinen linssinvalinta + digitaalinen zoom.
    var lenses by remember { mutableStateOf<List<LensOption>>(emptyList()) }
    var selectedLens by remember { mutableStateOf<Float?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var zoomRange by remember { mutableStateOf(1f to 1f) }

    fun addResults(results: List<ScanResult>) {
        for (r in results) {
            val last = history.firstOrNull()
            // Älä lisää samaa koodia uudelleen heti perään (kamera näkee saman koodin monta kertaa)
            if (last != null && last.text == r.text && r.timeMillis - last.timeMillis < DEDUP_MILLIS) {
                history[0] = last.copy(timeMillis = r.timeMillis)
            } else {
                history.add(0, r)
                if (history.size > MAX_HISTORY) history.removeAt(history.lastIndex)
            }
        }
    }

    MaterialTheme {
        val eb = editorBitmap
        if (eb != null) {
            // Phase 5: manuaalinen ruudukko-editori (kamera vapautuu poistuessa kuvasta).
            EditorScreen(
                bitmap = eb,
                initialSizeName = "20x20",
                onAccept = {
                    addResults(listOf(it))
                    editorBitmap = null
                },
                onCancel = { editorBitmap = null },
            )
            return@MaterialTheme
        }
        // safeDrawing: sisältö pysyy status- ja navigointipalkkien ulkopuolella (edge-to-edge).
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).clipToBounds()) {
                CameraPreview(
                    activity = activity,
                    torchOn = torchOn,
                    repairMode = false,
                    showMode = showOn,
                    captureRequested = capturing && showOn,
                    editorCaptureRequest = editorCapture,
                    onEditorCapture = { editorBitmap = it },
                    selectedLensFocal = selectedLens,
                    zoomRatio = zoomRatio,
                    onLensesAvailable = { lenses = it },
                    onZoomRange = { mn, mx -> zoomRange = mn to mx },
                    onResults = { addResults(it) },
                    // Näytä: lista näyttää vain pysäytetyn ruudun koodit. Tyhjä lista =
                    // luku epäonnistui → "Korjaa DataMatrix" -nappi näkyviin.
                    onFrozenFrame = { codes, bmp ->
                        history.clear()
                        history.addAll(codes)
                        frozenActive = true
                        frozenBitmap = bmp
                        captureFailed = codes.isEmpty()
                    },
                    onResumeTap = {
                        capturing = false
                        frozenActive = false
                        captureFailed = false
                        frozenBitmap = null
                        history.clear()
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = torchOn, onCheckedChange = { torchOn = it })
                    Text("  Valo", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(12.dp))
                    // Näytä: live-kuva, "Kuva" pysäyttää ja merkitsee koodit.
                    Switch(
                        checked = showOn,
                        onCheckedChange = {
                            showOn = it
                            capturing = false
                            frozenActive = false
                            captureFailed = false
                            frozenBitmap = null
                            if (it) history.clear()   // aloita puhtaalta pöydältä
                        },
                    )
                    Text("  Näytä", style = MaterialTheme.typography.bodyMedium)
                }
                // Tyhjennä löydetyt koodit listasta.
                TextButton(
                    onClick = { history.clear() },
                    enabled = history.isNotEmpty(),
                ) { Text("Tyhjennä") }
            }
            // Linssinvalinta (optinen) + digitaalinen zoom.
            if (lenses.size > 1 || zoomRange.second > zoomRange.first) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (l in lenses) {
                        FilterChip(
                            selected = selectedLens == l.focalLength ||
                                (selectedLens == null && l.label == "1×"),
                            onClick = {
                                selectedLens = l.focalLength
                                zoomRatio = 1f
                            },
                            label = { Text(l.label) },
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    if (zoomRange.second > zoomRange.first) {
                        Slider(
                            value = zoomRatio.coerceIn(zoomRange.first, zoomRange.second),
                            onValueChange = { zoomRatio = it },
                            valueRange = zoomRange.first..zoomRange.second,
                            modifier = Modifier.weight(1f),
                        )
                        Text("%.1f×".format(zoomRatio), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (showOn) {
                // Kuva/Jatka + "Korjaa DataMatrix" vasta kun luku epäonnistui.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (capturing) {
                                // Jatka: live-kuva takaisin, lista nollataan.
                                capturing = false
                                frozenActive = false
                                captureFailed = false
                                frozenBitmap = null
                                history.clear()
                            } else {
                                // Kuva: pysäytetään seuraavaan ruutuun jossa koodeja;
                                // jos luku ei onnistu lukuikkunassa, tarjotaan korjausta.
                                capturing = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (capturing) "Jatka" else "Kuva") }
                    if (captureFailed && frozenActive) {
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = {
                                frozenBitmap?.let { editorBitmap = it }
                                showOn = false
                                capturing = false
                                frozenActive = false
                                captureFailed = false
                                frozenBitmap = null
                                history.clear()
                            },
                            enabled = openCvReady,
                            modifier = Modifier.weight(1.4f),
                        ) { Text("Korjaa DataMatrix") }
                    } else if (capturing && !frozenActive) {
                        Spacer(Modifier.width(12.dp))
                        Text("Etsitään koodeja…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            ResultList(history, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun ResultList(history: List<ScanResult>, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (history.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("Osoita kameralla QR-, viivakoodia tai DataMatrixia", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LazyColumn(
        modifier.padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(history) { r ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        // Kellonaika + koodityyppi + sisällön tyyppi.
                        val time = DateFormat.format("HH:mm:ss", r.timeMillis).toString()
                        Text(
                            buildString {
                                append(time)
                                append(" · ")
                                append(r.format)
                                r.valueType?.let { append(" · "); append(it) }
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(r.text, style = MaterialTheme.typography.bodyLarge)
                        // Lisätiedot: merkkimäärä, symbolikoko, alue pikseleinä, korjaustilastot.
                        val meta = buildList {
                            add("${r.text.length} merkkiä")
                            r.symbolSize?.let { add("symboli $it") }
                            if (r.boxWidth > 0) add("${r.boxWidth}×${r.boxHeight} px")
                            if (r.repaired) add("korjattu: ${r.errors} virhettä/poistoa · ${r.frames} ruutua")
                        }
                        Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { copyToClipboard(context, r.text) }) { Text("Kopioi") }
                }
            }
        }
    }
}

internal fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Koodi", text))
}

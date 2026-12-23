package fi.dmfixer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fi.dmfixer.core.Symbols
import fi.dmfixer.scan.ScanResult
import fi.dmfixer.vision.RepairPipeline

private const val MAX_HISTORY = 50
private const val DEDUP_MILLIS = 1500L

/** Pääruutu: kamera ylhäällä, tulokset alla. */
@Composable
fun ScannerScreen(activity: ComponentActivity, openCvReady: Boolean = true) {
    val history = remember { mutableStateListOf<ScanResult>() }
    var torchOn by remember { mutableStateOf(false) }
    var repairMode by remember { mutableStateOf(false) }
    var repairStatus by remember { mutableStateOf<RepairPipeline.Status?>(null) }
    // Korjaustilan symbolikoko: "Auto" tai käsin valittu (esim. "20x20").
    var repairSizeName by remember { mutableStateOf("Auto") }
    var showOn by remember { mutableStateOf(false) }
    // Näytä: "Kuva" painettu (odottaa koodia tai kuva on pysäytetty) vs. live-odotus.
    var capturing by remember { mutableStateOf(false) }
    var frozenActive by remember { mutableStateOf(false) }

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
        // safeDrawing: sisältö pysyy status- ja navigointipalkkien ulkopuolella (edge-to-edge).
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).clipToBounds()) {
                CameraPreview(
                    activity = activity,
                    torchOn = torchOn,
                    repairMode = repairMode,
                    showMode = showOn && !repairMode,
                    captureRequested = capturing && showOn && !repairMode,
                    repairSize = Symbols.parse(repairSizeName),
                    onResults = { addResults(it) },
                    // Näytä: lista näyttää vain pysäytetyn ruudun koodit; kosketus = "Jatka".
                    onFrozenFrame = { codes ->
                        history.clear()
                        history.addAll(codes)
                        frozenActive = true
                    },
                    onResumeTap = {
                        capturing = false
                        frozenActive = false
                        history.clear()
                    },
                    onRepairStatus = { repairStatus = it },
                    onRepairResult = { r ->
                        addResults(
                            listOf(
                                ScanResult(
                                    format = "DataMatrix (korjattu)",
                                    text = r.decode.text,
                                    errors = r.decode.errors,
                                    erasures = r.decode.erasures,
                                    frames = r.frames,
                                    symbolSize = r.decode.symbol.name,
                                )
                            )
                        )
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
                            if (it) history.clear()   // aloita puhtaalta pöydältä
                        },
                        enabled = !repairMode,
                    )
                    Text("  Näytä", style = MaterialTheme.typography.bodyMedium)
                }
                Button(
                    onClick = {
                        repairMode = !repairMode
                        repairStatus = null
                        capturing = false
                        frozenActive = false
                    },
                    enabled = openCvReady,
                ) { Text(if (repairMode) "Normaali luku" else "Korjaa DataMatrix") }
            }
            if (showOn && !repairMode) {
                // Kuva/Jatka: pysäytä lukuun tai jatka live-kuvaa.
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
                                history.clear()
                            } else {
                                // Kuva: pysäytetään seuraavaan ruutuun jossa koodeja.
                                capturing = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (capturing) "Jatka" else "Kuva") }
                    if (capturing && !frozenActive) {
                        Spacer(Modifier.width(12.dp))
                        Text("Etsitään koodeja…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (repairMode) {
                val s = repairStatus
                // Symbolikoon valinta (auto-haku ei aina onnistu) + tilatieto.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SizePicker(selected = repairSizeName, onSelect = { repairSizeName = it })
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (s?.sizeName != null) {
                            "Koko ${s.sizeName} · d′ ${"%.1f".format(s.dp)} · ${s.frames} ruutua"
                        } else {
                            "Etsitään… (${s?.processedFrames ?: 0} ruutua käsitelty)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        modifier = Modifier.weight(1f),
                    )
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

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Koodi", text))
}

/** Korjaustilan symbolikoon valinta: Auto tai jokin tunnetuista ECC 200 -ko'oista. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SizePicker(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Koko") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).width(150.dp),
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Auto") },
                onClick = { onSelect("Auto"); expanded = false },
            )
            for (s in Symbols.all) {
                DropdownMenuItem(
                    text = { Text(s.name) },
                    onClick = { onSelect(s.name); expanded = false },
                )
            }
        }
    }
}

package fi.dmfixer.ui

import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.SymbolInfo
import fi.dmfixer.scan.ResultExport
import fi.dmfixer.vision.CandidateSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Ehdokashaku (Phase 4): sisällön pituus, merkistö ja tunnetut alkumerkit ->
 * kaikki vaihtoehdot (max 1 000 000, virtaava haku edistymisellä ja keskeytyksellä)
 * verrataan kertyneeseen evidenssiin -> parhaat %-listana.
 * Tulosrivin napautus avaa päällekkäisvertailun (vihreä = sama, punainen = ero).
 */
@Composable
fun CandidateDialog(
    evidence: Pair<SymbolInfo, Array<FloatArray>>?,
    onDismiss: () -> Unit,
) {
    var prefix by remember { mutableStateOf("") }
    var lengthText by remember { mutableStateOf("8") }
    var digits by remember { mutableStateOf(true) }
    var upper by remember { mutableStateOf(false) }
    var lower by remember { mutableStateOf(false) }
    var special by remember { mutableStateOf(false) }
    // Käyttäjän valitsemat erikoismerkit; oletuksena kaikki tuetut.
    var specialChars by remember { mutableStateOf(CandidateSearch.SPECIAL) }
    var showSpecialDialog by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var matches by remember { mutableStateOf<List<CandidateSearch.Match>>(emptyList()) }
    var compareTarget by remember { mutableStateOf<CandidateSearch.Match?>(null) }
    // Haussa käytetyt asetukset CSV:n otsikkoon (snapshot hakuhetkellä).
    var searchParams by remember { mutableStateOf<SearchParams?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun currentCsv(): String? {
        val p = searchParams ?: return null
        val ev = evidence ?: return null
        val q = "%.0f".format(CandidateSearch.evidenceQuality(ev.second, ev.first) * 100)
        return ResultExport.buildCsv(
            p.prefix, p.length, p.desc, p.charset, p.specialChars,
            ev.first.name, q, p.total, matches,
        )
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val csv = currentCsv()
        if (uri != null && csv != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) }
            }.onSuccess { status = "Tallennettu ✓" }
                .onFailure { status = "Tallennus epäonnistui: ${it.message}" }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Sulje") } },
        title = { Text("Ehdokashaku") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (evidence != null) {
                        // Esikatselu siitä mitä putki näkee: jos tämä ei näytä koodilta,
                        // koko/kohdistus on väärä — käytä "Muokkaa käsin" -editoria.
                        val ev = evidence.second
                        val info = evidence.first
                        Canvas(Modifier.size(96.dp).padding(end = 8.dp)) {
                            val cell = minOf(size.width / info.cols, size.height / info.rows)
                            val ox = (size.width - cell * info.cols) / 2f
                            val oy = (size.height - cell * info.rows) / 2f
                            drawRect(Color(0xFF607D8B), topLeft = Offset.Zero, size = size)
                            for (r in 0 until info.rows) for (c in 0 until info.cols) {
                                val v = ev[r][c].coerceIn(-1f, 1f)
                                val col = if (v > 0f) Color.Black else Color.White
                                drawRect(
                                    col.copy(alpha = abs(v).coerceIn(0.1f, 1f)),
                                    topLeft = Offset(ox + c * cell, oy + r * cell),
                                    size = Size(cell, cell),
                                )
                            }
                        }
                    }
                    Text(
                        if (evidence != null) {
                            val q = CandidateSearch.evidenceQuality(evidence.second, evidence.first)
                            val pct = "%.0f".format(q * 100)
                            if (q < 0.4f) {
                                "Kohde: ${evidence.first.name} · luottamus $pct % — heikko! " +
                                    "Tarkista esikatselu: jos ei näytä koodilta, käytä Muokkaa käsin."
                            } else {
                                "Kohde: ${evidence.first.name} · luottamus $pct %. " +
                                    "Esikatselu vasemmalla: näin putki näkee koodin."
                            }
                        } else {
                            "Ei evidenssiä — osoita kameralla koodiin ensin"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("Tunnetut alkumerkit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = lengthText,
                    onValueChange = { lengthText = it.filter(Char::isDigit) },
                    label = { Text("Pituus (merkkiä)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = digits, onCheckedChange = { digits = it })
                    Text("Numerot", style = MaterialTheme.typography.bodyMedium)
                    Checkbox(checked = upper, onCheckedChange = { upper = it })
                    Text("A–Z", style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = lower, onCheckedChange = { lower = it })
                    Text("a–z", style = MaterialTheme.typography.bodyMedium)
                    Checkbox(
                        checked = special,
                        onCheckedChange = {
                            special = it
                            if (it) showSpecialDialog = true   // valitse käytettävät merkit
                        },
                    )
                    Text("Erikoismerkit", style = MaterialTheme.typography.bodyMedium)
                    if (special) {
                        TextButton(onClick = { showSpecialDialog = true }) { Text("Muokkaa") }
                    }
                }
                Button(
                    onClick = {
                        if (searching) {
                            cancelled = true
                            return@Button
                        }
                        val length = lengthText.toIntOrNull()
                        if (length == null || length <= 0) {
                            status = "Anna kelvollinen pituus"
                            return@Button
                        }
                        if (prefix.length > length) {
                            status = "Alkumerkkejä on ${prefix.length} kpl mutta pituus on $length — " +
                                "alkumerkkien määrä ei voi olla suurempi kuin pituus"
                            return@Button
                        }
                        val cs = CandidateSearch.charset(digits, upper, lower, special, specialChars)
                        if (cs.isEmpty() && prefix.length < length) {
                            status = "Valitse vähintään yksi merkistö vapaille merkeille"
                            return@Button
                        }
                        val total = CandidateSearch.count(prefix, length, cs)
                        if (total == null) {
                            status = "Liikaa vaihtoehtoja (yli ${CandidateSearch.MAX_CANDIDATES}) — " +
                                "tarkenna alkumerkkejä tai merkistöä"
                            return@Button
                        }
                        val ev = evidence ?: return@Button
                        searching = true
                        cancelled = false
                        matches = emptyList()
                        searchParams = SearchParams(
                            prefix, length,
                            buildList {
                                if (digits) add("numerot")
                                if (upper) add("A-Z")
                                if (lower) add("a-z")
                                if (special) add("erikoismerkit")
                            }.joinToString(", "),
                            cs,
                            if (special) specialChars else null,
                            total,
                        )
                        status = "Verrataan 0 / $total (0 %)…"
                        scope.launch {
                            val res = withContext(Dispatchers.Default) {
                                CandidateSearch.rankStreaming(
                                    prefix, length, cs, ev.second, ev.first,
                                    onProgress = { done, t ->
                                        status = "Verrataan $done / $t (${100 * done / t} %)…"
                                    },
                                    isCancelled = { cancelled },
                                )
                            }
                            matches = res
                            searching = false
                            status = if (cancelled) {
                                "Keskeytetty — parhaat tähän asti (napautus = vertailu):"
                            } else {
                                "$total ehdokasta — parhaat (napautus = vertailu):"
                            }
                        }
                    },
                    enabled = evidence != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text(if (searching) "Peruuta haku" else "Hae") }
                status?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp))
                }
                LazyColumn(Modifier.heightIn(max = 240.dp).padding(top = 4.dp)) {
                    items(matches) { m ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { compareTarget = m }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(m.text, style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f))
                            Text(
                                "${"%.1f".format(m.similarity * 100)} %",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                // Vienti: tallenna käyttäjän valitsemaan paikkaan tai jaa liitteinä.
                if (matches.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Button(
                            onClick = {
                                val stamp = DateFormat.format("yyyyMMdd_HHmmss", System.currentTimeMillis())
                                saveLauncher.launch("ehdokkaat_$stamp.csv")
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Tallenna CSV") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val csv = currentCsv() ?: return@Button
                                val ev = evidence ?: return@Button
                                runCatching {
                                    ResultExport.shareResults(
                                        context, csv, ev.second, matches.first(), ev.first,
                                    )
                                }.onFailure { status = "Jako epäonnistui: ${it.message}" }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Jaa") }
                    }
                }
            }
        },
    )

    val target = compareTarget
    if (target != null && evidence != null) {
        CompareDialog(
            match = target,
            evidence = evidence.second,
            info = evidence.first,
            onDismiss = { compareTarget = null },
        )
    }

    if (showSpecialDialog) {
        var edited by remember { mutableStateOf(specialChars) }
        AlertDialog(
            onDismissRequest = { showSpecialDialog = false },
            confirmButton = {
                TextButton(onClick = {
                    val filtered = edited.toList().distinct()
                        .filter { it in CandidateSearch.SPECIAL }.joinToString("")
                    specialChars = filtered
                    if (filtered.isEmpty()) special = false
                    showSpecialDialog = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showSpecialDialog = false }) { Text("Peruuta") }
            },
            title = { Text("Käytettävät erikoismerkit") },
            text = {
                Column {
                    Text(
                        "Poista merkit joita koodissa ei voi olla. " +
                            "Välilyönti on mukana oletuksena.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = edited,
                        onValueChange = { edited = it },
                        label = { Text("Merkit") },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            },
        )
    }
}

/** Haussa käytetyt asetukset CSV:n otsikkoon. */
private data class SearchParams(
    val prefix: String,
    val length: Int,
    val desc: String,
    val charset: String,
    val specialChars: String?,
    val total: Long,
)

/**
 * Päällekkäisvertailu: putken näkemä evidenssi vs ehdokkaan enkoodattu kuvio.
 * Vihreä = sama moduuli, punainen = ero, harmaa = epävarma. Napautus näyttää
 * pelkän putken näkemän kuvion; uusi napautus palauttaa värit.
 */
@Composable
private fun CompareDialog(
    match: CandidateSearch.Match,
    evidence: Array<FloatArray>,
    info: SymbolInfo,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val modules = remember(match.text, info) { Ecc200Encoder.encode(match.text, info.rows, info.cols) }
    var showColors by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { copyToClipboard(context, match.text) }) { Text("Kopioi") }
            TextButton(onClick = onDismiss) { Text("Sulje") }
        },
        title = { Text("${match.text} · ${"%.1f".format(match.similarity * 100)} %") },
        text = {
            Column {
                // Kiinteä 2 riviä: dialogin korkeus ei elä tilaa vaihdettaessa.
                Text(
                    if (showColors) {
                        "Vihreä = sama · punainen = ero · harmaa = epävarma\n" +
                            "Napauta kuvaa: Alkuperäinen"
                    } else {
                        "Alkuperäinen (tummuus = luottamus)\n" +
                            "Napauta kuvaa: Värit"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    minLines = 2,
                    maxLines = 2,
                )
                Canvas(
                    Modifier.fillMaxWidth().aspectRatio(1f).padding(top = 8.dp)
                        .pointerInput(Unit) { detectTapGestures { showColors = !showColors } }
                ) {
                    val cell = minOf(size.width / info.cols, size.height / info.rows)
                    val ox = (size.width - cell * info.cols) / 2f
                    val oy = (size.height - cell * info.rows) / 2f
                    drawRect(Color(0xFF263238), topLeft = Offset.Zero, size = size)
                    for (r in 0 until info.rows) for (c in 0 until info.cols) {
                        val v = evidence[r][c].coerceIn(-1f, 1f)
                        val tl = Offset(ox + c * cell, oy + r * cell)
                        val sz = Size(cell, cell)
                        if (showColors && modules != null) {
                            val same = (v > 0f) == modules[r][c]
                            val col = when {
                                abs(v) < 0.1f -> Color(0xFF9E9E9E)
                                same -> Color(0xFF2E7D32)
                                else -> Color(0xFFC62828)
                            }
                            drawRect(col, topLeft = tl, size = sz)
                        } else {
                            val col = if (v > 0f) Color.Black else Color.White
                            drawRect(col.copy(alpha = abs(v).coerceIn(0.1f, 1f)), topLeft = tl, size = sz)
                        }
                    }
                }
            }
        },
    )
}
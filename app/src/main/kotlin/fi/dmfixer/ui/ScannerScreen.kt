package fi.dmfixer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import fi.dmfixer.scan.ScanResult

private const val MAX_HISTORY = 50
private const val DEDUP_MILLIS = 1500L

/** Pääruutu: kamera ylhäällä, tulokset alla. */
@Composable
fun ScannerScreen(activity: ComponentActivity) {
    val history = remember { mutableStateListOf<ScanResult>() }
    var torchOn by remember { mutableStateOf(false) }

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
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CameraPreview(
                    activity = activity,
                    torchOn = torchOn,
                    onResults = { addResults(it) },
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
                }
                // Vaihe 3: viallisen DataMatrixin korjaus
                Button(onClick = { }, enabled = false) { Text("Korjaa DataMatrix (tulossa)") }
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
    LazyColumn(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(history) { r ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.format, style = MaterialTheme.typography.labelMedium)
                        Text(r.text, style = MaterialTheme.typography.bodyLarge)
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

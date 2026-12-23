package fi.dmfixer.scan

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.format.DateFormat
import androidx.core.content.FileProvider
import fi.dmfixer.core.Ecc200Encoder
import fi.dmfixer.core.SymbolInfo
import fi.dmfixer.vision.CandidateSearch
import java.io.File

/** Ehdokashaun tulosten vienti: CSV (asetuksineen) + kuvioiden PNG-renderöinti ja jako. */
object ResultExport {

    /**
     * CSV jonka alussa on hakuasetukset kommenttiriveinä. Puolipiste-erotin ja
     * desimaalipilkku (fi-Excel), UTF-8 BOM jotta ääkköset aukeavat oikein.
     */
    fun buildCsv(
        prefix: String,
        length: Int,
        charsetDesc: String,
        charset: String,
        specialChars: String?,
        symbolSize: String,
        qualityPct: String,
        total: Long,
        matches: List<CandidateSearch.Match>,
    ): String = buildString {
        append('\uFEFF')
        append("# DataMatrix-ehdokashaku\n")
        append("# Aika: ${DateFormat.format("yyyy-MM-dd HH:mm:ss", System.currentTimeMillis())}\n")
        append("# Alkumerkit: $prefix\n")
        append("# Pituus: $length\n")
        append("# Merkisto: $charsetDesc\n")
        append("# Merkit: $charset\n")
        if (specialChars != null) append("# Erikoismerkit: $specialChars\n")
        append("# Symbolikoko: $symbolSize\n")
        append("# Evidenssin luottamus: $qualityPct %\n")
        append("# Ehdokkaita verrattu: $total\n")
        append("sijoitus;sisalto;samankaltaisuus_%\n")
        matches.forEachIndexed { i, m ->
            val text = if (m.text.contains(';') || m.text.contains('"')) {
                "\"" + m.text.replace("\"", "\"\"") + "\""
            } else m.text
            append("${i + 1};$text;${"%.1f".format(m.similarity * 100).replace('.', ',')}\n")
        }
    }

    /**
     * Moduulikuvion renderöinti PNG-bitmapiksi: arvo > 0 = tumma, < 0 = vaalea,
     * 0 = harmaa; tummuus = luottamus. Valkoinen reunus.
     */
    fun renderPattern(values: Array<FloatArray>, px: Int = 12, margin: Int = 2): Bitmap {
        val rows = values.size
        val cols = values[0].size
        val w = (cols + 2 * margin) * px
        val h = (rows + 2 * margin) * px
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint()
        for (r in 0 until rows) for (c in 0 until cols) {
            val v = values[r][c].coerceIn(-1f, 1f)
            val g = ((1f - v) / 2f * 255f).toInt().coerceIn(0, 255)
            paint.color = Color.rgb(g, g, g)
            val x = ((c + margin) * px).toFloat()
            val y = ((r + margin) * px).toFloat()
            canvas.drawRect(x, y, x + px, y + px, paint)
        }
        return bmp
    }

    /** Ehdokkaan enkoodattu kuvio ±1-arvoiksi renderöintiä varten. */
    fun candidateValues(text: String, info: SymbolInfo): Array<FloatArray>? =
        Ecc200Encoder.encode(text, info.rows, info.cols)?.let { m ->
            Array(info.rows) { r -> FloatArray(info.cols) { c -> if (m[r][c]) 1f else -1f } }
        }

    /**
     * Jaa CSV + korjattu kuvio + parhaan ehdokkaan kuvio sähköpostin liitteinä
     * (ACTION_SEND_MULTIPLE, FileProvider-URIt cachesta).
     */
    fun shareResults(
        context: Context,
        csv: String,
        evidence: Array<FloatArray>,
        best: CandidateSearch.Match,
        info: SymbolInfo,
    ) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val csvFile = File(dir, "ehdokkaat.csv").apply { writeText(csv) }
        val evidenceFile = File(dir, "datamatrix_korjattu.png")
        renderPattern(evidence).compress(Bitmap.CompressFormat.PNG, 100, evidenceFile.outputStream())
        val bestValues = candidateValues(best.text, info)
        val files = ArrayList<File>().apply {
            add(csvFile)
            add(evidenceFile)
            if (bestValues != null) {
                add(File(dir, "ehdokas_paras.png").also {
                    renderPattern(bestValues).compress(Bitmap.CompressFormat.PNG, 100, it.outputStream())
                })
            }
        }
        val uris = ArrayList(files.map {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
        })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "DataMatrix-ehdokashaku: ${best.text}")
            putExtra(
                Intent.EXTRA_TEXT,
                "Paras ehdokas: ${best.text} (${"%.1f".format(best.similarity * 100)} %)\n" +
                    "Liitteinä: CSV hakuasetuksineen, korjattu DataMatrix-kuvio ja parhaan ehdokkaan kuvio.",
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Jaa tulokset"))
    }
}
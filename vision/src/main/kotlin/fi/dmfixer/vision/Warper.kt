package fi.dmfixer.vision

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.geometry.Geometry as CvGeometry
import org.opencv.imgproc.Imgproc

/**
 * Perspektiivikorjaus + moduulinäytteistyksen esitasoitus (Python Geometry.warps / _blurs).
 * Tuottaa SymbolGeometrylle syötekuvat: K px/moduuli, boxFilter-tasattu, 0..255.
 */
object Warper {

    fun warpedBlurs(gray: Mat, quads: List<Quad>, geo: SymbolGeometry): List<FloatArray> {
        val w = geo.width
        val h = geo.height
        val out = ArrayList<FloatArray>()
        val dst = MatOfPoint2f(
            Point(0.0, 0.0), Point(w.toDouble(), 0.0),
            Point(w.toDouble(), h.toDouble()), Point(0.0, h.toDouble()),
        )
        val boxSize = Size((SymbolGeometry.K / 2 + 1).toDouble(), (SymbolGeometry.K / 2 + 1).toDouble())
        for (quad in quads) {
            // Suorakulmiolle myös siirretty kulmajärjestys (numpy roll(pts, -1)).
            val variants = if (geo.info.isSquare) listOf(quad)
            else listOf(quad, arrayOf(quad[1], quad[2], quad[3], quad[0]))
            for (v in variants) {
                val src = MatOfPoint2f(*v)
                val m = CvGeometry.getPerspectiveTransform(src, dst)
                src.release()
                val warped = Mat()
                Imgproc.warpPerspective(
                    gray, warped, m, Size(w.toDouble(), h.toDouble()),
                    Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE,
                )
                m.release()
                val blurred = Mat()
                Imgproc.boxFilter(warped, blurred, -1, boxSize)
                warped.release()
                val bytes = ByteArray(w * h)
                blurred.get(0, 0, bytes)
                blurred.release()
                out.add(FloatArray(bytes.size) { (bytes[it].toInt() and 0xFF).toFloat() })
            }
        }
        dst.release()
        return out
    }
}
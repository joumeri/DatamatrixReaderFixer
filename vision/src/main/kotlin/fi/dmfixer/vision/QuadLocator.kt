package fi.dmfixer.vision

import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.geometry.Geometry as CvGeometry
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Koodin nelikulmio: kulmat järjestyksessä TL, TR, BR, BL (Python order_corners). */
typealias Quad = Array<Point>

/**
 * Etsii koodin nelikulmioehdokkaat harmaakuvasta.
 * Porttaus Python-viitteen locate_quads / refine_quad / order_corners -funktioista.
 */
object QuadLocator {

    fun locate(gray: Mat, aspectTarget: Float = 1f, maxQuads: Int = 3): List<Quad> {
        var scale = 1.0
        var work = gray
        var workOwned = false
        val longest = max(gray.rows(), gray.cols())
        if (longest > 2000) {
            scale = 2000.0 / longest
            work = Mat()
            Imgproc.resize(gray, work, Size(), scale, scale, Imgproc.INTER_AREA)
            workOwned = true
        }
        try {
            val blur = Mat()
            Imgproc.GaussianBlur(work, blur, Size(3.0, 3.0), 0.0)
            val h = work.rows()
            val w = work.cols()
            val bs = max(15, (min(h, w) / 8) or 1)

            val binaries = ArrayList<Mat>(4)
            for (polarity in intArrayOf(Imgproc.THRESH_BINARY, Imgproc.THRESH_BINARY_INV)) {
                val adaptive = Mat()
                Imgproc.adaptiveThreshold(
                    blur, adaptive, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, polarity, bs, 6.0
                )
                binaries.add(adaptive)
                val otsu = Mat()
                Imgproc.threshold(blur, otsu, 0.0, 255.0, polarity + Imgproc.THRESH_OTSU)
                binaries.add(otsu)
            }
            blur.release()

            class Cand(val area: Double, val box: Quad, val contour: MatOfPoint)

            val cands = ArrayList<Cand>()
            for (th in binaries) {
                for (ks in intArrayOf(3, 7, 13)) {
                    val kernel = Imgproc.getStructuringElement(
                        Imgproc.MORPH_RECT, Size(ks.toDouble(), ks.toDouble())
                    )
                    val closed = Mat()
                    Imgproc.morphologyEx(th, closed, Imgproc.MORPH_CLOSE, kernel)
                    kernel.release()
                    val contours = ArrayList<MatOfPoint>()
                    val hierarchy = Mat()
                    Imgproc.findContours(closed, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
                    hierarchy.release()
                    closed.release()
                    for (c in contours) {
                        val area = CvGeometry.contourArea(c)
                        if (area < 300 || area > 0.8 * h * w) continue
                        val c2f = MatOfPoint2f(*c.toArray())
                        val rect = CvGeometry.minAreaRect(c2f)
                        c2f.release()
                        val rw = rect.size.width
                        val rh = rect.size.height
                        if (min(rw, rh) < 1) continue
                        val ratio = max(rw, rh) / min(rw, rh)
                        if (!(aspectTarget / 1.5 < ratio && ratio < aspectTarget * 1.5)) continue
                        if (area / (rw * rh) < 0.5) continue
                        val box = Array(4) { Point() }
                        rect.points(box)
                        cands.add(Cand(area, box, c))
                    }
                }
            }
            binaries.forEach(Mat::release)

            cands.sortByDescending { it.area }
            val out = ArrayList<Quad>()
            for (cand in cands) {
                val q = orderCorners(refineQuad(cand.contour, orderCorners(cand.box)))
                val qArea = CvGeometry.contourArea(MatOfPoint2f(*q))
                val tol = 0.03 * sqrt(abs(qArea) + 1)
                if (out.all { o -> meanCornerDist(q, o) > tol }) out.add(q)
                if (out.size >= maxQuads) break
            }
            return out.map { q -> Array(4) { Point(q[it].x / scale, q[it].y / scale) } }
        } finally {
            if (workOwned) work.release()
        }
    }

    /** TL = min(x+y), TR = min(y-x), BR = max(x+y), BL = max(y-x). */
    fun orderCorners(pts: Quad): Quad = arrayOf(
        pts.minByOrNull { it.x + it.y }!!,
        pts.minByOrNull { it.y - it.x }!!,
        pts.maxByOrNull { it.x + it.y }!!,
        pts.maxByOrNull { it.y - it.x }!!,
    )

    private fun meanCornerDist(a: Quad, b: Quad): Double {
        var s = 0.0
        for (i in 0..3) {
            val dx = a[i].x - b[i].x
            val dy = a[i].y - b[i].y
            s += sqrt(dx * dx + dy * dy)
        }
        return s / 4
    }

    /**
     * Tarkentaa kulmat sovittamalla suorat sivuille (konveksin kuoren tiheytetyt pisteet)
     * ja leikkaamalla ne. Kestää puuttuvat kulmamoduulit ja kellokuvion lovet.
     */
    fun refineQuad(contour: MatOfPoint, init: Quad): Quad {
        val hullIdx = MatOfInt()
        CvGeometry.convexHull(contour, hullIdx)
        val pts = contour.toArray()
        val hull = hullIdx.toArray().map { pts[it] }
        hullIdx.release()
        if (hull.size < 4) return init

        // Tiheytä kuoren reunat ~1 px välein.
        val dense = ArrayList<Point>()
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val n = max(2, sqrt(dx * dx + dy * dy).toInt())
            for (t in 0 until n) {
                val f = t.toDouble() / n
                dense.add(Point(a.x + dx * f, a.y + dy * f))
            }
        }

        var corners = orderCorners(init)
        for (tol in doubleArrayOf(0.08, 0.05, 0.03)) {
            val lines = ArrayList<Pair<Point, Point>>(4) // (piste, suuntavektori)
            for (k in 0..3) {
                val a = corners[k]
                val b = corners[(k + 1) % 4]
                val vx = b.x - a.x
                val vy = b.y - a.y
                val len = sqrt(vx * vx + vy * vy)
                if (len < 1) return init
                val ux = vx / len
                val uy = vy / len
                val sel = ArrayList<Point>()
                for (p in dense) {
                    val rx = p.x - a.x
                    val ry = p.y - a.y
                    val t = (rx * ux + ry * uy) / len
                    val dist = abs(-rx * uy + ry * ux)
                    if (t > 0.1 && t < 0.9 && dist < tol * len) sel.add(p)
                }
                if (sel.size < 10) return init
                val m = MatOfPoint2f(*sel.toTypedArray())
                val line = Mat()
                CvGeometry.fitLine(m, line, CvGeometry.DIST_L2, 0.0, 0.01, 0.01)
                m.release()
                val dir = Point(line.get(0, 0)[0], line.get(1, 0)[0])
                val org = Point(line.get(2, 0)[0], line.get(3, 0)[0])
                line.release()
                lines.add(org to dir)
            }
            corners = Array(4) { k ->
                val (p1, d1) = lines[(k + 3) % 4]
                val (p2, d2) = lines[k]
                // p1 + t*d1 = p2 + u*d2
                val det = d2.x * d1.y - d1.x * d2.y
                if (abs(det) < 1e-6) return init
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                val t = (-dx * d2.y + d2.x * dy) / det
                Point(p1.x + d1.x * t, p1.y + d1.y * t)
            }
        }
        return corners
    }
}
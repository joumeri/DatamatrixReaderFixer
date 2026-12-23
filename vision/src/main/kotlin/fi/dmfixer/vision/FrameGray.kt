package fi.dmfixer.vision

import androidx.camera.core.ImageProxy
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * CameraX-ruudun Y-taso (luma) -> harmaakuva-Mat. Kääntää pystyyn rotationDegreesin
 * mukaan ja pudottaa resoluution niin että pisin sivu on enintään 2000 px.
 * Kutsujan vastuulla vapauttaa palautettu Mat.
 */
object FrameGray {

    private const val MAX_SIDE = 2000

    fun toGray(image: ImageProxy): Mat {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val data = ByteArray(w * h)
        if (rowStride == w) {
            buf.get(data, 0, w * h)
        } else {
            val row = ByteArray(rowStride)
            for (r in 0 until h) {
                buf.position(r * rowStride)
                val n = minOf(rowStride, buf.remaining())
                buf.get(row, 0, n)
                System.arraycopy(row, 0, data, r * w, w)
            }
        }
        buf.rewind()
        var mat = Mat(h, w, CvType.CV_8UC1)
        mat.put(0, 0, data)

        val rotation = image.imageInfo.rotationDegrees
        if (rotation != 0) {
            val rotated = Mat()
            Core.rotate(
                mat, rotated, when (rotation) {
                    90 -> Core.ROTATE_90_CLOCKWISE
                    180 -> Core.ROTATE_180
                    else -> Core.ROTATE_90_COUNTERCLOCKWISE
                }
            )
            mat.release()
            mat = rotated
        }

        val longest = maxOf(mat.rows(), mat.cols())
        if (longest > MAX_SIDE) {
            val scale = MAX_SIDE.toDouble() / longest
            val scaled = Mat()
            Imgproc.resize(mat, scaled, Size(), scale, scale, Imgproc.INTER_AREA)
            mat.release()
            mat = scaled
        }
        return mat
    }
}
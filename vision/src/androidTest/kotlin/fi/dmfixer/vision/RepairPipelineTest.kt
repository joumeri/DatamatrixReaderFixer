package fi.dmfixer.vision

import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.dmfixer.core.Ecc200Encoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.geometry.Geometry as CvGeometry
import org.opencv.imgproc.Imgproc

/**
 * Koko korjausputken instrumentoidut testit synteettisillä kuvilla:
 * renderöinti core-enkooderilla (ristivarmistettu Python-viitettä vastaan),
 * häiriöt OpenCV:llä, dekoodaus RepairPipeline -> core.
 */
@RunWith(AndroidJUnit4::class)
class RepairPipelineTest {

    companion object {
        private const val PX = 10          // pikseliä per moduuli renderöinnissä
        private const val MARGIN = 4       // moduulia valkoista reunusta

        @BeforeClass
        @JvmStatic
        fun initOpenCv() {
            assertTrue("OpenCV:n alustus epäonnistui", OpenCVLoader.initLocal())
        }
    }

    /** Kanoninen moduulimatriisi -> harmaakuva (valkoinen reunus). */
    private fun render(text: String, rows: Int, cols: Int): Mat {
        val m = assertNotNull(Ecc200Encoder.encode(text, rows, cols))
        val w = (cols + 2 * MARGIN) * PX
        val h = (rows + 2 * MARGIN) * PX
        val img = Mat(h, w, CvType.CV_8UC1, Scalar(230.0))
        for (r in 0 until rows) for (c in 0 until cols) {
            if (m[r][c]) {
                val x = (c + MARGIN) * PX
                val y = (r + MARGIN) * PX
                Imgproc.rectangle(img, Point(x.toDouble(), y.toDouble()),
                    Point((x + PX - 1).toDouble(), (y + PX - 1).toDouble()), Scalar(35.0), -1)
            }
        }
        return img
    }

    private fun <T> assertNotNull(v: T?): T {
        assertNotNull("odotettiin ei-null", v)
        return v!!
    }

    /** Aja putki enintään maxFrames ruutua samalle kuvalle (kertyvä evidenssi). */
    private fun decode(img: Mat, maxFrames: Int = 4): RepairPipeline.RepairResult {
        val pipeline = RepairPipeline()
        var result: RepairPipeline.RepairResult? = null
        repeat(maxFrames) {
            if (result == null) result = pipeline.process(img)
        }
        return assertNotNull(result)
    }

    @Test
    fun cleanSquare20() {
        val text = "PCBA;200043-C;DAR;2635;0001"
        val img = render(text, 20, 20)
        assertEquals(text, decode(img).decode.text)
        img.release()
    }

    @Test
    fun rotated90() {
        val text = "ROTATED-90"
        val img = render(text, 20, 20)
        val rot = Mat()
        Core.rotate(img, rot, Core.ROTATE_90_CLOCKWISE)
        img.release()
        assertEquals(text, decode(rot).decode.text)
        rot.release()
    }

    @Test
    fun perspectiveSkew() {
        val text = "PERSPECTIVE"
        val img = render(text, 20, 20)
        val src = MatOfPoint2f(
            Point(0.0, 0.0), Point(img.cols().toDouble(), 0.0),
            Point(img.cols().toDouble(), img.rows().toDouble()), Point(0.0, img.rows().toDouble()),
        )
        val dst = MatOfPoint2f(
            Point(140.0, 190.0), Point(760.0, 120.0), Point(800.0, 730.0), Point(180.0, 780.0),
        )
        val m = CvGeometry.getPerspectiveTransform(src, dst)
        val warped = Mat()
        Imgproc.warpPerspective(img, warped, m, Size(940.0, 940.0),
            Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(230.0))
        img.release(); m.release(); src.release(); dst.release()
        assertEquals(text, decode(warped).decode.text)
        warped.release()
    }

    @Test
    fun blurred() {
        val text = "BLURRY-CODE"
        val img = render(text, 20, 20)
        val blurred = Mat()
        Imgproc.GaussianBlur(img, blurred, Size(0.0, 0.0), 3.0)
        img.release()
        assertEquals(text, decode(blurred).decode.text)
        blurred.release()
    }

    @Test
    fun damagedBlock() {
        val text = "DAMAGED;2635;0001"
        val img = render(text, 20, 20)
        // Peitä 3x3 moduulin alue data-alueelta (RS:n korjattavissa: 20x20, nec=18, t=9).
        val x = (6 + MARGIN) * PX
        val y = (6 + MARGIN) * PX
        Imgproc.rectangle(img, Point(x.toDouble(), y.toDouble()),
            Point((x + 3 * PX - 1).toDouble(), (y + 3 * PX - 1).toDouble()), Scalar(230.0), -1)
        assertEquals(text, decode(img).decode.text)
        img.release()
    }

    @Test
    fun inverted() {
        val text = "INVERTED-CODE"
        val img = render(text, 20, 20)
        val inv = Mat()
        Core.bitwise_not(img, inv)
        img.release()
        assertEquals(text, decode(inv).decode.text)
        inv.release()
    }

    @Test
    fun rectangular8x18() {
        val text = "ABC12"
        val img = render(text, 8, 18)
        assertEquals(text, decode(img).decode.text)
        img.release()
    }

    @Test
    fun multiRegion32() {
        val text = "MULTI-REGION 32x32 TEST;1234567890"
        val img = render(text, 32, 32)
        assertEquals(text, decode(img).decode.text)
        img.release()
    }

    @Test
    fun noisy() {
        val text = "NOISY;1234"
        val img = render(text, 20, 20)
        val noise = Mat(img.rows(), img.cols(), CvType.CV_8UC1)
        Core.randn(noise, 128.0, 18.0)
        val noisy = Mat()
        // (img + noise) - 128 = img + N(0, 18)
        Core.add(img, noise, noisy)
        Core.subtract(noisy, Scalar(128.0), noisy)
        img.release(); noise.release()
        assertEquals(text, decode(noisy, maxFrames = 6).decode.text)
        noisy.release()
    }
}
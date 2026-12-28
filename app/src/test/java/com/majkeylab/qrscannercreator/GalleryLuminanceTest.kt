package com.majkeylab.qrscannercreator

import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GalleryLuminanceTest {
    @Test
    fun stripsMatchZxingForColorsTransparencyAndPartialRows() {
        val random = Random(21)
        val width = 91
        for (height in listOf(1, 31, 32, 33, 257)) {
            val argb = IntArray(width * height) { random.nextInt() }
            var scratch: IntArray? = null
            val source = galleryLuminance(width, height) { pixels, top, rows ->
                assertTrue(pixels.size <= width * 32)
                scratch?.let { assertSame(it, pixels) }
                scratch = pixels
                argb.copyInto(pixels, 0, top * width, (top + rows) * width)
            }
            assertArrayEquals(RGBLuminanceSource(width, height, argb).matrix, source.matrix)
        }
    }

    @Test
    fun qrSpanningSeveralStripsDecodes() {
        val text = "https://example.com/gallery"
        val image = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 257, 291)
        val source = galleryLuminance(image.width, image.height) { pixels, top, rows ->
            for (row in 0 until rows) {
                for (x in 0 until image.width) {
                    pixels[row * image.width + x] = if (image[x, top + row]) 0xFF000000.toInt() else -1
                }
            }
        }
        assertEquals(text, decodeQr(source))
    }
}

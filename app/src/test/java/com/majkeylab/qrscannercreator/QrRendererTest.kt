package com.majkeylab.qrscannercreator

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QrRendererTest {
    @Test
    fun previewRequiresTheFinalImageToDecodeToTheExactPayload() {
        val content = "Příliš žluťoučký kůň"
        val image = QrRenderer.renderPixels(content, QrStyle().parse().getOrThrow(), 512)
        image.verify(content)
        val mismatch = assertThrows(QrInputError::class.java) { image.verify("different") }
        assertEquals(R.string.unreadable_qr, mismatch.messageId)

        image.pixels.fill(image.background)
        val unreadable = assertThrows(QrInputError::class.java) { image.verify(content) }
        assertEquals(R.string.unreadable_qr, unreadable.messageId)
    }

    @Test
    fun defaultExportIsHighResolutionWithSharpModulesAndDecodes() {
        val content = "WIFI:T:WPA;S:Guest;P:password123;H:false;;"
        for (shape in ModuleShape.entries) {
            val style = QrStyle(moduleShape = shape).parse().getOrThrow()
            val image = QrRenderer.renderPixels(content, style)

            assertEquals(2048, image.size)
            assertEquals(2048 * 2048, image.pixels.size)
            assertTrue(image.pixels.all { it == style.background || it == style.foreground || it == style.finder })
            val source = RGBLuminanceSource(image.size, image.size, image.pixels)
            val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))
            assertEquals(content, decoded.text)
        }
    }

    @Test
    fun highResolutionDenseContentKeepsQuietZoneAndDecodes() {
        val content = "Text for printing. ".repeat(50)
        val style = QrStyle(moduleShape = ModuleShape.SQUARE).parse().getOrThrow()
        val image = QrRenderer.renderPixels(content, style)
        val source = RGBLuminanceSource(image.size, image.size, image.pixels)
        val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))

        assertEquals(style.background, image.pixels.first())
        assertEquals(style.background, image.pixels.last())
        assertEquals(content, decoded.text)
    }

    @Test
    fun rendererRejectsTinyImages() {
        val error = runCatching { QrRenderer.renderPixels("hello", QrStyle().parse().getOrThrow(), 120) }
        assertTrue(error.isFailure)
    }

    @Test
    fun rendererRejectsContentBeyondSafeHighCorrectionCapacity() {
        val error = runCatching { QrRenderer.renderPixels("x".repeat(1201), QrStyle().parse().getOrThrow()) }
        assertTrue(error.isFailure)
    }

    @Test
    fun lowerCorrectionAddsCapacityWithoutChangingTheContent() {
        val plain = QrStyle.Plain.parse().getOrThrow()
        fun render(content: String, level: ErrorCorrectionLevel) =
            QrRenderer.renderPixels(content, plain, correction = level).verify(content)

        render(" \n" + "Long scanned text. ".repeat(80) + "\t ", ErrorCorrectionLevel.M)
        render("ž".repeat(1_476), ErrorCorrectionLevel.L)
        for (content in listOf("x".repeat(2_953), "7".repeat(7_090), "x".repeat(1_000_000))) {
            val error = assertThrows(QrInputError::class.java) { render(content, ErrorCorrectionLevel.L) }
            assertEquals(R.string.qr_too_long, error.messageId)
        }
    }

    @Test
    fun rendererCreatesContrastingQrWithQuietZone() {
        val style = QrStyle().parse().getOrThrow()
        val image = QrRenderer.renderPixels("https://example.com", style, 512)

        assertEquals(512 * 512, image.pixels.size)
        assertEquals(style.background, image.pixels.first())
        assertTrue(image.pixels.contains(style.foreground))
        assertTrue(image.pixels.contains(style.finder))
    }

    @Test
    fun defaultStyledQrDecodesBackToOriginalContent() {
        val content = "WIFI:T:WPA;S:Guest;P:password123;H:false;;"
        val image = QrRenderer.renderPixels(content, QrStyle().parse().getOrThrow(), 512)
        val source = RGBLuminanceSource(image.size, image.size, image.pixels)
        val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))

        assertEquals(content, decoded.text)
    }
}

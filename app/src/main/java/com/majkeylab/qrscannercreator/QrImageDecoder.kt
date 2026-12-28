package com.majkeylab.qrscannercreator

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.GrayscaleLuminanceSource
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import kotlin.math.roundToInt

internal fun Size.withLongestEdge(pixels: Int): Size {
    val scale = pixels.toDouble() / maxOf(width, height)
    return Size((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
}

internal fun ContentResolver.readQrImage(uri: Uri, maxDimension: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(this, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        if (maxOf(info.size.width, info.size.height) > maxDimension) {
            val target = info.size.withLongestEdge(maxDimension)
            decoder.setTargetSize(target.width, target.height)
        }
    }

// Keep only a strip of ARGB pixels alongside the bitmap and the one-byte-per-pixel QR image.
internal fun galleryLuminance(
    width: Int,
    height: Int,
    readRows: (pixels: IntArray, top: Int, rows: Int) -> Unit,
): GrayscaleLuminanceSource {
    val stripHeight = minOf(32, height)
    val pixels = IntArray(width * stripHeight)
    val luminance = ByteArray(width * height)
    for (top in 0 until height step stripHeight) {
        val rows = minOf(stripHeight, height - top)
        readRows(pixels, top, rows)
        val offset = top * width
        for (i in 0 until rows * width) {
            // Match ZXing's RGBLuminanceSource, including its rounding and alpha handling.
            val pixel = pixels[i]
            val red = (pixel ushr 16) and 255
            val green = (pixel ushr 8) and 255
            val blue = pixel and 255
            luminance[offset + i] = ((red + 2 * green + blue) / 4).toByte()
        }
    }
    return GrayscaleLuminanceSource(width, height, luminance)
}

internal fun decodeQrPixels(
    width: Int,
    height: Int,
    pixels: IntArray,
): String? {
    require(width > 0 && height > 0 && pixels.size == width * height)
    return decodeQr(RGBLuminanceSource(width, height, pixels))
}

internal fun decodeQr(source: LuminanceSource): String? {
    val reader =
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.CHARACTER_SET to "UTF-8",
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
    return try {
        reader.decode(BinaryBitmap(HybridBinarizer(source))).text.takeIf(String::isNotBlank)
    } catch (_: ReaderException) {
        null
    }
}

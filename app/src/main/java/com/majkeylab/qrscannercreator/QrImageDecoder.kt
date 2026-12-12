package com.majkeylab.qrscannercreator

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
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

internal fun decodeQrPixels(
    width: Int,
    height: Int,
    pixels: IntArray,
): String? {
    require(width > 0 && height > 0 && pixels.size == width * height)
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
        val source = RGBLuminanceSource(width, height, pixels)
        reader.decode(BinaryBitmap(HybridBinarizer(source))).text.takeIf(String::isNotBlank)
    } catch (_: ReaderException) {
        null
    }
}

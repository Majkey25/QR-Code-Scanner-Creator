package com.majkeylab.qrscannercreator

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Size
import androidx.core.content.FileProvider
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class QrImage(
    val size: Int,
    val pixels: IntArray,
    val background: Int,
) {
    internal fun verify(payload: String) {
        if (decodeQrPixels(size, size, pixels) != payload) throw QrInputError(R.string.unreadable_qr)
    }

    fun toBitmap(): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        }

    fun withLogo(logo: Bitmap): QrImage {
        val output = pixels.copyOf()
        val target = Size(logo.width, logo.height).withLongestEdge((size * 0.18f).toInt())
        val clearSize = (size * 0.23f).toInt()
        val clearStart = (size - clearSize) / 2
        for (y in 0 until clearSize) {
            for (x in 0 until clearSize) {
                if (ModuleShape.ROUNDED.contains(x, y, clearSize)) {
                    output[(clearStart + y) * size + clearStart + x] = background
                }
            }
        }

        val scaled = Bitmap.createScaledBitmap(logo, target.width, target.height, true)
        val logoPixels = IntArray(target.width * target.height)
        scaled.getPixels(logoPixels, 0, target.width, 0, 0, target.width, target.height)
        val left = (size - target.width) / 2
        val top = (size - target.height) / 2
        logoPixels.forEachIndexed { index, color ->
            if (color ushr 24 >= 128) {
                val x = left + index % target.width
                val y = top + index / target.width
                output[y * size + x] = color or 0xFF000000.toInt()
            }
        }
        return copy(pixels = output)
    }
}

object QrRenderer {
    private val shareMutex = Mutex()

    fun renderPixels(
        payload: String,
        style: ParsedQrStyle,
        size: Int = 2048,
        correction: ErrorCorrectionLevel = ErrorCorrectionLevel.H,
    ): QrImage {
        require(payload.isNotBlank()) { "QR content is required" }
        require(size in 256..2048) { "QR image size must be between 256 and 2048 pixels" }

        val matrix = encode(payload, correction)
        val totalModules = matrix.width + QUIET_ZONE_MODULES * 2
        val moduleSize = size / totalModules
        val origin = (size - moduleSize * totalModules) / 2 + QUIET_ZONE_MODULES * moduleSize
        val pixels = IntArray(size * size) { style.background }

        for (moduleY in 0 until matrix.height) {
            for (moduleX in 0 until matrix.width) {
                if (matrix[moduleX, moduleY].toInt() != 1) continue
                val finder = isFinderModule(moduleX, moduleY, matrix.width)
                drawModule(
                    pixels = pixels,
                    imageSize = size,
                    left = origin + moduleX * moduleSize,
                    top = origin + moduleY * moduleSize,
                    moduleSize = moduleSize,
                    color = if (finder) style.finder else style.foreground,
                    shape = if (finder) style.finderShape else style.moduleShape,
                )
            }
        }
        return QrImage(size, pixels, style.background)
    }

    // Check the final pixels, including any logo, before offering the same image for sharing.
    internal suspend fun verifiedBitmap(payload: String, style: QrStyle, logo: Bitmap?): Bitmap {
        val parsed = style.parse().getOrThrow()
        // Logos and styled modules use up the correction margin. Only plain codes can trade it for capacity.
        val levels = if (logo == null && style == QrStyle.Plain) PLAIN_CORRECTION else listOf(ErrorCorrectionLevel.H)
        var failure = QrInputError(R.string.qr_too_long)
        for (level in levels) {
            currentCoroutineContext().ensureActive()
            try {
                val base = renderPixels(payload, parsed, correction = level)
                currentCoroutineContext().ensureActive()
                val image = logo?.let(base::withLogo) ?: base
                image.verify(payload)
                currentCoroutineContext().ensureActive()
                return image.toBitmap()
            } catch (error: QrInputError) {
                failure = error
            }
        }
        throw failure
    }

    private fun encode(payload: String, correction: ErrorCorrectionLevel): ByteMatrix {
        if (payload.length > MAX_QR_CHARACTERS ||
            (correction == ErrorCorrectionLevel.H && payload.toByteArray(Charsets.UTF_8).size > MAX_HIGH_CORRECTION_BYTES)
        ) throw QrInputError(R.string.qr_too_long)
        return try {
            Encoder.encode(payload, correction, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
        } catch (_: WriterException) {
            throw QrInputError(R.string.qr_too_long)
        }
    }

    internal suspend fun pruneExpiredShares(context: Context) {
        withContext(Dispatchers.IO) {
            shareMutex.withLock {
                // Startup never reserves a new slot or evicts a recent grant.
                val cutoff = System.currentTimeMillis() - SHARE_MAX_AGE_MILLIS
                File(context.cacheDir, "shared").sharedQrFiles().orEmpty().forEach { file ->
                    if (file.lastModified() < cutoff) file.delete()
                }
            }
        }
    }

    suspend fun share(context: Context, image: Bitmap) {
        val uri = withContext(Dispatchers.IO) {
            shareMutex.withLock {
                val file = writeSharedQr(File(context.cacheDir, "shared")) { output ->
                    ensureActive()
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                        "QR image could not be saved"
                    }
                    ensureActive()
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        }
        withContext(Dispatchers.Main.immediate) {
            ensureActive()
            val send =
                Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("QR code", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            context.startActivity(Intent.createChooser(send, context.getString(R.string.share_qr_code)))
        }
    }
}

private fun File.sharedQrFiles() = listFiles { file ->
    file.isFile && (file.name == "qr-code.png" || (file.name.startsWith("qr-code-") && file.extension == "png"))
}

internal fun writeSharedQr(directory: File, write: (OutputStream) -> Unit): File {
    check(directory.isDirectory || directory.mkdirs()) { "QR share directory could not be created" }
    val cutoff = System.currentTimeMillis() - SHARE_MAX_AGE_MILLIS
    val previous = checkNotNull(directory.sharedQrFiles()) { "QR share directory could not be read" }
        .sortedByDescending(File::lastModified)
    previous.forEachIndexed { index, file ->
        if (index >= MAX_SHARE_FILES - 1 || file.lastModified() < cutoff) {
            check(file.delete()) { "Old QR share could not be removed" }
        }
    }
    val file = File.createTempFile("qr-code-", ".png", directory)
    try {
        file.outputStream().use(write)
        return file
    } catch (failure: Throwable) {
        if (!file.delete()) failure.addSuppressed(IOException("Incomplete QR share could not be removed"))
        throw failure
    }
}

private const val QUIET_ZONE_MODULES = 4
private const val MAX_HIGH_CORRECTION_BYTES = 1200
// The largest QR version holds 7089 digits and fewer characters of any other kind.
private const val MAX_QR_CHARACTERS = 7089
private val PLAIN_CORRECTION = listOf(ErrorCorrectionLevel.H, ErrorCorrectionLevel.M, ErrorCorrectionLevel.L)
private const val MAX_SHARE_FILES = 8
private const val SHARE_MAX_AGE_MILLIS = 24L * 60 * 60 * 1_000

private fun isFinderModule(x: Int, y: Int, width: Int): Boolean =
    (x < 7 && y < 7) || (x >= width - 7 && y < 7) || (x < 7 && y >= width - 7)

private fun drawModule(
    pixels: IntArray,
    imageSize: Int,
    left: Int,
    top: Int,
    moduleSize: Int,
    color: Int,
    shape: ModuleShape,
) {
    for (localY in 0 until moduleSize) {
        for (localX in 0 until moduleSize) {
            if (shape.contains(localX, localY, moduleSize)) {
                pixels[(top + localY) * imageSize + left + localX] = color
            }
        }
    }
}

private fun ModuleShape.contains(x: Int, y: Int, size: Int): Boolean =
    when (this) {
        ModuleShape.SQUARE -> true
        ModuleShape.DOTS -> {
            val radius = size / 2.0
            val dx = x + 0.5 - radius
            val dy = y + 0.5 - radius
            dx * dx + dy * dy <= radius * radius
        }
        ModuleShape.ROUNDED -> {
            val radius = maxOf(1, size / 3)
            val innerEnd = size - radius
            if (x in radius until innerEnd || y in radius until innerEnd) {
                true
            } else {
                val centerX = if (x < radius) radius - 0.5 else innerEnd - 0.5
                val centerY = if (y < radius) radius - 0.5 else innerEnd - 0.5
                val dx = x - centerX
                val dy = y - centerY
                dx * dx + dy * dy <= radius * radius
            }
        }
    }

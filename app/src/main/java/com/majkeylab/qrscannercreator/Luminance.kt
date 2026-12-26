package com.majkeylab.qrscannercreator

import java.nio.ByteBuffer

internal fun copyLuminancePlane(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
    reuse: ByteArray,
): ByteArray? {
    if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return null
    // The last row need not include its trailing padding.
    val rowBytes = (width - 1L) * pixelStride + 1
    if (rowBytes > rowStride || (height - 1L) * rowStride + rowBytes > buffer.limit()) return null
    val size = width * height
    val output = if (reuse.size == size) reuse else ByteArray(size)
    if (pixelStride == 1) {
        // Absolute bulk get requires a newer Android API. Keep the camera's cursor intact.
        val source = buffer.duplicate()
        if (rowStride == width) {
            source.position(0)
            source.get(output)
        } else {
            for (row in 0 until height) {
                source.position(row * rowStride)
                source.get(output, row * width, width)
            }
        }
    } else {
        for (row in 0 until height) {
            val rowStart = row * rowStride
            for (column in 0 until width) {
                output[row * width + column] = buffer[rowStart + column * pixelStride]
            }
        }
    }
    return output
}

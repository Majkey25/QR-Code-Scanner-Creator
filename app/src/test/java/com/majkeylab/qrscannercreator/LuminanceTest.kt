package com.majkeylab.qrscannercreator

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LuminanceTest {
    @Test
    fun copiesPackedPaddedAndInterleavedPlanesWithoutMovingTheCameraCursor() {
        for (pixelStride in listOf(1, 2, 4)) {
            for (padding in listOf(0, 7)) {
                val stride = 3 * pixelStride + padding
                val last = stride + 2 * pixelStride
                val plane = ByteBuffer.allocateDirect(last + 8)
                for (i in 0..5) plane.put(i / 3 * stride + i % 3 * pixelStride, (i + 1).toByte())
                plane.limit(last + 1)
                plane.position(2)
                val input = plane.asReadOnlyBuffer()
                val output = ByteArray(6)
                assertSame(output, copyLuminancePlane(input, 3, 2, stride, pixelStride, output))
                assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), output)
                assertEquals(2, input.position())
                assertEquals(last + 1, input.limit())
            }
        }
    }

    @Test
    fun resizesOnResolutionChangeAndRejectsBadFramesBeforeWriting() {
        val input = ByteBuffer.wrap(byteArrayOf(4, 5, 6, 7))
        val previous = byteArrayOf(8, 9)
        assertArrayEquals(input.array(), copyLuminancePlane(input, 2, 2, 2, 1, previous))
        assertNull(copyLuminancePlane(input, 2, 2, 3, 1, previous))
        assertNull(copyLuminancePlane(input, 2, 2, 2, 2, previous))
        assertNull(copyLuminancePlane(input, 2, 1, 2, 0, previous))
        assertNull(copyLuminancePlane(input, 1, Int.MAX_VALUE, Int.MAX_VALUE, 1, previous))
        input.limit(1)
        assertNull(copyLuminancePlane(input, 1, 2, 1, 1, previous))
        assertArrayEquals(byteArrayOf(8, 9), previous)
    }
}

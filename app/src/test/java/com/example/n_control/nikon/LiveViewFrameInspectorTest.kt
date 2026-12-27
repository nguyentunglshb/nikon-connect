package com.example.n_control.nikon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveViewFrameInspectorTest {

    @Test
    fun inspectLiveViewFrame_findsJpegOffsetAndFormatsHeaderHex() {
        val header = ByteArray(384) { index ->
            when (index) {
                0 -> 0x02.toByte()
                1 -> 0x80.toByte()
                2 -> 0x01.toByte()
                3 -> 0xE0.toByte()
                else -> 0x00
            }
        }
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22)
        val raw = header + jpeg

        val summary = inspectLiveViewFrame(raw, previewByteCount = 4)

        assertEquals(390, summary.totalBytes)
        assertEquals(384, summary.jpegStartOffset)
        assertEquals("02 80 01 E0", summary.headerPreviewHex)
    }

    @Test
    fun inspectLiveViewFrame_returnsNullOffsetWhenNoJpegMarkerPresent() {
        val raw = byteArrayOf(0x01, 0x02, 0x03, 0x04)

        val summary = inspectLiveViewFrame(raw, previewByteCount = 32)

        assertEquals(4, summary.totalBytes)
        assertNull(summary.jpegStartOffset)
        assertEquals("01 02 03 04", summary.headerPreviewHex)
    }
}

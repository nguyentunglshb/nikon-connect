package com.example.n_control.nikon

import com.example.n_control.ptp.PtpProtocolException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LiveViewFrameExtractorTest {

    @Test
    fun extractLiveViewJpeg_fromSavedNikonZFixture_stripsHeaderAndTrailingPadding() {
        val stream = javaClass.getResourceAsStream("/liveview/sample_nikon_z_frame.bin")
        assertNotNull("Thiếu file fixture /liveview/sample_nikon_z_frame.bin", stream)
        val rawFrame = stream!!.use { it.readBytes() }

        val slice = findLiveViewJpegSlice(rawFrame)
        assertEquals(384, slice.headerSize)
        assertEquals(384, slice.offset)
        assertEquals(161, slice.length)

        val extracted = extractLiveViewJpeg(rawFrame)
        assertEquals(384, extracted.headerSize)
        assertEquals(161, extracted.jpegBytes.size)
        // Bắt đầu bằng SOI FF D8 FF
        assertEquals(0xFF, extracted.jpegBytes[0].toInt() and 0xFF)
        assertEquals(0xD8, extracted.jpegBytes[1].toInt() and 0xFF)
        assertEquals(0xFF, extracted.jpegBytes[2].toInt() and 0xFF)
        // Kết thúc đúng EOI FF D9 (đã bỏ 4 byte padding 0x00)
        assertEquals(0xFF, extracted.jpegBytes[extracted.jpegBytes.size - 2].toInt() and 0xFF)
        assertEquals(0xD9, extracted.jpegBytes[extracted.jpegBytes.size - 1].toInt() and 0xFF)
    }

    @Test
    fun extractLiveViewJpeg_supportsZeroLengthHeaderPureJpeg() {
        val pureJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x01, 0xFF.toByte(), 0xD9.toByte()
        )

        val extracted = extractLiveViewJpeg(pureJpeg)

        assertEquals(0, extracted.headerSize)
        assertEquals(pureJpeg.size, extracted.jpegBytes.size)
    }

    @Test
    fun extractLiveViewJpeg_selectsLastEoiWhenEmbeddedThumbnailContainsEoi() {
        val header = ByteArray(16)
        val jpegWithEmbeddedEoi = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(),
            // FF D9 giả của thumbnail EXIF nhúng bên trong
            0xFF.toByte(), 0xD9.toByte(),
            0x12, 0x34,
            // EOI thật ở cuối ảnh
            0xFF.toByte(), 0xD9.toByte()
        )
        val padding = byteArrayOf(0x00, 0x00)

        val extracted = extractLiveViewJpeg(header + jpegWithEmbeddedEoi + padding)

        assertEquals(16, extracted.headerSize)
        assertEquals(jpegWithEmbeddedEoi.size, extracted.jpegBytes.size)
    }

    @Test
    fun extractLiveViewJpeg_throwsWhenMissingStartMarker() {
        assertThrows(PtpProtocolException::class.java) {
            extractLiveViewJpeg(ByteArray(0))
        }
        assertThrows(PtpProtocolException::class.java) {
            extractLiveViewJpeg(ByteArray(128) { it.toByte() })
        }
    }

    @Test
    fun extractLiveViewJpeg_throwsWhenMissingEndMarkerAfterStart() {
        // Có FF D9 nằm trong header (trước SOI) nhưng không có FF D9 sau SOI -> vẫn phải báo lỗi cắt cụt
        val headerWithFakeEoi = byteArrayOf(0x00, 0xFF.toByte(), 0xD9.toByte(), 0x00)
        val truncatedJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11)

        assertThrows(PtpProtocolException::class.java) {
            extractLiveViewJpeg(headerWithFakeEoi + truncatedJpeg)
        }
    }
}

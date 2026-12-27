package com.example.n_control.nikon

import com.example.n_control.ptp.PtpProtocolException

/**
 * Vị trí vùng dữ liệu JPEG bên trong khung raw trả về từ `PTP_OC_NIKON_GetLiveViewImg` (0x9203).
 * Cho phép decode zero-copy (tránh cấp phát mảng mới ở 30fps trong T15/T16).
 */
data class LiveViewJpegSlice(
    val headerSize: Int,
    val offset: Int,
    val length: Int
)

/**
 * Khung JPEG đã được tách riêng khỏi header Nikon Live View và byte đệm cuối (nếu có).
 */
class ExtractedLiveViewFrame(
    val headerSize: Int,
    val jpegBytes: ByteArray
)

/**
 * Xác định ranh giới ảnh JPEG (từ SOI `FF D8 FF` đến EOI `FF D9` cuối cùng) trong [rawFrame].
 * Ném [PtpProtocolException] nếu khung không chứa ảnh JPEG hoàn chỉnh.
 */
fun findLiveViewJpegSlice(rawFrame: ByteArray): LiveViewJpegSlice {
    val start = findJpegStartOffset(rawFrame)
        ?: throw PtpProtocolException(
            "Không tìm thấy chữ ký JPEG (FF D8 FF) trong khung Live View (${rawFrame.size} byte)"
        )

    val endExclusive = findLastJpegEndExclusive(rawFrame, start)
        ?: throw PtpProtocolException(
            "Khung JPEG Live View bị cắt cụt (không thấy marker kết thúc FF D9 sau offset $start)"
        )

    return LiveViewJpegSlice(
        headerSize = start,
        offset = start,
        length = endExclusive - start
    )
}

/**
 * Tách mảng byte JPEG hoàn chỉnh ra khỏi header Nikon Live View trong [rawFrame].
 */
fun extractLiveViewJpeg(rawFrame: ByteArray): ExtractedLiveViewFrame {
    val slice = findLiveViewJpegSlice(rawFrame)
    return ExtractedLiveViewFrame(
        headerSize = slice.headerSize,
        jpegBytes = rawFrame.copyOfRange(slice.offset, slice.offset + slice.length)
    )
}

/**
 * Tìm vị trí ngay sau marker EOI (`FF D9`) cuối cùng tính từ cuối buffer về [jpegStartOffset] + 3.
 */
private fun findLastJpegEndExclusive(bytes: ByteArray, jpegStartOffset: Int): Int? {
    val minEndIndex = jpegStartOffset + 3
    if (bytes.size < minEndIndex + 2) return null
    for (i in bytes.size - 2 downTo minEndIndex) {
        if ((bytes[i].toInt() and 0xFF) == 0xFF &&
            (bytes[i + 1].toInt() and 0xFF) == 0xD9
        ) {
            return i + 2
        }
    }
    return null
}

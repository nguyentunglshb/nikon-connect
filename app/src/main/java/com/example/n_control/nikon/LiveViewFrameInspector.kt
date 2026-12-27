package com.example.n_control.nikon

/**
 * Tóm tắt cấu trúc khung hình Live View raw trả về từ `PTP_OC_NIKON_GetLiveViewImg` (0x9203).
 * Thuần Kotlin (không import `android.*`) để sẵn sàng cho KMP và T14.
 */
data class LiveViewFrameSummary(
    val totalBytes: Int,
    val jpegStartOffset: Int?,
    val headerPreviewHex: String
)

/**
 * Phân tích khung Live View raw: tìm chữ ký mở đầu JPEG (`FF D8 FF`) để xác định kích thước header
 * và trích tối đa [previewByteCount] byte đầu dạng hex phục vụ kiểm tra trên Nikon Zf (T13/T14).
 */
fun inspectLiveViewFrame(
    bytes: ByteArray,
    previewByteCount: Int = 32
): LiveViewFrameSummary {
    require(previewByteCount >= 0) { "previewByteCount must be >= 0" }

    val jpegOffset = findJpegStartOffset(bytes)
    val count = minOf(previewByteCount, bytes.size)
    val hex = buildString(count * 3) {
        for (i in 0 until count) {
            if (i > 0) append(' ')
            val v = bytes[i].toInt() and 0xFF
            append(HEX_DIGITS[v ushr 4])
            append(HEX_DIGITS[v and 0x0F])
        }
    }

    return LiveViewFrameSummary(
        totalBytes = bytes.size,
        jpegStartOffset = jpegOffset,
        headerPreviewHex = hex
    )
}

internal fun findJpegStartOffset(bytes: ByteArray): Int? {
    if (bytes.size < 3) return null
    for (i in 0..bytes.size - 3) {
        if ((bytes[i].toInt() and 0xFF) == 0xFF &&
            (bytes[i + 1].toInt() and 0xFF) == 0xD8 &&
            (bytes[i + 2].toInt() and 0xFF) == 0xFF
        ) {
            return i
        }
    }
    return null
}

private const val HEX_DIGITS = "0123456789ABCDEF"

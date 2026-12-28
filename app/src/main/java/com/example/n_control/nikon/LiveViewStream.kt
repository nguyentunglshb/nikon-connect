package com.example.n_control.nikon

/**
 * Một khung hình Live View đã kiểm chứng ranh giới JPEG (zero-copy).
 * Tầng UI có thể decode trực tiếp bằng `(rawBytes, jpegSlice.offset, jpegSlice.length)`
 * mà không cần cấp phát thêm mảng byte mới ở mỗi khung hình.
 */
class LiveViewFrame(
    val sequenceNumber: Long,
    val timestampMs: Long,
    val rawBytes: ByteArray,
    val jpegSlice: LiveViewJpegSlice
) {
    /** Trích bản sao mảng byte JPEG độc lập khi cần lưu hoặc kiểm thử. */
    fun extractJpegBytes(): ByteArray =
        rawBytes.copyOfRange(jpegSlice.offset, jpegSlice.offset + jpegSlice.length)
}

/**
 * Bộ đo FPS trượt trong cửa sổ [windowMs] (mặc định 1 giây), thuần Kotlin để dễ test và tái sử dụng ở T16.
 */
class LiveViewFpsTracker(
    private val windowMs: Long = 1_000L
) {
    init {
        require(windowMs > 0L) { "windowMs must be > 0" }
    }

    private val timestamps = ArrayDeque<Long>()

    /**
     * Ghi nhận thời điểm nhận/vẽ một khung hình mới và trả về FPS hiện tại (khung/giây).
     */
    fun recordFrame(nowMs: Long): Double {
        timestamps.addLast(nowMs)
        val cutoff = nowMs - windowMs
        while (timestamps.isNotEmpty() && timestamps.first() <= cutoff) {
            timestamps.removeFirst()
        }
        return timestamps.size * 1_000.0 / windowMs
    }

    fun reset() {
        timestamps.clear()
    }
}

package com.example.n_control.ptp

/**
 * Lỗi mức vận chuyển (USB / kết nối vật lý) khi gửi hoặc nhận dữ liệu PTP.
 */
class PtpTransportException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Lớp trừu tượng cho kênh truyền tải nhị phân hai chiều của giao thức PTP.
 * Không phụ thuộc Android để có thể chuyển sang Kotlin Multiplatform ở M6.
 *
 * Mọi hàm đều có thể chặn luồng I/O; bên gọi (PtpSession) chịu trách nhiệm
 * chạy ngoài main thread và đồng bộ tuần tự bằng Mutex.
 */
interface PtpTransport : AutoCloseable {

    /**
     * Gửi [length] byte từ [buffer] bắt đầu tại [offset].
     * Ném [PtpTransportException] nếu transport đã đóng, lỗi truyền tải, hoặc gửi thiếu dữ liệu.
     */
    fun write(
        buffer: ByteArray,
        offset: Int = 0,
        length: Int = buffer.size - offset,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    )

    /**
     * Đọc tối đa [length] byte vào [buffer] bắt đầu tại [offset].
     * Trả về số byte đọc được (`>= 0`, trong đó `0` biểu thị gói rỗng ZLP).
     * Ném [PtpTransportException] nếu transport đã đóng, quá thời gian, hoặc lỗi truyền tải.
     */
    fun read(
        buffer: ByteArray,
        offset: Int = 0,
        length: Int = buffer.size - offset,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): Int

    companion object {
        const val DEFAULT_TIMEOUT_MS: Int = 3_000
    }
}

/**
 * Kiểm tra tính hợp lệ của [offset], [length] và [timeoutMs] trước khi thực hiện đọc/ghi.
 */
fun validateTransferBounds(
    bufferSize: Int,
    offset: Int,
    length: Int,
    timeoutMs: Int
) {
    require(bufferSize >= 0) { "bufferSize must be >= 0, got $bufferSize" }
    require(offset >= 0) { "offset must be >= 0, got $offset" }
    require(length >= 0) { "length must be >= 0, got $length" }
    require(offset <= bufferSize && length <= bufferSize - offset) {
        "range [$offset, ${offset.toLong() + length}) exceeds buffer size $bufferSize"
    }
    require(timeoutMs >= 0) { "timeoutMs must be >= 0, got $timeoutMs" }
}

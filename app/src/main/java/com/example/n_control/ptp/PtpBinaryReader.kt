package com.example.n_control.ptp

/**
 * Bộ đọc nhị phân little-endian thuần Kotlin cho các dataset chuẩn PTP (ISO 15740).
 * Không phụ thuộc `java.nio` hay `android.*` để sẵn sàng cho Kotlin Multiplatform.
 */
class PtpBinaryReader(private val data: ByteArray) {
    private var offset: Int = 0

    val remaining: Int
        get() = data.size - offset

    fun hasRemaining(): Boolean = offset < data.size

    fun readInt8(): Int {
        ensureAvailable(1)
        return data[offset++].toInt()
    }

    fun readUInt8(): Int {
        ensureAvailable(1)
        return data[offset++].toInt() and 0xFF
    }

    fun readInt16(): Int {
        ensureAvailable(2)
        val value = readUInt16Le(data, offset).toShort().toInt()
        offset += 2
        return value
    }

    fun readUInt16(): Int {
        ensureAvailable(2)
        val value = readUInt16Le(data, offset)
        offset += 2
        return value
    }

    fun readInt32(): Int {
        ensureAvailable(4)
        val value = readInt32Le(data, offset)
        offset += 4
        return value
    }

    fun readUInt32(): Long {
        ensureAvailable(4)
        val value = readUInt32Le(data, offset)
        offset += 4
        return value
    }

    /**
     * Đọc chuỗi PTP: 1 byte `numChars` (0..255), theo sau là `numChars` ký tự UTF-16LE
     * (thường kết thúc bằng ký tự null `\u0000`).
     */
    fun readPtpString(): String {
        val charCount = readUInt8()
        if (charCount == 0) return ""
        val byteCount = charCount * 2
        ensureAvailable(byteCount)
        val chars = CharArray(charCount) {
            val codeUnit = readUInt16Le(data, offset)
            offset += 2
            codeUnit.toChar()
        }
        val effectiveLength = if (chars.last() == '\u0000') charCount - 1 else charCount
        return chars.concatToString(0, effectiveLength)
    }

    /**
     * Đọc mảng `uint16` chuẩn PTP: `uint32` số phần tử theo sau bởi các giá trị `uint16`.
     */
    fun readUInt16Array(): List<Int> {
        val countLong = readUInt32()
        val maxPossible = remaining / 2
        if (countLong > maxPossible) {
            throw PtpProtocolException(
                "Số phần tử mảng PTP ($countLong) vượt quá dữ liệu còn lại ($remaining byte)"
            )
        }
        val count = countLong.toInt()
        return List(count) { readUInt16() }
    }

    private fun ensureAvailable(bytesNeeded: Int) {
        if (bytesNeeded < 0 || bytesNeeded > remaining) {
            throw PtpProtocolException(
                "Dữ liệu PTP bị cắt cụt tại offset $offset: cần $bytesNeeded byte, còn $remaining byte"
            )
        }
    }
}

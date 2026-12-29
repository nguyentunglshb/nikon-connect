package com.example.n_control.ptp

/**
 * Hằng số khung gói tin PTP/USB và mã phản hồi chuẩn.
 * Nguồn đối chiếu: libgphoto2 `camlibs/ptp2/ptp.h` (PTP_USB_CONTAINER_* và PTP_RC_*).
 */
object PtpConstants {
    const val HEADER_SIZE: Int = 12
    const val MAX_PARAMS: Int = 5

    // Container types — libgphoto2 camlibs/ptp2/ptp.h (PTP_USB_CONTAINER_*)
    const val CONTAINER_COMMAND: Int = 0x0001
    const val CONTAINER_DATA: Int = 0x0002
    const val CONTAINER_RESPONSE: Int = 0x0003
    const val CONTAINER_EVENT: Int = 0x0004

    // Standard operation codes — libgphoto2 camlibs/ptp2/ptp.h (PTP_OC_*)
    const val OPERATION_GET_DEVICE_INFO: Int = 0x1001
    const val OPERATION_OPEN_SESSION: Int = 0x1002
    const val OPERATION_CLOSE_SESSION: Int = 0x1003
    const val OPERATION_INITIATE_CAPTURE: Int = 0x100E
    const val OPERATION_GET_DEVICE_PROP_DESC: Int = 0x1014
    const val OPERATION_GET_DEVICE_PROP_VALUE: Int = 0x1015
    const val OPERATION_SET_DEVICE_PROP_VALUE: Int = 0x1016

    // Standard response codes — libgphoto2 camlibs/ptp2/ptp.h (PTP_RC_*)
    const val RESPONSE_OK: Int = 0x2001
    const val RESPONSE_GENERAL_ERROR: Int = 0x2002
    const val RESPONSE_SESSION_NOT_OPEN: Int = 0x2003
    const val RESPONSE_OPERATION_NOT_SUPPORTED: Int = 0x2005
    const val RESPONSE_DEVICE_PROP_NOT_SUPPORTED: Int = 0x200A
    const val RESPONSE_DEVICE_BUSY: Int = 0x2019
    const val RESPONSE_SESSION_ALREADY_OPENED: Int = 0x201E
}

/**
 * Lỗi mức giao thức PTP (khung gói sai định dạng, lệch transactionId hoặc máy ảnh trả mã lỗi).
 */
class PtpProtocolException(
    message: String,
    val responseCode: Int? = null
) : Exception(message)

/**
 * Kết quả của một giao dịch PTP gồm mã phản hồi, tham số phản hồi và dữ liệu Data-In (nếu có).
 */
class PtpResponse(
    val code: Int,
    val transactionId: Int,
    val params: IntArray = IntArray(0),
    val data: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PtpResponse) return false
        return code == other.code &&
            transactionId == other.transactionId &&
            params.contentEquals(other.params) &&
            (data == null && other.data == null ||
                (data != null && other.data != null && data.contentEquals(other.data)))
    }

    override fun hashCode(): Int {
        var result = code
        result = 31 * result + transactionId
        result = 31 * result + params.contentHashCode()
        result = 31 * result + (data?.contentHashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "PtpResponse(code=0x${code.toString(16).uppercase().padStart(4, '0')}, " +
            "txId=$transactionId, params=${params.contentToString()}, dataSize=${data?.size})"
}

internal class PtpRawContainer(
    val type: Int,
    val code: Int,
    val transactionId: Int,
    val payload: ByteArray
)

internal fun encodeCommandContainer(
    operationCode: Int,
    transactionId: Int,
    params: IntArray
): ByteArray {
    require(params.size <= PtpConstants.MAX_PARAMS) {
        "PTP command supports at most ${PtpConstants.MAX_PARAMS} params, got ${params.size}"
    }
    val totalLength = PtpConstants.HEADER_SIZE + params.size * 4
    val buffer = ByteArray(totalLength)
    writeHeader(
        buffer = buffer,
        totalLength = totalLength,
        containerType = PtpConstants.CONTAINER_COMMAND,
        code = operationCode,
        transactionId = transactionId
    )
    for (i in params.indices) {
        writeInt32Le(buffer, PtpConstants.HEADER_SIZE + i * 4, params[i])
    }
    return buffer
}

internal fun encodeDataContainer(
    operationCode: Int,
    transactionId: Int,
    payload: ByteArray
): ByteArray {
    val totalLength = PtpConstants.HEADER_SIZE + payload.size
    val buffer = ByteArray(totalLength)
    writeHeader(
        buffer = buffer,
        totalLength = totalLength,
        containerType = PtpConstants.CONTAINER_DATA,
        code = operationCode,
        transactionId = transactionId
    )
    payload.copyInto(buffer, destinationOffset = PtpConstants.HEADER_SIZE)
    return buffer
}

internal fun parseResponseParams(payload: ByteArray): IntArray {
    if (payload.size % 4 != 0) {
        throw PtpProtocolException(
            "Payload phản hồi PTP không phải bội số của 4 byte: ${payload.size}"
        )
    }
    val count = payload.size / 4
    if (count > PtpConstants.MAX_PARAMS) {
        throw PtpProtocolException("Phản hồi PTP có quá nhiều tham số: $count")
    }
    return IntArray(count) { index ->
        readInt32Le(payload, index * 4)
    }
}

private fun writeHeader(
    buffer: ByteArray,
    totalLength: Int,
    containerType: Int,
    code: Int,
    transactionId: Int
) {
    writeInt32Le(buffer, 0, totalLength)
    writeUInt16Le(buffer, 4, containerType)
    writeUInt16Le(buffer, 6, code)
    writeInt32Le(buffer, 8, transactionId)
}

internal fun writeUInt16Le(target: ByteArray, offset: Int, value: Int) {
    target[offset] = (value and 0xFF).toByte()
    target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
}

internal fun writeInt32Le(target: ByteArray, offset: Int, value: Int) {
    target[offset] = (value and 0xFF).toByte()
    target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    target[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    target[offset + 3] = ((value ushr 24) and 0xFF).toByte()
}

internal fun readUInt16Le(source: ByteArray, offset: Int): Int =
    (source[offset].toInt() and 0xFF) or
        ((source[offset + 1].toInt() and 0xFF) shl 8)

internal fun readInt32Le(source: ByteArray, offset: Int): Int =
    (source[offset].toInt() and 0xFF) or
        ((source[offset + 1].toInt() and 0xFF) shl 8) or
        ((source[offset + 2].toInt() and 0xFF) shl 16) or
        ((source[offset + 3].toInt() and 0xFF) shl 24)

internal fun readUInt32Le(source: ByteArray, offset: Int): Long =
    readInt32Le(source, offset).toLong() and 0xFFFF_FFFFL

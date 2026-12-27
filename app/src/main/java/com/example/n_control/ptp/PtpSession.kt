package com.example.n_control.ptp

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Phiên giao tiếp PTP: đóng gói lệnh/dữ liệu, đọc phản hồi từ [PtpTransport],
 * tuần tự hóa mọi lệnh bằng [Mutex] và chuyển toàn bộ I/O sang [ioDispatcher].
 */
class PtpSession(
    private val transport: PtpTransport,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AutoCloseable {

    private val mutex = Mutex()
    private var nextTransactionId: Int = 0

    /**
     * Đặt lại bộ đếm transactionId về 0 (dùng trước OpenSession).
     */
    suspend fun resetTransactionId() {
        mutex.withLock {
            nextTransactionId = 0
        }
    }

    /**
     * Thực thi một giao dịch PTP gồm:
     * 1. Gửi Command container ([operationCode], [params]).
     * 2. Nếu [dataOut] != null, gửi Data container.
     * 3. Đọc Data-In container (nếu có) và Response container.
     */
    suspend fun execute(
        operationCode: Int,
        vararg params: Int,
        dataOut: ByteArray? = null,
        okCodes: Set<Int> = DEFAULT_OK_CODES,
        timeoutMs: Int = PtpTransport.DEFAULT_TIMEOUT_MS
    ): PtpResponse = mutex.withLock {
        val txId = nextTransactionId
        val commandContainer = encodeCommandContainer(operationCode, txId, params)
        val dataOutContainer = dataOut?.let { encodeDataContainer(operationCode, txId, it) }
        nextTransactionId = txId + 1

        withContext(ioDispatcher) {
            transport.write(commandContainer, timeoutMs = timeoutMs)
            if (dataOutContainer != null) {
                transport.write(dataOutContainer, timeoutMs = timeoutMs)
            }

            var responseData: ByteArray? = null
            var container = readContainer(timeoutMs)
            if (container.type == PtpConstants.CONTAINER_DATA) {
                if (container.transactionId != txId) {
                    throw PtpProtocolException(
                        "Lệch transactionId ở gói Data: kỳ vọng $txId, nhận ${container.transactionId}"
                    )
                }
                responseData = container.payload
                container = readContainer(timeoutMs)
            }

            if (container.type != PtpConstants.CONTAINER_RESPONSE) {
                throw PtpProtocolException(
                    "Loại gói phản hồi PTP không hợp lệ: 0x${container.type.toString(16).uppercase()}"
                )
            }
            if (container.transactionId != txId) {
                throw PtpProtocolException(
                    "Lệch transactionId ở gói Response: kỳ vọng $txId, nhận ${container.transactionId}"
                )
            }

            val responseCode = container.code
            if (responseCode !in okCodes) {
                val hexCode = responseCode.toString(16).uppercase().padStart(4, '0')
                throw PtpProtocolException(
                    message = "Máy ảnh báo lỗi PTP 0x$hexCode",
                    responseCode = responseCode
                )
            }

            PtpResponse(
                code = responseCode,
                transactionId = txId,
                params = parseResponseParams(container.payload),
                data = responseData
            )
        }
    }

    private fun readContainer(timeoutMs: Int): PtpRawContainer {
        val chunk = ByteArray(READ_CHUNK_SIZE)
        var headerBytesRead = 0
        val header = ByteArray(PtpConstants.HEADER_SIZE)
        var initialOverflow: ByteArray? = null
        var initialOverflowLength = 0
        var zeroPacketCount = 0

        // Đọc cho đến khi có đủ 12 byte header; bỏ qua các gói rỗng (ZLP) đứng trước container.
        while (headerBytesRead < PtpConstants.HEADER_SIZE) {
            val readCount = transport.read(chunk, 0, chunk.size, timeoutMs)
            if (readCount == 0) {
                if (headerBytesRead == 0) {
                    zeroPacketCount++
                    if (zeroPacketCount > MAX_CONSECUTIVE_ZLPS) {
                        throw PtpProtocolException("Nhận quá nhiều gói rỗng liên tiếp ($zeroPacketCount)")
                    }
                    continue
                }
                throw PtpProtocolException(
                    "Nhận gói rỗng khi đang đọc header PTP ($headerBytesRead/${PtpConstants.HEADER_SIZE} byte)"
                )
            }

            val neededForHeader = PtpConstants.HEADER_SIZE - headerBytesRead
            val copyToHeader = minOf(readCount, neededForHeader)
            chunk.copyInto(
                destination = header,
                destinationOffset = headerBytesRead,
                startIndex = 0,
                endIndex = copyToHeader
            )
            headerBytesRead += copyToHeader

            if (readCount > copyToHeader) {
                initialOverflowLength = readCount - copyToHeader
                initialOverflow = chunk.copyOfRange(copyToHeader, readCount)
            }
        }

        val totalLengthLong = readUInt32Le(header, 0)
        if (totalLengthLong < PtpConstants.HEADER_SIZE || totalLengthLong > MAX_CONTAINER_SIZE) {
            throw PtpProtocolException("Độ dài gói PTP không hợp lệ: $totalLengthLong")
        }
        val totalLength = totalLengthLong.toInt()
        val payloadLength = totalLength - PtpConstants.HEADER_SIZE
        val payload = ByteArray(payloadLength)

        var payloadOffset = 0
        if (initialOverflow != null) {
            if (initialOverflowLength > payloadLength) {
                throw PtpProtocolException(
                    "Nhận thừa dữ liệu vượt độ dài gói PTP: ${PtpConstants.HEADER_SIZE + initialOverflowLength} > $totalLength"
                )
            }
            initialOverflow.copyInto(
                destination = payload,
                destinationOffset = 0,
                startIndex = 0,
                endIndex = initialOverflowLength
            )
            payloadOffset = initialOverflowLength
        }

        while (payloadOffset < payloadLength) {
            val remaining = payloadLength - payloadOffset
            val readCount = transport.read(chunk, 0, chunk.size, timeoutMs)
            if (readCount == 0) {
                throw PtpProtocolException(
                    "Mất dữ liệu giữa chừng: mới nhận ${PtpConstants.HEADER_SIZE + payloadOffset}/$totalLength byte"
                )
            }
            if (readCount > remaining) {
                throw PtpProtocolException(
                    "Nhận thừa dữ liệu vượt độ dài gói PTP: $readCount > $remaining"
                )
            }
            chunk.copyInto(
                destination = payload,
                destinationOffset = payloadOffset,
                startIndex = 0,
                endIndex = readCount
            )
            payloadOffset += readCount
        }

        return PtpRawContainer(
            type = readUInt16Le(header, 4),
            code = readUInt16Le(header, 6),
            transactionId = readInt32Le(header, 8),
            payload = payload
        )
    }

    override fun close() {
        transport.close()
    }

    companion object {
        private const val READ_CHUNK_SIZE = 16 * 1024
        private const val MAX_CONTAINER_SIZE = 64L * 1024 * 1024
        private const val MAX_CONSECUTIVE_ZLPS = 4
        val DEFAULT_OK_CODES: Set<Int> = setOf(PtpConstants.RESPONSE_OK)
    }
}

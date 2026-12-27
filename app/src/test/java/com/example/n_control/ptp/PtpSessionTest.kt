package com.example.n_control.ptp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PtpSessionTest {

    @Test
    fun execute_encodesCommandContainerLittleEndianAndIncrementsTransactionId() = runBlocking {
        val transport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val first = session.execute(operationCode = 0x1002, 1)
        val second = session.execute(operationCode = 0x1014, 0x500F, 0x0001_0002)

        assertEquals(PtpConstants.RESPONSE_OK, first.code)
        assertEquals(0, first.transactionId)
        assertNull(first.data)

        assertEquals(PtpConstants.RESPONSE_OK, second.code)
        assertEquals(1, second.transactionId)

        assertEquals(2, transport.writtenPackets.size)
        // Command 1: length=16, type=1, code=0x1002, txId=0, param0=1
        assertArrayEquals(
            byteArrayOf(
                0x10, 0x00, 0x00, 0x00,
                0x01, 0x00,
                0x02, 0x10,
                0x00, 0x00, 0x00, 0x00,
                0x01, 0x00, 0x00, 0x00
            ),
            transport.writtenPackets[0]
        )
        // Command 2: length=20, type=1, code=0x1014, txId=1, param0=0x500F, param1=0x00010002
        assertArrayEquals(
            byteArrayOf(
                0x14, 0x00, 0x00, 0x00,
                0x01, 0x00,
                0x14, 0x10,
                0x01, 0x00, 0x00, 0x00,
                0x0F, 0x50, 0x00, 0x00,
                0x02, 0x00, 0x01, 0x00
            ),
            transport.writtenPackets[1]
        )
    }

    @Test
    fun execute_readsDataInAndResponseParams() = runBlocking {
        val payload = byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D, 0x0E)
        val responseParams = intArrayToLeBytes(intArrayOf(0x1234, 0x5678))
        val transport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_DATA, 0x1001, 0, payload))
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_OK,
                    0,
                    responseParams
                )
            )
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val response = session.execute(operationCode = 0x1001)

        assertEquals(PtpConstants.RESPONSE_OK, response.code)
        assertArrayEquals(payload, response.data)
        assertArrayEquals(intArrayOf(0x1234, 0x5678), response.params)
    }

    @Test
    fun execute_sendsDataOutContainerAfterCommand() = runBlocking {
        val dataOut = byteArrayOf(0x42, 0x01, 0x00, 0x00)
        val transport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val response = session.execute(operationCode = 0x1016, 0x500F, dataOut = dataOut)

        assertEquals(PtpConstants.RESPONSE_OK, response.code)
        assertEquals(2, transport.writtenPackets.size)
        assertArrayEquals(
            buildContainer(PtpConstants.CONTAINER_DATA, 0x1016, 0, dataOut),
            transport.writtenPackets[1]
        )
    }

    @Test
    fun execute_reassemblesFragmentedHeaderAndPayload() = runBlocking {
        val payload = ByteArray(100) { (it * 3).toByte() }
        val dataContainer = buildContainer(PtpConstants.CONTAINER_DATA, 0x1001, 0, payload)
        val responseContainer =
            buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0)

        val transport = FakePtpTransport().apply {
            // Chia nhỏ cả header 12 byte (4 + 3 + 5) và thân Data (từng 17 byte)
            enqueue(dataContainer.copyOfRange(0, 4))
            enqueue(dataContainer.copyOfRange(4, 7))
            enqueue(dataContainer.copyOfRange(7, 12))
            var offset = 12
            while (offset < dataContainer.size) {
                val end = minOf(offset + 17, dataContainer.size)
                enqueue(dataContainer.copyOfRange(offset, end))
                offset = end
            }
            // Chia nhỏ cả gói Response (5 + 7 byte)
            enqueue(responseContainer.copyOfRange(0, 5))
            enqueue(responseContainer.copyOfRange(5, responseContainer.size))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val response = session.execute(operationCode = 0x1001)

        assertEquals(PtpConstants.RESPONSE_OK, response.code)
        assertArrayEquals(payload, response.data)
    }

    @Test
    fun execute_skipsZeroLengthPacketsBetweenContainers() = runBlocking {
        val payload = byteArrayOf(1, 2, 3, 4)
        val transport = FakePtpTransport().apply {
            // ZLP trước Data và ZLP giữa Data với Response
            enqueue(ByteArray(0))
            enqueue(buildContainer(PtpConstants.CONTAINER_DATA, 0x1001, 0, payload))
            enqueue(ByteArray(0))
            enqueue(ByteArray(0))
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val response = session.execute(operationCode = 0x1001)

        assertEquals(PtpConstants.RESPONSE_OK, response.code)
        assertArrayEquals(payload, response.data)
    }

    @Test
    fun execute_throwsProtocolExceptionOnUnexpectedZeroPacketMidContainer() {
        val payload = ByteArray(20) { it.toByte() }
        val dataContainer = buildContainer(PtpConstants.CONTAINER_DATA, 0x1001, 0, payload)
        val transport = FakePtpTransport().apply {
            enqueue(dataContainer.copyOfRange(0, 16))
            enqueue(ByteArray(0)) // Đứt gánh giữa chừng khi mới có 16/32 byte
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        assertThrows(PtpProtocolException::class.java) {
            runBlocking { session.execute(operationCode = 0x1001) }
        }
    }

    @Test
    fun execute_throwsProtocolExceptionOnTooManyConsecutiveZlps() {
        val transport = FakePtpTransport().apply {
            repeat(5) { enqueue(ByteArray(0)) }
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        assertThrows(PtpProtocolException::class.java) {
            runBlocking { session.execute(operationCode = 0x1001) }
        }
    }

    @Test
    fun execute_handlesErrorResponseAndCustomOkCodes() = runBlocking {
        val transport = FakePtpTransport().apply {
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_DEVICE_BUSY,
                    0
                )
            )
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_SESSION_ALREADY_OPENED,
                    1
                )
            )
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val error = assertThrows(PtpProtocolException::class.java) {
            runBlocking { session.execute(operationCode = 0x100E) }
        }
        assertEquals(PtpConstants.RESPONSE_DEVICE_BUSY, error.responseCode)

        val okWhenAllowed = session.execute(
            operationCode = 0x1002,
            1,
            okCodes = setOf(PtpConstants.RESPONSE_OK, PtpConstants.RESPONSE_SESSION_ALREADY_OPENED)
        )
        assertEquals(PtpConstants.RESPONSE_SESSION_ALREADY_OPENED, okWhenAllowed.code)
    }

    @Test
    fun execute_rejectsMismatchedTransactionIdAndInvalidContainerType() {
        val badTxTransport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 99))
        }
        val badTxSession = PtpSession(badTxTransport, ioDispatcher = Dispatchers.Unconfined)
        assertThrows(PtpProtocolException::class.java) {
            runBlocking { badTxSession.execute(operationCode = 0x1001) }
        }

        val badTypeTransport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_EVENT, 0x4001, 0))
        }
        val badTypeSession = PtpSession(badTypeTransport, ioDispatcher = Dispatchers.Unconfined)
        assertThrows(PtpProtocolException::class.java) {
            runBlocking { badTypeSession.execute(operationCode = 0x1001) }
        }
    }

    @Test
    fun execute_serializesConcurrentCallsWithMutex() = runBlocking {
        val events = mutableListOf<String>()
        val transport = object : PtpTransport {
            private var lastTxId = 0

            override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
                val txId = readInt32Le(buffer, offset + 8)
                lastTxId = txId
                events.add("write:$txId")
                Thread.sleep(20)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
                events.add("read:$lastTxId")
                val response = buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_OK,
                    lastTxId
                )
                response.copyInto(buffer, offset)
                return response.size
            }

            override fun close() = Unit
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.IO)

        val results = listOf(
            async { session.execute(operationCode = 0x1001) },
            async { session.execute(operationCode = 0x1001) }
        ).awaitAll()

        assertEquals(setOf(0, 1), results.map { it.transactionId }.toSet())
        // Không được xen kẽ write:0, write:1, read:0, read:1
        assertEquals(
            listOf("write:0", "read:0", "write:1", "read:1"),
            events
        )
    }

    @Test
    fun resetTransactionId_restartsCounterAtZero() = runBlocking {
        val transport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        assertEquals(0, session.execute(0x1001).transactionId)
        session.resetTransactionId()
        assertEquals(0, session.execute(0x1002, 1).transactionId)
    }

    @Test
    fun execute_handlesHeaderChunkOverflowingIntoPayload() = runBlocking {
        val payload = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66)
        val dataContainer = buildContainer(PtpConstants.CONTAINER_DATA, 0x1001, 0, payload)
        val responseContainer =
            buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0)
        val transport = FakePtpTransport().apply {
            // Chunk 1: 6 byte đầu của header; Chunk 2: 6 byte cuối header + 3 byte đầu payload
            enqueue(dataContainer.copyOfRange(0, 6))
            enqueue(dataContainer.copyOfRange(6, 15))
            enqueue(dataContainer.copyOfRange(15, dataContainer.size))
            enqueue(responseContainer)
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val response = session.execute(operationCode = 0x1001)

        assertArrayEquals(payload, response.data)
    }

    @Test
    fun execute_rejectsInvalidContainerLengthOverflowMidHeaderZlpAndMalformedResponseParams() {
        // 1. totalLength < 12
        val tooShort = ByteArray(12).apply { writeInt32Le(this, 0, 8) }
        assertThrows(PtpProtocolException::class.java) {
            runBlocking {
                PtpSession(FakePtpTransport().apply { enqueue(tooShort) }, Dispatchers.Unconfined)
                    .execute(0x1001)
            }
        }

        // 2. Nhận thừa byte vượt totalLength
        val responseWithExtra = buildContainer(
            PtpConstants.CONTAINER_RESPONSE,
            PtpConstants.RESPONSE_OK,
            0
        ) + byteArrayOf(0x7F)
        assertThrows(PtpProtocolException::class.java) {
            runBlocking {
                PtpSession(
                    FakePtpTransport().apply { enqueue(responseWithExtra) },
                    Dispatchers.Unconfined
                ).execute(0x1001)
            }
        }

        // 3. ZLP xuất hiện giữa chừng khi đang đọc header
        val partialHeader = buildContainer(
            PtpConstants.CONTAINER_RESPONSE,
            PtpConstants.RESPONSE_OK,
            0
        ).copyOfRange(0, 6)
        assertThrows(PtpProtocolException::class.java) {
            runBlocking {
                PtpSession(
                    FakePtpTransport().apply {
                        enqueue(partialHeader)
                        enqueue(ByteArray(0))
                    },
                    Dispatchers.Unconfined
                ).execute(0x1001)
            }
        }

        // 4. Payload Response không phải bội số của 4 byte
        val malformedResponse = buildContainer(
            PtpConstants.CONTAINER_RESPONSE,
            PtpConstants.RESPONSE_OK,
            0,
            payload = byteArrayOf(1, 2, 3)
        )
        assertThrows(PtpProtocolException::class.java) {
            runBlocking {
                PtpSession(
                    FakePtpTransport().apply { enqueue(malformedResponse) },
                    Dispatchers.Unconfined
                ).execute(0x1001)
            }
        }
    }

    @Test
    fun openSession_resetsTransactionIdAndMarksSessionOpen() = runBlocking {
        val transport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        // Gửi 1 lệnh trước để tăng txId lên 1
        session.execute(PtpConstants.OPERATION_GET_DEVICE_INFO)

        session.openSession()

        assertTrue(session.isSessionOpen)
        val next = session.execute(PtpConstants.OPERATION_GET_DEVICE_INFO)
        assertEquals(1, next.transactionId)

        // Gói OpenSession: opcode 0x1002, txId=0, param0=1
        val openPacket = transport.writtenPackets[1]
        assertEquals(PtpConstants.OPERATION_OPEN_SESSION, readUInt16Le(openPacket, 6))
        assertEquals(0, readInt32Le(openPacket, 8))
        assertEquals(1, readInt32Le(openPacket, 12))
    }

    @Test
    fun openSession_recoversFromSessionAlreadyOpenedByClosingAndReopening() = runBlocking {
        val transport = FakePtpTransport().apply {
            // Lần 1: OpenSession(txId=0) -> 0x201E (SessionAlreadyOpened)
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_SESSION_ALREADY_OPENED,
                    0
                )
            )
            // Tự động CloseSession(txId=1) -> OK
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
            // Lần 2: OpenSession(txId=0) -> OK
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            // Lệnh tiếp theo phải dùng txId=1
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        session.openSession()

        assertTrue(session.isSessionOpen)
        assertEquals(3, transport.writtenPackets.size)
        assertEquals(PtpConstants.OPERATION_OPEN_SESSION, readUInt16Le(transport.writtenPackets[0], 6))
        assertEquals(0, readInt32Le(transport.writtenPackets[0], 8))
        assertEquals(PtpConstants.OPERATION_CLOSE_SESSION, readUInt16Le(transport.writtenPackets[1], 6))
        assertEquals(1, readInt32Le(transport.writtenPackets[1], 8))
        assertEquals(PtpConstants.OPERATION_OPEN_SESSION, readUInt16Le(transport.writtenPackets[2], 6))
        assertEquals(0, readInt32Le(transport.writtenPackets[2], 8))

        val followUp = session.execute(PtpConstants.OPERATION_GET_DEVICE_INFO)
        assertEquals(1, followUp.transactionId)
    }

    @Test
    fun openSession_throwsWhenSecondAttemptStillReturnsSessionAlreadyOpened() {
        val transport = FakePtpTransport().apply {
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_SESSION_ALREADY_OPENED,
                    0
                )
            )
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_SESSION_ALREADY_OPENED,
                    0
                )
            )
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        val error = assertThrows(PtpProtocolException::class.java) {
            runBlocking { session.openSession() }
        }
        assertEquals(PtpConstants.RESPONSE_SESSION_ALREADY_OPENED, error.responseCode)
        assertEquals(false, session.isSessionOpen)
    }

    @Test
    fun openSession_rejectsZeroSessionId() {
        val session = PtpSession(FakePtpTransport(), ioDispatcher = Dispatchers.Unconfined)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { session.openSession(sessionId = 0) }
        }
    }

    @Test
    fun closeSession_isIdempotentAndAcceptsSessionNotOpen() = runBlocking {
        val transport = FakePtpTransport().apply {
            enqueue(buildContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            enqueue(
                buildContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_SESSION_NOT_OPEN,
                    1
                )
            )
        }
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)

        // Chưa mở -> closeSession là no-op
        session.closeSession()
        assertEquals(0, transport.writtenPackets.size)

        session.openSession()
        assertTrue(session.isSessionOpen)

        session.closeSession()
        assertEquals(false, session.isSessionOpen)
        assertEquals(2, transport.writtenPackets.size)
        assertEquals(PtpConstants.OPERATION_CLOSE_SESSION, readUInt16Le(transport.writtenPackets[1], 6))

        // Gọi lại lần 2 -> no-op
        session.closeSession()
        assertEquals(2, transport.writtenPackets.size)
    }

    @Test
    fun close_closesUnderlyingTransport() {
        val transport = FakePtpTransport()
        val session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined)
        session.close()
        assertTrue(transport.closed)
    }

    private class FakePtpTransport : PtpTransport {
        val writtenPackets = mutableListOf<ByteArray>()
        private val readQueue = ArrayDeque<ByteArray>()
        var closed: Boolean = false
            private set

        fun enqueue(chunk: ByteArray) {
            readQueue.addLast(chunk)
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            writtenPackets.add(buffer.copyOfRange(offset, offset + length))
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val next = readQueue.removeFirstOrNull()
                ?: throw PtpTransportException("Không còn dữ liệu giả để đọc")
            if (next.size > length) {
                throw PtpTransportException("Chunk giả (${next.size}) lớn hơn buffer ($length)")
            }
            next.copyInto(buffer, destinationOffset = offset)
            return next.size
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        fun buildContainer(
            type: Int,
            code: Int,
            transactionId: Int,
            payload: ByteArray = ByteArray(0)
        ): ByteArray {
            val total = PtpConstants.HEADER_SIZE + payload.size
            val bytes = ByteArray(total)
            writeInt32Le(bytes, 0, total)
            writeUInt16Le(bytes, 4, type)
            writeUInt16Le(bytes, 6, code)
            writeInt32Le(bytes, 8, transactionId)
            payload.copyInto(bytes, destinationOffset = PtpConstants.HEADER_SIZE)
            return bytes
        }

        fun intArrayToLeBytes(values: IntArray): ByteArray {
            val bytes = ByteArray(values.size * 4)
            values.forEachIndexed { index, value ->
                writeInt32Le(bytes, index * 4, value)
            }
            return bytes
        }
    }
}

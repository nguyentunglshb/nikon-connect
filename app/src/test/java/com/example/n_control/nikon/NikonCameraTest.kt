package com.example.n_control.nikon

import com.example.n_control.ptp.DeviceInfoParserTest
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.ptp.validateTransferBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NikonCameraTest {

    @Test
    fun getDeviceInfo_executesGetDeviceInfoOperationAndParsesResponse() = runBlocking {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(0x1001, 0x1002, 0x9201),
            manufacturer = "Nikon Corporation",
            model = "Zf",
            deviceVersion = "V2.00",
            serialNumber = "3009999"
        )
        val transport = QueueTransport().apply {
            enqueue(
                encodeContainer(
                    type = PtpConstants.CONTAINER_DATA,
                    code = PtpConstants.OPERATION_GET_DEVICE_INFO,
                    txId = 0,
                    payload = payload
                )
            )
            enqueue(
                encodeContainer(
                    type = PtpConstants.CONTAINER_RESPONSE,
                    code = PtpConstants.RESPONSE_OK,
                    txId = 0
                )
            )
        }

        val camera = NikonCamera(PtpSession(transport, ioDispatcher = Dispatchers.Unconfined))
        val info = camera.getDeviceInfo()

        assertEquals(1, transport.written.size)
        // Kiểm tra opcode trong Command container là 0x1001 (little-endian: 0x01, 0x10 tại byte 6..7)
        val command = transport.written[0]
        assertEquals(PtpConstants.HEADER_SIZE, command.size)
        val opCode = (command[6].toInt() and 0xFF) or ((command[7].toInt() and 0xFF) shl 8)
        assertEquals(PtpConstants.OPERATION_GET_DEVICE_INFO, opCode)

        assertEquals("Nikon Corporation", info.manufacturer)
        assertEquals("Zf", info.model)
        assertEquals("V2.00", info.deviceVersion)
        assertEquals("3009999", info.serialNumber)
        assertTrue(0x9201 in info.operationsSupported)
    }

    @Test
    fun getDeviceInfo_throwsProtocolExceptionWhenDataPhaseMissing() {
        val transport = QueueTransport().apply {
            enqueue(
                encodeContainer(
                    type = PtpConstants.CONTAINER_RESPONSE,
                    code = PtpConstants.RESPONSE_OK,
                    txId = 0
                )
            )
        }
        val camera = NikonCamera(PtpSession(transport, ioDispatcher = Dispatchers.Unconfined))

        assertThrows(PtpProtocolException::class.java) {
            runBlocking { camera.getDeviceInfo() }
        }
    }

    @Test
    fun openAndCloseSession_updatesSessionState() = runBlocking {
        val transport = QueueTransport().apply {
            enqueue(
                encodeContainer(
                    type = PtpConstants.CONTAINER_RESPONSE,
                    code = PtpConstants.RESPONSE_OK,
                    txId = 0
                )
            )
            enqueue(
                encodeContainer(
                    type = PtpConstants.CONTAINER_RESPONSE,
                    code = PtpConstants.RESPONSE_OK,
                    txId = 1
                )
            )
        }
        val camera = NikonCamera(PtpSession(transport, ioDispatcher = Dispatchers.Unconfined))

        assertEquals(false, camera.isSessionOpen)
        camera.openSession()
        assertTrue(camera.isSessionOpen)
        camera.closeSession()
        assertEquals(false, camera.isSessionOpen)
    }

    private class QueueTransport : PtpTransport {
        val written = mutableListOf<ByteArray>()
        private val queue = ArrayDeque<ByteArray>()

        fun enqueue(bytes: ByteArray) {
            queue.addLast(bytes)
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            written.add(buffer.copyOfRange(offset, offset + length))
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val next = queue.removeFirstOrNull()
                ?: throw PtpTransportException("Không còn dữ liệu để đọc")
            next.copyInto(buffer, destinationOffset = offset)
            return next.size
        }

        override fun close() = Unit
    }

    private companion object {
        fun encodeContainer(
            type: Int,
            code: Int,
            txId: Int,
            payload: ByteArray = ByteArray(0)
        ): ByteArray {
            val total = PtpConstants.HEADER_SIZE + payload.size
            val out = ByteArray(total)
            out[0] = (total and 0xFF).toByte()
            out[1] = ((total ushr 8) and 0xFF).toByte()
            out[2] = ((total ushr 16) and 0xFF).toByte()
            out[3] = ((total ushr 24) and 0xFF).toByte()
            out[4] = (type and 0xFF).toByte()
            out[5] = ((type ushr 8) and 0xFF).toByte()
            out[6] = (code and 0xFF).toByte()
            out[7] = ((code ushr 8) and 0xFF).toByte()
            out[8] = (txId and 0xFF).toByte()
            out[9] = ((txId ushr 8) and 0xFF).toByte()
            out[10] = ((txId ushr 16) and 0xFF).toByte()
            out[11] = ((txId ushr 24) and 0xFF).toByte()
            payload.copyInto(out, destinationOffset = PtpConstants.HEADER_SIZE)
            return out
        }
    }
}

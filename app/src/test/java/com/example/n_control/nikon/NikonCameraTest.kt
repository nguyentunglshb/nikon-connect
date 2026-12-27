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

    @Test
    fun capture_usesNikonCaptureInMediaAndPollsDeviceReadyUntilOk() = runBlocking {
        val transport = QueueTransport().apply {
            // OpenSession (txId = 0)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            // InitiateCaptureRecInMedia (txId = 1)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
            // DeviceReady #1 -> Busy (txId = 2)
            enqueue(
                encodeContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_DEVICE_BUSY,
                    2
                )
            )
            // DeviceReady #2 -> Busy (txId = 3)
            enqueue(
                encodeContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_DEVICE_BUSY,
                    3
                )
            )
            // DeviceReady #3 -> OK (txId = 4)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 4))
        }
        var pollDelays = 0
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = { pollDelays++ }
        )

        camera.capture(autofocus = true)

        assertTrue(camera.isSessionOpen)
        assertEquals(2, pollDelays)
        assertEquals(5, transport.written.size)
        assertEquals(
            NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA,
            readU16(transport.written[1], 6)
        )
        assertEquals(NikonCamera.CAPTURE_AF_ENABLED, readI32(transport.written[1], 12))
        assertEquals(NikonCamera.CAPTURE_TARGET_MEDIA, readI32(transport.written[1], 16))
        assertEquals(NikonCamera.OPERATION_DEVICE_READY, readU16(transport.written[2], 6))
        assertEquals(NikonCamera.OPERATION_DEVICE_READY, readU16(transport.written[4], 6))
    }

    @Test
    fun capture_fallsBackToStandardInitiateCaptureWhenNikonOpcodeUnsupported() = runBlocking {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                PtpConstants.OPERATION_INITIATE_CAPTURE
            )
        )
        val transport = QueueTransport().apply {
            // GetDeviceInfo (txId = 0)
            enqueue(
                encodeContainer(
                    PtpConstants.CONTAINER_DATA,
                    PtpConstants.OPERATION_GET_DEVICE_INFO,
                    0,
                    payload
                )
            )
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            // OpenSession (txId = 0)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            // Standard InitiateCapture (txId = 1)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
        }
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = {}
        )

        camera.getDeviceInfo()
        camera.capture(autofocus = false)

        assertEquals(3, transport.written.size)
        assertEquals(PtpConstants.OPERATION_INITIATE_CAPTURE, readU16(transport.written[2], 6))
        assertEquals(0, readI32(transport.written[2], 12))
        assertEquals(0, readI32(transport.written[2], 16))
    }

    @Test
    fun capture_withAutofocusDisabledSendsNoAfParam() = runBlocking {
        val transport = QueueTransport().apply {
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 2))
        }
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = {}
        )

        camera.capture(autofocus = false)

        assertEquals(
            NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA,
            readU16(transport.written[1], 6)
        )
        assertEquals(NikonCamera.CAPTURE_AF_DISABLED, readI32(transport.written[1], 12))
        assertEquals(NikonCamera.CAPTURE_TARGET_MEDIA, readI32(transport.written[1], 16))
    }

    @Test
    fun waitUntilReady_throwsImmediatelyOnNonBusyError() {
        val transport = QueueTransport().apply {
            enqueue(
                encodeContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_GENERAL_ERROR,
                    0
                )
            )
        }
        var delayCalls = 0
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = { delayCalls++ }
        )

        val error = assertThrows(PtpProtocolException::class.java) {
            runBlocking { camera.waitUntilReady(timeoutMs = 5_000, pollIntervalMs = 100) }
        }
        assertEquals(PtpConstants.RESPONSE_GENERAL_ERROR, error.responseCode)
        assertEquals(0, delayCalls)
    }

    @Test
    fun liveViewLifecycle_startsGrabsFrameWithBusyRetryAndEnds() = runBlocking {
        val rawFrame = ByteArray(384) + byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()
        )
        val transport = QueueTransport().apply {
            // OpenSession (txId = 0)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0))
            // StartLiveView (txId = 1)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1))
            // DeviceReady (txId = 2)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 2))
            // GetLiveViewImg #1 -> DeviceBusy (txId = 3)
            enqueue(
                encodeContainer(
                    PtpConstants.CONTAINER_RESPONSE,
                    PtpConstants.RESPONSE_DEVICE_BUSY,
                    3
                )
            )
            // GetLiveViewImg #2 -> Data + OK (txId = 4)
            enqueue(
                encodeContainer(
                    PtpConstants.CONTAINER_DATA,
                    NikonCamera.OPERATION_GET_LIVE_VIEW_IMG,
                    4,
                    rawFrame
                )
            )
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 4))
            // EndLiveView (txId = 5)
            enqueue(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 5))
        }
        var retries = 0
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = { retries++ }
        )

        camera.startLiveView()
        assertTrue(camera.isLiveViewActive)

        val frame = camera.getLiveViewImage()
        assertEquals(rawFrame.size, frame.size)
        assertEquals(1, retries)

        camera.endLiveView()
        assertEquals(false, camera.isLiveViewActive)
        assertEquals(NikonCamera.OPERATION_START_LIVE_VIEW, readU16(transport.written[1], 6))
        assertEquals(NikonCamera.OPERATION_GET_LIVE_VIEW_IMG, readU16(transport.written[3], 6))
        assertEquals(NikonCamera.OPERATION_END_LIVE_VIEW, readU16(transport.written[5], 6))
    }

    @Test
    fun getLiveViewImage_throwsDeviceBusyAfterMaxRetries() {
        val transport = QueueTransport().apply {
            repeat(3) { tx ->
                enqueue(
                    encodeContainer(
                        PtpConstants.CONTAINER_RESPONSE,
                        PtpConstants.RESPONSE_DEVICE_BUSY,
                        tx
                    )
                )
            }
        }
        var retries = 0
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = { retries++ }
        )

        val error = assertThrows(PtpProtocolException::class.java) {
            runBlocking { camera.getLiveViewImage(maxBusyRetries = 2, retryDelayMs = 10) }
        }
        assertEquals(PtpConstants.RESPONSE_DEVICE_BUSY, error.responseCode)
        assertEquals(2, retries)
    }

    @Test
    fun waitUntilReady_throwsDeviceBusyOnTimeout() {
        val fakeTime = kotlin.time.TestTimeSource()
        val transport = QueueTransport().apply {
            repeat(4) { tx ->
                enqueue(
                    encodeContainer(
                        PtpConstants.CONTAINER_RESPONSE,
                        PtpConstants.RESPONSE_DEVICE_BUSY,
                        tx
                    )
                )
            }
        }
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = { ms -> fakeTime += kotlin.time.Duration.Companion.run { ms.milliseconds } },
            timeSource = fakeTime
        )

        val error = assertThrows(PtpProtocolException::class.java) {
            runBlocking { camera.waitUntilReady(timeoutMs = 200, pollIntervalMs = 100) }
        }
        assertEquals(PtpConstants.RESPONSE_DEVICE_BUSY, error.responseCode)
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readI32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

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

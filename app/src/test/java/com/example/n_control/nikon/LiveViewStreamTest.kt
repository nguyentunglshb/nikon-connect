package com.example.n_control.nikon

import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.ptp.validateTransferBounds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveViewStreamTest {

    @Test
    fun liveViewFrames_startsAndStopsLiveViewAndEmitsValidJpegSlices() = runBlocking {
        val transport = DynamicLiveViewTransport(
            frames = listOf(
                makeNikonFrame(markerByte = 0x11),
                makeNikonFrame(markerByte = 0x22),
                makeNikonFrame(markerByte = 0x33)
            )
        )
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = {}
        )

        val frames = camera.liveViewFrames(autoManageLiveView = true).take(2).toList()

        assertEquals(2, frames.size)
        assertEquals(1L, frames[0].sequenceNumber)
        assertEquals(2L, frames[1].sequenceNumber)
        assertEquals(32, frames[0].jpegSlice.headerSize)
        assertEquals(0x11, frames[0].extractJpegBytes()[4].toInt() and 0xFF)
        assertEquals(0x22, frames[1].extractJpegBytes()[4].toInt() and 0xFF)
        assertEquals(false, camera.isLiveViewActive)

        // Xác nhận thứ tự lệnh: OpenSession -> StartLiveView -> DeviceReady -> GetLiveViewImg... -> EndLiveView
        assertEquals(PtpConstants.OPERATION_OPEN_SESSION, transport.recordedOpCodes[0])
        assertEquals(NikonCamera.OPERATION_START_LIVE_VIEW, transport.recordedOpCodes[1])
        assertEquals(NikonCamera.OPERATION_DEVICE_READY, transport.recordedOpCodes[2])
        assertEquals(NikonCamera.OPERATION_END_LIVE_VIEW, transport.recordedOpCodes.last())
    }

    @Test
    fun liveViewFrames_dropsOldFramesWhenCollectorIsSlow() = runBlocking {
        val tenthFrameEmitted = CompletableDeferred<Unit>()
        val collectorFinished = java.util.concurrent.CountDownLatch(1)
        val totalFrames = 10
        val transport = DynamicLiveViewTransport(
            frames = List(totalFrames) { idx -> makeNikonFrame(markerByte = idx + 1) },
            onExhausted = {
                // Producer đã đọc và emit xong khung #10 rồi mới quay lại xin khung #11
                tenthFrameEmitted.complete(Unit)
                collectorFinished.await(2, java.util.concurrent.TimeUnit.SECONDS)
            }
        )
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.IO),
            delayFn = {}
        )
        camera.openSession()
        camera.startLiveView()

        val received = mutableListOf<LiveViewFrame>()
        try {
            camera.liveViewFrames(autoManageLiveView = false).take(2).collect { frame ->
                received.add(frame)
                if (received.size == 1) {
                    // Giả lập UI vẽ khung #1 chậm cho đến khi producer đã đẩy khung #10 vào buffer
                    tenthFrameEmitted.await()
                } else if (received.size == 2) {
                    collectorFinished.countDown()
                }
            }
        } finally {
            collectorFinished.countDown()
        }

        // Xác định 100%: khung #2..#9 bị drop-oldest, collector chỉ nhận #1 và khung mới nhất #10
        assertEquals(2, received.size)
        assertEquals(1L, received[0].sequenceNumber)
        assertEquals(totalFrames.toLong(), received[1].sequenceNumber)
        assertEquals(totalFrames, received[1].extractJpegBytes()[4].toInt() and 0xFF)
    }

    @Test
    fun liveViewFrames_skipsTransientMalformedFramesAndResetsCounter() = runBlocking {
        val good1 = makeNikonFrame(markerByte = 0xA1)
        val corrupted = ByteArray(64) { 0x00 } // Không có SOI FF D8 FF
        val good2 = makeNikonFrame(markerByte = 0xA2)

        // corrupted -> good1 (reset counter về 0) -> corrupted -> good2: đều nằm trong giới hạn 1 lỗi liên tiếp
        val transport = DynamicLiveViewTransport(
            frames = listOf(corrupted, good1, corrupted, good2)
        )
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = {}
        )

        val frames = camera.liveViewFrames(maxConsecutiveMalformedFrames = 1).take(2).toList()

        assertEquals(2, frames.size)
        assertArrayEquals(good1.copyOfRange(32, good1.size), frames[0].extractJpegBytes())
        assertArrayEquals(good2.copyOfRange(32, good2.size), frames[1].extractJpegBytes())

        // 2 khung hỏng liên tiếp vượt giới hạn maxConsecutiveMalformedFrames = 1 -> ném PtpProtocolException
        val alwaysBrokenTransport = DynamicLiveViewTransport(
            frames = listOf(corrupted, corrupted, corrupted)
        )
        val brokenCamera = NikonCamera(
            session = PtpSession(alwaysBrokenTransport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = {}
        )
        assertThrows(PtpProtocolException::class.java) {
            runBlocking {
                brokenCamera.liveViewFrames(maxConsecutiveMalformedFrames = 1).toList()
            }
        }
        Unit
    }

    @Test
    fun liveViewFrames_throttlesWhenMinFrameIntervalSet() = runBlocking {
        val transport = DynamicLiveViewTransport(
            frames = listOf(
                makeNikonFrame(markerByte = 0x01),
                makeNikonFrame(markerByte = 0x02)
            )
        )
        val recordedDelays = mutableListOf<Long>()
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = { ms -> recordedDelays.add(ms) },
            timeSource = kotlin.time.TestTimeSource()
        )

        val frames = camera.liveViewFrames(minFrameIntervalMs = 33L).take(2).toList()

        assertEquals(2, frames.size)
        assertTrue(recordedDelays.isNotEmpty())
        assertTrue(recordedDelays.all { it == 33L })
    }

    @Test
    fun liveViewFrames_doesNotCallEndLiveViewAfterTransportFailure() {
        val transport = DynamicLiveViewTransport(
            frames = listOf(makeNikonFrame(markerByte = 0x01)),
            throwTransportWhenExhausted = true
        )
        val camera = NikonCamera(
            session = PtpSession(transport, ioDispatcher = Dispatchers.Unconfined),
            delayFn = {}
        )

        assertThrows(PtpTransportException::class.java) {
            runBlocking {
                camera.liveViewFrames(autoManageLiveView = true).toList()
            }
        }
        assertEquals(false, camera.isLiveViewActive)
        assertTrue(NikonCamera.OPERATION_END_LIVE_VIEW !in transport.recordedOpCodes)
    }

    @Test
    fun fpsTracker_computesSlidingWindowFpsAndResets() {
        val tracker = LiveViewFpsTracker(windowMs = 1_000L)

        assertEquals(1.0, tracker.recordFrame(1_000L), 0.001)
        assertEquals(2.0, tracker.recordFrame(1_200L), 0.001)
        assertEquals(3.0, tracker.recordFrame(1_500L), 0.001)
        // Tại t = 2_000L, khung lúc 1_000L đã rơi khỏi cửa sổ (cutoff = 1_000L) -> còn 3 khung (1200, 1500, 2000)
        assertEquals(3.0, tracker.recordFrame(2_000L), 0.001)

        tracker.reset()
        assertEquals(1.0, tracker.recordFrame(5_000L), 0.001)
    }

    /**
     * Transport giả phản hồi động theo opcode gửi lên, phù hợp kiểm thử vòng lặp Flow nhiều khung.
     */
    private class DynamicLiveViewTransport(
        private val frames: List<ByteArray>,
        private val onExhausted: () -> Unit = {},
        private val throwTransportWhenExhausted: Boolean = false
    ) : PtpTransport {
        val recordedOpCodes = mutableListOf<Int>()
        private val responseQueue = ArrayDeque<ByteArray>()
        private var servedFrames = 0

        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val opCode = (buffer[offset + 6].toInt() and 0xFF) or
                ((buffer[offset + 7].toInt() and 0xFF) shl 8)
            val txId = (buffer[offset + 8].toInt() and 0xFF) or
                ((buffer[offset + 9].toInt() and 0xFF) shl 8) or
                ((buffer[offset + 10].toInt() and 0xFF) shl 16) or
                ((buffer[offset + 11].toInt() and 0xFF) shl 24)
            recordedOpCodes.add(opCode)

            when (opCode) {
                NikonCamera.OPERATION_GET_LIVE_VIEW_IMG -> {
                    if (servedFrames >= frames.size) {
                        onExhausted()
                        if (throwTransportWhenExhausted) {
                            throw PtpTransportException("Simulated cable unplug")
                        }
                        val last = frames.last()
                        enqueueDataAndOk(opCode, txId, last)
                    } else {
                        val nextFrame = frames[servedFrames++]
                        enqueueDataAndOk(opCode, txId, nextFrame)
                    }
                }
                else -> {
                    responseQueue.addLast(
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId)
                    )
                }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val next = responseQueue.removeFirstOrNull()
                ?: throw PtpTransportException("No response queued")
            next.copyInto(buffer, destinationOffset = offset)
            return next.size
        }

        override fun close() = Unit

        private fun enqueueDataAndOk(opCode: Int, txId: Int, payload: ByteArray) {
            responseQueue.addLast(
                encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, payload)
            )
            responseQueue.addLast(
                encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId)
            )
        }
    }

    private companion object {
        fun makeNikonFrame(markerByte: Int): ByteArray {
            val header = ByteArray(32)
            val jpeg = byteArrayOf(
                0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
                markerByte.toByte(), 0x00,
                0xFF.toByte(), 0xD9.toByte()
            )
            return header + jpeg
        }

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

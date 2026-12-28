package com.example.n_control.viewmodel

import com.example.n_control.ptp.DeviceInfoParserTest
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.ptp.validateTransferBounds
import com.example.n_control.usb.UsbCameraDevice
import com.example.n_control.usb.UsbCameraPort
import com.example.n_control.usb.UsbEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionViewModelTest {

    private val zfDevice = UsbCameraDevice(
        deviceId = 42,
        deviceName = "/dev/bus/usb/001/002",
        vendorId = 0x04B0,
        productId = 0x0454,
        productName = "Nikon Zf"
    )

    @Test
    fun init_staysDisconnectedWhenNoCameraAttached() {
        val port = FakeUsbCameraPort()
        val viewModel = createViewModel(port)

        assertEquals(ConnectionState.Disconnected, viewModel.state.value)
        assertEquals(0, port.permissionRequests.size)
    }

    @Test
    fun init_connectsAutomaticallyWhenCameraAttachedAndPermitted() {
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true
        )
        val viewModel = createViewModel(port)

        val state = viewModel.state.value
        assertTrue(state is ConnectionState.Connected)
        state as ConnectionState.Connected
        assertEquals("Nikon Zf", state.deviceName)
        assertEquals("Zf", state.deviceInfo.model)
        assertEquals("V2.00", state.deviceInfo.deviceVersion)
    }

    @Test
    fun permissionFlow_requestsPermissionAndConnectsWhenGranted() {
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = false
        )
        val viewModel = createViewModel(port)

        assertEquals(ConnectionState.WaitingPermission("Nikon Zf"), viewModel.state.value)
        assertEquals(listOf(zfDevice), port.permissionRequests)

        port.permitted = true
        port.emit(UsbEvent.PermissionResult(zfDevice, granted = true))

        val state = viewModel.state.value
        assertTrue(state is ConnectionState.Connected)
        assertEquals("Zf", (state as ConnectionState.Connected).deviceInfo.model)
    }

    @Test
    fun permissionFlow_reportsErrorWhenDenied() {
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = false
        )
        val viewModel = createViewModel(port)

        port.emit(UsbEvent.PermissionResult(zfDevice, granted = false))

        assertEquals(
            ConnectionState.Error(ConnectionErrorReason.PERMISSION_DENIED),
            viewModel.state.value
        )
    }

    @Test
    fun attachDetachLoop_repeatedFiveTimesClosesAllTransportsCleanly() {
        val port = FakeUsbCameraPort(permitted = true)
        val viewModel = createViewModel(port)

        repeat(5) {
            port.currentDevice = zfDevice
            port.emit(UsbEvent.Attached(zfDevice))
            assertTrue(viewModel.state.value is ConnectionState.Connected)

            port.currentDevice = null
            port.emit(UsbEvent.Detached(zfDevice))
            assertEquals(ConnectionState.Disconnected, viewModel.state.value)
        }

        assertEquals(5, port.openedTransports.size)
        assertTrue(port.openedTransports.all { it.closed })
        // Rút cáp đột ngột (Detached) không được gửi CloseSession tránh chờ timeout
        port.openedTransports.forEach { transport ->
            val opCodes = transport.writtenPackets.map { packet ->
                (packet[6].toInt() and 0xFF) or ((packet[7].toInt() and 0xFF) shl 8)
            }
            assertEquals(
                listOf(
                    PtpConstants.OPERATION_GET_DEVICE_INFO,
                    PtpConstants.OPERATION_OPEN_SESSION
                ),
                opCodes
            )
        }
    }

    @Test
    fun openTransportFailure_setsUsbOpenFailedError() {
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            openFailure = PtpTransportException("Claim interface failed")
        )
        val viewModel = createViewModel(port)

        val state = viewModel.state.value
        assertTrue(state is ConnectionState.Error)
        state as ConnectionState.Error
        assertEquals(ConnectionErrorReason.USB_OPEN_FAILED, state.reason)
        assertEquals("Claim interface failed", state.detail)
    }

    @Test
    fun protocolFailure_setsProtocolErrorAndClosesTransport() {
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                // Trả RESPONSE_OK nhưng thiếu Data phase -> PtpProtocolException
                ScriptedTransport(
                    listOf(
                        encodeContainer(
                            type = PtpConstants.CONTAINER_RESPONSE,
                            code = PtpConstants.RESPONSE_OK,
                            txId = 0
                        )
                    )
                )
            }
        )
        val viewModel = createViewModel(port)

        val state = viewModel.state.value
        assertTrue(state is ConnectionState.Error)
        assertEquals(ConnectionErrorReason.PROTOCOL_ERROR, (state as ConnectionState.Error).reason)
        assertEquals(1, port.openedTransports.size)
        assertTrue(port.openedTransports.single().closed)
    }

    @Test
    fun capturePhoto_updatesStatusToSucceededWhenReady() {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY
            )
        )
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        // GetDeviceInfo (txId=0)
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            payload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // OpenSession (txId=0)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // Capture (txId=1)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1),
                        // DeviceReady (txId=2)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 2)
                    )
                )
            }
        )
        val viewModel = createViewModel(port)
        assertTrue(viewModel.state.value is ConnectionState.Connected)

        viewModel.capturePhoto()

        val state = viewModel.state.value as ConnectionState.Connected
        assertEquals(CaptureStatus.Succeeded(shotCount = 1), state.captureStatus)
        assertEquals(1, state.shotCount)
    }

    @Test
    fun setAutofocusFalse_usesNoAfParamOnCaptureAndIncrementsShotCount() {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY
            )
        )
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            payload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // Capture #1 (txId=1) + DeviceReady (txId=2)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 2),
                        // Capture #2 (txId=3) + DeviceReady (txId=4)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 3),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 4)
                    )
                )
            }
        )
        val viewModel = createViewModel(port)
        viewModel.setAutofocus(false)

        viewModel.capturePhoto()
        viewModel.capturePhoto()

        val state = viewModel.state.value as ConnectionState.Connected
        assertEquals(false, state.autofocusEnabled)
        assertEquals(2, state.shotCount)
        assertEquals(CaptureStatus.Succeeded(shotCount = 2), state.captureStatus)

        val capturePacket = port.openedTransports.single().writtenPackets[2]
        val afParam = (capturePacket[12].toInt() and 0xFF) or
            ((capturePacket[13].toInt() and 0xFF) shl 8) or
            ((capturePacket[14].toInt() and 0xFF) shl 16) or
            ((capturePacket[15].toInt() and 0xFF) shl 24)
        assertEquals(com.example.n_control.nikon.NikonCamera.CAPTURE_AF_DISABLED, afParam)
    }

    @Test
    fun capturePhoto_setsFailedStatusOnProtocolErrorWithoutDisconnecting() {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA
            )
        )
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            payload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // Máy báo lỗi (ví dụ OutOfFocus / GeneralError)
                        encodeContainer(
                            PtpConstants.CONTAINER_RESPONSE,
                            PtpConstants.RESPONSE_GENERAL_ERROR,
                            1
                        )
                    )
                )
            }
        )
        val viewModel = createViewModel(port)

        viewModel.capturePhoto()

        val state = viewModel.state.value as ConnectionState.Connected
        val failed = state.captureStatus as CaptureStatus.Failed
        assertEquals(CaptureErrorReason.PROTOCOL_ERROR, failed.reason)
        assertEquals(0, state.shotCount)
    }

    @Test
    fun capturePhoto_mapsDeviceBusyResponseToDeviceBusyReason() {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA
            )
        )
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            payload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        encodeContainer(
                            PtpConstants.CONTAINER_RESPONSE,
                            PtpConstants.RESPONSE_DEVICE_BUSY,
                            1
                        )
                    )
                )
            }
        )
        val viewModel = createViewModel(port)

        viewModel.capturePhoto()

        val state = viewModel.state.value as ConnectionState.Connected
        val failed = state.captureStatus as CaptureStatus.Failed
        assertEquals(CaptureErrorReason.DEVICE_BUSY, failed.reason)
    }

    @Test
    fun capturePhoto_transportFailureTransitionsToUsbOpenFailedAndClosesTransport() {
        val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA
            )
        )
        // Chỉ có đủ dữ liệu cho GetDeviceInfo và OpenSession -> lệnh capture sẽ đọc thiếu và ném PtpTransportException
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            payload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0)
                    )
                )
            }
        )
        val viewModel = createViewModel(port)

        viewModel.capturePhoto()

        val state = viewModel.state.value as ConnectionState.Error
        assertEquals(ConnectionErrorReason.USB_OPEN_FAILED, state.reason)
        assertTrue(port.openedTransports.single().closed)
    }

    @Test
    fun liveViewFlow_togglesAndSavesInspectedFrame() {
        val deviceInfoPayload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_START_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_END_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_GET_LIVE_VIEW_IMG,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY
            )
        )
        val rawFrame = ByteArray(64) + byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()
        )
        val savedFrames = mutableListOf<ByteArray>()
        val fakeStore = com.example.n_control.usb.LiveViewFrameStore { bytes ->
            savedFrames.add(bytes)
            "/sdcard/Android/data/com.example.n_control/files/liveview/zf_liveview_1.bin"
        }

        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        // GetDeviceInfo (txId=0)
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            deviceInfoPayload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // OpenSession (txId=0)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // StartLiveView (txId=1) + DeviceReady (txId=2)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 2),
                        // GetLiveViewImg (txId=3)
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            com.example.n_control.nikon.NikonCamera.OPERATION_GET_LIVE_VIEW_IMG,
                            3,
                            rawFrame
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 3),
                        // EndLiveView (txId=4)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 4)
                    )
                )
            }
        )
        val viewModel = ConnectionViewModel(
            usbPort = port,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            frameStore = fakeStore
        )

        viewModel.toggleLiveView()
        var state = viewModel.state.value as ConnectionState.Connected
        assertTrue(state.liveViewActive)

        viewModel.grabLiveViewFrame()
        state = viewModel.state.value as ConnectionState.Connected
        val saved = state.liveViewStatus as LiveViewStatus.FrameSaved
        assertEquals(68, saved.summary.totalBytes)
        assertEquals(64, saved.summary.jpegStartOffset)
        assertEquals(1, savedFrames.size)
        assertTrue(saved.filePath.endsWith("zf_liveview_1.bin"))

        viewModel.toggleLiveView()
        state = viewModel.state.value as ConnectionState.Connected
        assertEquals(false, state.liveViewActive)
    }

    @Test
    fun disconnectWhileLiveViewActive_endsLiveViewBeforeClosingSession() {
        val deviceInfoPayload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_START_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_END_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY
            )
        )
        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            transportFactory = {
                ScriptedTransport(
                    listOf(
                        encodeContainer(
                            PtpConstants.CONTAINER_DATA,
                            PtpConstants.OPERATION_GET_DEVICE_INFO,
                            0,
                            deviceInfoPayload
                        ),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 0),
                        // StartLiveView (txId=1) + DeviceReady (txId=2)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 1),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 2),
                        // EndLiveView (txId=3) + CloseSession (txId=4)
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 3),
                        encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, 4)
                    )
                )
            }
        )
        val viewModel = createViewModel(port)
        viewModel.toggleLiveView()
        assertTrue((viewModel.state.value as ConnectionState.Connected).liveViewActive)

        viewModel.disconnect()

        assertEquals(ConnectionState.Disconnected, viewModel.state.value)
        val opCodes = port.openedTransports.single().writtenPackets.map { packet ->
            (packet[6].toInt() and 0xFF) or ((packet[7].toInt() and 0xFF) shl 8)
        }
        assertEquals(
            listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_START_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY,
                com.example.n_control.nikon.NikonCamera.OPERATION_END_LIVE_VIEW,
                PtpConstants.OPERATION_CLOSE_SESSION
            ),
            opCodes
        )
    }

    @Test
    fun liveViewStream_updatesDisplayStateFpsAndStopsCleanly() {
        val deviceInfoPayload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_START_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_END_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_GET_LIVE_VIEW_IMG,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY
            )
        )
        val rawFrame = ByteArray(32) + byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x01, 0x02, 0xFF.toByte(), 0xD9.toByte()
        )
        val frameReceived = java.util.concurrent.CountDownLatch(1)
        val allowStop = java.util.concurrent.CountDownLatch(1)

        val streamTransport = object : PtpTransport {
            private val queue = ArrayDeque<ByteArray>()
            private var servedFrames = 0

            override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
                validateTransferBounds(buffer.size, offset, length, timeoutMs)
                val opCode = (buffer[offset + 6].toInt() and 0xFF) or
                    ((buffer[offset + 7].toInt() and 0xFF) shl 8)
                val txId = (buffer[offset + 8].toInt() and 0xFF) or
                    ((buffer[offset + 9].toInt() and 0xFF) shl 8) or
                    ((buffer[offset + 10].toInt() and 0xFF) shl 16) or
                    ((buffer[offset + 11].toInt() and 0xFF) shl 24)
                when (opCode) {
                    PtpConstants.OPERATION_GET_DEVICE_INFO -> {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, deviceInfoPayload))
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    }
                    com.example.n_control.nikon.NikonCamera.OPERATION_GET_LIVE_VIEW_IMG -> {
                        if (servedFrames >= 1) {
                            frameReceived.countDown()
                            allowStop.await(2, java.util.concurrent.TimeUnit.SECONDS)
                        }
                        servedFrames++
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, rawFrame))
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    }
                    else -> {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    }
                }
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
                validateTransferBounds(buffer.size, offset, length, timeoutMs)
                val next = queue.removeFirstOrNull()
                    ?: throw PtpTransportException("No queued response")
                next.copyInto(buffer, destinationOffset = offset)
                return next.size
            }

            override fun close() = Unit
        }

        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            customTransportProvider = { streamTransport }
        )
        val viewModel = ConnectionViewModel(
            usbPort = port,
            ioDispatcher = Dispatchers.IO,
            mainDispatcher = Dispatchers.Unconfined
        )

        // Chờ kết nối xong trên Dispatchers.IO
        val deadline = System.currentTimeMillis() + 2_000L
        while (viewModel.state.value !is ConnectionState.Connected && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertTrue(viewModel.state.value is ConnectionState.Connected)

        viewModel.startLiveViewStream()
        assertTrue(frameReceived.await(2, java.util.concurrent.TimeUnit.SECONDS))

        // Đợi StateFlow cập nhật khung đầu tiên
        val frameDeadline = System.currentTimeMillis() + 2_000L
        while (viewModel.liveViewDisplay.value.latestFrame == null && System.currentTimeMillis() < frameDeadline) {
            Thread.sleep(10)
        }
        val streamingState = viewModel.liveViewDisplay.value
        assertTrue(streamingState.isOpen)
        assertTrue(streamingState.isStreaming)
        assertTrue(streamingState.latestFrame != null)
        assertTrue(streamingState.fps > 0.0)

        viewModel.stopLiveViewStream()
        allowStop.countDown()

        val stoppedState = viewModel.liveViewDisplay.value
        assertEquals(false, stoppedState.isOpen)
        assertEquals(false, stoppedState.isStreaming)
        assertEquals(null, stoppedState.latestFrame)

        // Sau khi stream cũ hoàn tất EndLiveView, trạng thái liveViewActive trên Connected phải về false
        val syncDeadline = System.currentTimeMillis() + 2_000L
        while ((viewModel.state.value as ConnectionState.Connected).liveViewActive &&
            System.currentTimeMillis() < syncDeadline
        ) {
            Thread.sleep(10)
        }
        assertEquals(false, (viewModel.state.value as ConnectionState.Connected).liveViewActive)
    }

    @Test
    fun capturePhotoWhileStreaming_pausesStreamCapturesAndResumesStream() {
        val deviceInfoPayload = DeviceInfoParserTest.buildDeviceInfoBytes(
            operations = listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                com.example.n_control.nikon.NikonCamera.OPERATION_START_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_END_LIVE_VIEW,
                com.example.n_control.nikon.NikonCamera.OPERATION_GET_LIVE_VIEW_IMG,
                com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA,
                com.example.n_control.nikon.NikonCamera.OPERATION_DEVICE_READY
            )
        )
        val rawFrame = ByteArray(32) + byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x01, 0x02, 0xFF.toByte(), 0xD9.toByte()
        )
        val firstFrameReady = java.util.concurrent.CountDownLatch(1)
        val resumedFrameReady = java.util.concurrent.CountDownLatch(1)
        val capturedFlag = java.util.concurrent.atomic.AtomicBoolean(false)

        val transport = object : PtpTransport {
            private val queue = ArrayDeque<ByteArray>()

            override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
                validateTransferBounds(buffer.size, offset, length, timeoutMs)
                val opCode = (buffer[offset + 6].toInt() and 0xFF) or
                    ((buffer[offset + 7].toInt() and 0xFF) shl 8)
                val txId = (buffer[offset + 8].toInt() and 0xFF) or
                    ((buffer[offset + 9].toInt() and 0xFF) shl 8) or
                    ((buffer[offset + 10].toInt() and 0xFF) shl 16) or
                    ((buffer[offset + 11].toInt() and 0xFF) shl 24)
                when (opCode) {
                    PtpConstants.OPERATION_GET_DEVICE_INFO -> {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, deviceInfoPayload))
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    }
                    com.example.n_control.nikon.NikonCamera.OPERATION_GET_LIVE_VIEW_IMG -> {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, rawFrame))
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                        firstFrameReady.countDown()
                        if (capturedFlag.get()) {
                            resumedFrameReady.countDown()
                        }
                    }
                    com.example.n_control.nikon.NikonCamera.OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA -> {
                        capturedFlag.set(true)
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    }
                    else -> {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    }
                }
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
                validateTransferBounds(buffer.size, offset, length, timeoutMs)
                val next = queue.removeFirstOrNull()
                    ?: throw PtpTransportException("No queued response")
                next.copyInto(buffer, destinationOffset = offset)
                return next.size
            }

            override fun close() = Unit
        }

        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            customTransportProvider = { transport }
        )
        val viewModel = ConnectionViewModel(
            usbPort = port,
            ioDispatcher = Dispatchers.IO,
            mainDispatcher = Dispatchers.Unconfined
        )

        val connectDeadline = System.currentTimeMillis() + 2_000L
        while (viewModel.state.value !is ConnectionState.Connected && System.currentTimeMillis() < connectDeadline) {
            Thread.sleep(10)
        }

        viewModel.startLiveViewStream()
        assertTrue(firstFrameReady.await(2, java.util.concurrent.TimeUnit.SECONDS))

        viewModel.capturePhoto()
        assertTrue(resumedFrameReady.await(2, java.util.concurrent.TimeUnit.SECONDS))

        val connected = viewModel.state.value as ConnectionState.Connected
        assertEquals(1, connected.shotCount)
        assertTrue(viewModel.liveViewDisplay.value.isStreaming)

        viewModel.stopLiveViewStream()
    }

    @Test
    fun disconnect_closesActiveTransportAndReturnsToDisconnected() {
        val port = FakeUsbCameraPort(initialDevice = zfDevice, permitted = true)
        val viewModel = createViewModel(port)
        assertTrue(viewModel.state.value is ConnectionState.Connected)

        viewModel.disconnect()

        assertEquals(ConnectionState.Disconnected, viewModel.state.value)
        assertTrue(port.openedTransports.single().closed)
        // Xác nhận disconnect() đã gửi CloseSession (0x1003) trước khi đóng transport
        val opCodes = port.openedTransports.single().writtenPackets.map { packet ->
            (packet[6].toInt() and 0xFF) or ((packet[7].toInt() and 0xFF) shl 8)
        }
        assertEquals(
            listOf(
                PtpConstants.OPERATION_GET_DEVICE_INFO,
                PtpConstants.OPERATION_OPEN_SESSION,
                PtpConstants.OPERATION_CLOSE_SESSION
            ),
            opCodes
        )
    }

    @Test
    fun duplicateAttachedEventWhileConnected_doesNotReopenTransport() {
        val port = FakeUsbCameraPort(initialDevice = zfDevice, permitted = true)
        val viewModel = createViewModel(port)
        assertTrue(viewModel.state.value is ConnectionState.Connected)

        port.emit(UsbEvent.Attached(zfDevice))

        assertTrue(viewModel.state.value is ConnectionState.Connected)
        assertEquals(1, port.openedTransports.size)
    }

    @Test
    fun refreshConnectionWithForceReconnect_closesOldAndOpensNewTransport() {
        val port = FakeUsbCameraPort(initialDevice = zfDevice, permitted = true)
        val viewModel = createViewModel(port)
        assertTrue(viewModel.state.value is ConnectionState.Connected)
        assertEquals(1, port.openedTransports.size)

        viewModel.refreshConnection(forceReconnect = true)

        assertTrue(viewModel.state.value is ConnectionState.Connected)
        assertEquals(2, port.openedTransports.size)
        assertTrue(port.openedTransports[0].closed)
        assertEquals(false, port.openedTransports[1].closed)
    }

    @Test
    fun connectedState_formatsCameraTitleAndLiveViewSupport() {
        val withLiveView = ConnectionState.Connected(
            deviceName = "/dev/bus/usb/001/002",
            deviceInfo = com.example.n_control.ptp.DeviceInfoParser.parse(
                DeviceInfoParserTest.buildDeviceInfoBytes(
                    operations = listOf(0x1001, 0x9201),
                    manufacturer = "Nikon Corporation",
                    model = "Zf",
                    deviceVersion = "V2.00",
                    serialNumber = "3001234"
                )
            )
        )
        assertEquals("Nikon Zf", withLiveView.cameraTitle)
        assertEquals("V2.00", withLiveView.firmwareVersion)
        assertEquals("3001234", withLiveView.serialNumber)
        assertTrue(withLiveView.supportsLiveView)

        val prefixedModel = ConnectionState.Connected(
            deviceName = "/dev/bus/usb/001/002",
            deviceInfo = com.example.n_control.ptp.DeviceInfoParser.parse(
                DeviceInfoParserTest.buildDeviceInfoBytes(
                    operations = listOf(0x1001),
                    manufacturer = "Nikon Corporation",
                    model = "Nikon Zf",
                    deviceVersion = "V2.00",
                    serialNumber = ""
                )
            )
        )
        assertEquals("Nikon Zf", prefixedModel.cameraTitle)
        assertEquals(false, prefixedModel.supportsLiveView)

        val blankModel = ConnectionState.Connected(
            deviceName = "USB Camera",
            deviceInfo = com.example.n_control.ptp.DeviceInfoParser.parse(
                DeviceInfoParserTest.buildDeviceInfoBytes(
                    manufacturer = "",
                    model = ""
                )
            )
        )
        assertEquals("USB Camera", blankModel.cameraTitle)
    }

    @Test
    fun permissionDeniedAfterDetach_keepsDisconnectedState() {
        val port = FakeUsbCameraPort(initialDevice = zfDevice, permitted = false)
        val viewModel = createViewModel(port)
        assertEquals(ConnectionState.WaitingPermission("Nikon Zf"), viewModel.state.value)

        port.currentDevice = null
        port.emit(UsbEvent.Detached(zfDevice))
        assertEquals(ConnectionState.Disconnected, viewModel.state.value)

        port.emit(UsbEvent.PermissionResult(zfDevice, granted = false))
        assertEquals(ConnectionState.Disconnected, viewModel.state.value)
    }

    @Test
    fun detachWhileConnecting_keepsDisconnectedAndClosesOpenedTransport() {
        val readStarted = java.util.concurrent.CountDownLatch(1)
        val releaseRead = java.util.concurrent.CountDownLatch(1)
        val transportClosed = java.util.concurrent.CountDownLatch(1)

        val blockingTransport = object : PtpTransport {
            @Volatile
            var closed = false

            override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
                validateTransferBounds(buffer.size, offset, length, timeoutMs)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
                readStarted.countDown()
                releaseRead.await(2, java.util.concurrent.TimeUnit.SECONDS)
                throw PtpTransportException("Cable unplugged mid-transfer")
            }

            override fun close() {
                closed = true
                transportClosed.countDown()
            }
        }

        val port = FakeUsbCameraPort(
            initialDevice = zfDevice,
            permitted = true,
            customTransportProvider = { blockingTransport }
        )
        val viewModel = ConnectionViewModel(
            usbPort = port,
            ioDispatcher = Dispatchers.IO,
            mainDispatcher = Dispatchers.Unconfined
        )

        assertTrue(readStarted.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(ConnectionState.Connecting("Nikon Zf"), viewModel.state.value)

        // Rút cáp đúng lúc bulkTransfer đang chặn -> sau đó bulkTransfer ném PtpTransportException
        port.currentDevice = null
        port.emit(UsbEvent.Detached(zfDevice))
        assertEquals(ConnectionState.Disconnected, viewModel.state.value)

        releaseRead.countDown()
        assertTrue(transportClosed.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(blockingTransport.closed)
        // Không bị PtpTransportException của phiên cũ ghi đè sang Error
        assertEquals(ConnectionState.Disconnected, viewModel.state.value)
    }

    private fun createViewModel(port: FakeUsbCameraPort): ConnectionViewModel =
        ConnectionViewModel(
            usbPort = port,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )

    private class FakeUsbCameraPort(
        initialDevice: UsbCameraDevice? = null,
        var permitted: Boolean = false,
        private val openFailure: Throwable? = null,
        private val transportFactory: () -> ScriptedTransport = { defaultDeviceInfoTransport() },
        private val customTransportProvider: (() -> PtpTransport)? = null
    ) : UsbCameraPort {
        var currentDevice: UsbCameraDevice? = initialDevice
        val permissionRequests = mutableListOf<UsbCameraDevice>()
        val openedTransports = mutableListOf<ScriptedTransport>()

        private val _events = MutableSharedFlow<UsbEvent>(extraBufferCapacity = 16)
        override val events: Flow<UsbEvent> = _events

        fun emit(event: UsbEvent) {
            check(_events.tryEmit(event))
        }

        override fun findNikonCamera(): UsbCameraDevice? = currentDevice

        override fun hasPermission(device: UsbCameraDevice): Boolean =
            currentDevice?.deviceId == device.deviceId && permitted

        override fun requestPermission(device: UsbCameraDevice) {
            permissionRequests.add(device)
        }

        override fun openTransport(device: UsbCameraDevice): PtpTransport {
            openFailure?.let { throw it }
            customTransportProvider?.let { return it() }
            return transportFactory().also { openedTransports.add(it) }
        }
    }

    private class ScriptedTransport(chunks: List<ByteArray>) : PtpTransport {
        private val queue = ArrayDeque(chunks)
        val writtenPackets = mutableListOf<ByteArray>()
        var closed: Boolean = false
            private set

        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            writtenPackets.add(buffer.copyOfRange(offset, offset + length))
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val next = queue.removeFirstOrNull()
                ?: throw PtpTransportException("No scripted data left")
            next.copyInto(buffer, destinationOffset = offset)
            return next.size
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        fun defaultDeviceInfoTransport(): ScriptedTransport {
            val payload = DeviceInfoParserTest.buildDeviceInfoBytes(
                manufacturer = "Nikon Corporation",
                model = "Zf",
                deviceVersion = "V2.00",
                serialNumber = "3001234"
            )
            return ScriptedTransport(
                listOf(
                    encodeContainer(
                        type = PtpConstants.CONTAINER_DATA,
                        code = PtpConstants.OPERATION_GET_DEVICE_INFO,
                        txId = 0,
                        payload = payload
                    ),
                    encodeContainer(
                        type = PtpConstants.CONTAINER_RESPONSE,
                        code = PtpConstants.RESPONSE_OK,
                        txId = 0
                    ),
                    encodeContainer(
                        type = PtpConstants.CONTAINER_RESPONSE,
                        code = PtpConstants.RESPONSE_OK,
                        txId = 0
                    ),
                    encodeContainer(
                        type = PtpConstants.CONTAINER_RESPONSE,
                        code = PtpConstants.RESPONSE_OK,
                        txId = 1
                    )
                )
            )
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

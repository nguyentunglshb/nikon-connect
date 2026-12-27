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

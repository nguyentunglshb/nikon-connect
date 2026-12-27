package com.example.n_control.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.n_control.nikon.NikonCamera
import com.example.n_control.ptp.DeviceInfo
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.usb.AndroidUsbCameraPort
import com.example.n_control.usb.UsbCameraDevice
import com.example.n_control.usb.UsbCameraPort
import com.example.n_control.usb.UsbEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Phân loại lỗi kết nối để tầng UI dễ dàng hiển thị thông điệp đa ngôn ngữ (i18n).
 */
enum class ConnectionErrorReason {
    PERMISSION_DENIED,
    USB_OPEN_FAILED,
    PROTOCOL_ERROR,
    UNEXPECTED_ERROR
}

/**
 * Trạng thái kết nối máy ảnh Nikon qua USB hiển thị cho tầng UI.
 */
sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class WaitingPermission(val deviceName: String) : ConnectionState
    data class Connecting(val deviceName: String) : ConnectionState
    data class Connected(
        val deviceName: String,
        val deviceInfo: DeviceInfo
    ) : ConnectionState {
        val cameraTitle: String
            get() {
                val model = deviceInfo.model.trim()
                val manufacturer = deviceInfo.manufacturer.trim()
                return when {
                    model.isNotEmpty() && manufacturer.isNotEmpty() &&
                        !model.startsWith(manufacturer, ignoreCase = true) -> {
                        val shortBrand = manufacturer.substringBefore(' ')
                        if (model.startsWith(shortBrand, ignoreCase = true)) {
                            model
                        } else {
                            "$shortBrand $model"
                        }
                    }
                    model.isNotEmpty() -> model
                    else -> deviceName
                }
            }

        val firmwareVersion: String
            get() = deviceInfo.deviceVersion.trim()

        val serialNumber: String
            get() = deviceInfo.serialNumber.trim()

        val supportsLiveView: Boolean
            get() = NikonCamera.OPERATION_START_LIVE_VIEW in deviceInfo.operationsSupported
    }

    data class Error(
        val reason: ConnectionErrorReason,
        val detail: String? = null
    ) : ConnectionState
}

/**
 * ViewModel quản lý quyền USB, sự kiện cắm/rút cáp và trạng thái kết nối [NikonCamera].
 * Luồng kiến trúc: UI > ConnectionViewModel > NikonCamera > PtpSession > PtpTransport.
 */
class ConnectionViewModel(
    private val usbPort: UsbCameraPort,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val cameraFactory: (PtpTransport) -> NikonCamera = { transport ->
        NikonCamera(PtpSession(transport, ioDispatcher))
    }
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val closeScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var connectionGeneration: Long = 0L
    private var activeDeviceId: Int? = null
    private var activeCamera: NikonCamera? = null
    private var connectJob: Job? = null
    private var pendingCloseJob: Job? = null

    init {
        observeUsbEvents()
        refreshConnection()
    }

    /**
     * Quét lại máy ảnh Nikon đang cắm và xin quyền hoặc kết nối nếu có.
     * - `forceReconnect = false`: dùng cho sự kiện tự động (`init`, `onNewIntent`), bỏ qua nếu thiết bị đang kết nối.
     * - `forceReconnect = true`: dùng cho hành động chủ động của người dùng (nút Làm mới / Thử lại).
     */
    fun refreshConnection(forceReconnect: Boolean = false) {
        val device = usbPort.findNikonCamera()
        if (device == null) {
            teardownConnection()
            _state.value = ConnectionState.Disconnected
            return
        }
        handleDeviceAvailable(device, forceReconnect = forceReconnect)
    }

    /**
     * Chủ động ngắt kết nối: gửi CloseSession êm đẹp (khi cáp vẫn còn) rồi đóng tài nguyên USB.
     */
    fun disconnect() {
        teardownConnection(gracefulCloseSession = true)
        _state.value = ConnectionState.Disconnected
    }

    private fun observeUsbEvents() {
        scope.launch {
            usbPort.events.collect { event ->
                when (event) {
                    is UsbEvent.Attached -> handleDeviceAvailable(event.device)
                    is UsbEvent.Detached -> handleDeviceDetached(event.device)
                    is UsbEvent.PermissionResult -> handlePermissionResult(
                        event.device,
                        event.granted
                    )
                }
            }
        }
    }

    private fun handleDeviceAvailable(
        device: UsbCameraDevice,
        forceReconnect: Boolean = false
    ) {
        if (!forceReconnect &&
            activeDeviceId == device.deviceId &&
            (_state.value is ConnectionState.Connected || _state.value is ConnectionState.Connecting)
        ) {
            return
        }

        if (usbPort.hasPermission(device)) {
            connectToDevice(device)
        } else {
            teardownConnection()
            activeDeviceId = device.deviceId
            _state.value = ConnectionState.WaitingPermission(device.displayName)
            usbPort.requestPermission(device)
        }
    }

    private fun handlePermissionResult(device: UsbCameraDevice, granted: Boolean) {
        if (activeDeviceId != device.deviceId) return

        if (granted) {
            if (usbPort.findNikonCamera()?.deviceId == device.deviceId) {
                connectToDevice(device)
            } else {
                teardownConnection()
                _state.value = ConnectionState.Disconnected
            }
        } else {
            teardownConnection()
            _state.value = ConnectionState.Error(ConnectionErrorReason.PERMISSION_DENIED)
        }
    }

    private fun handleDeviceDetached(device: UsbCameraDevice) {
        if (activeDeviceId == device.deviceId || activeDeviceId == null) {
            teardownConnection()
            _state.value = ConnectionState.Disconnected
        }
    }

    private fun connectToDevice(device: UsbCameraDevice) {
        teardownConnection()
        val generation = ++connectionGeneration
        val closeBeforeOpen = pendingCloseJob
        activeDeviceId = device.deviceId
        _state.value = ConnectionState.Connecting(device.displayName)

        connectJob = scope.launch {
            try {
                val (camera, info) = withContext(ioDispatcher) {
                    // Đảm bảo kết nối USB cũ đã releaseInterface/close xong trước khi mở lại.
                    closeBeforeOpen?.join()
                    val transport = usbPort.openTransport(device)
                    val cam = cameraFactory(transport)
                    try {
                        val deviceInfo = cam.getDeviceInfo()
                        cam.openSession()
                        cam to deviceInfo
                    } catch (t: Throwable) {
                        runCatching { cam.close() }
                        throw t
                    }
                }
                if (generation != connectionGeneration) {
                    enqueueClose(camera)
                    return@launch
                }
                activeCamera = camera
                _state.value = ConnectionState.Connected(
                    deviceName = device.displayName,
                    deviceInfo = info
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: PtpTransportException) {
                if (generation != connectionGeneration) return@launch
                activeDeviceId = null
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.USB_OPEN_FAILED,
                    detail = e.message
                )
            } catch (e: PtpProtocolException) {
                if (generation != connectionGeneration) return@launch
                activeDeviceId = null
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.PROTOCOL_ERROR,
                    detail = e.message
                )
            } catch (e: Exception) {
                if (generation != connectionGeneration) return@launch
                activeDeviceId = null
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.UNEXPECTED_ERROR,
                    detail = e.message
                )
            }
        }
    }

    private fun teardownConnection(gracefulCloseSession: Boolean = false) {
        connectionGeneration++
        connectJob?.cancel()
        connectJob = null
        activeDeviceId = null
        val cameraToClose = activeCamera
        activeCamera = null
        enqueueClose(cameraToClose, gracefulCloseSession = gracefulCloseSession)
    }

    private fun enqueueClose(camera: NikonCamera?, gracefulCloseSession: Boolean = false) {
        if (camera == null) return
        val previousClose = pendingCloseJob
        pendingCloseJob = closeScope.launch {
            previousClose?.join()
            if (gracefulCloseSession) {
                runCatching { camera.closeSession(timeoutMs = GRACEFUL_CLOSE_TIMEOUT_MS) }
            }
            runCatching { camera.close() }
        }
    }

    override fun onCleared() {
        teardownConnection()
        scope.cancel()
        val finalClose = pendingCloseJob
        closeScope.launch {
            finalClose?.join()
            closeScope.cancel()
        }
        super.onCleared()
    }

    companion object {
        private const val GRACEFUL_CLOSE_TIMEOUT_MS = 500

        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ConnectionViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ConnectionViewModel(
                        usbPort = AndroidUsbCameraPort(application)
                    ) as T
                }
            }
    }
}

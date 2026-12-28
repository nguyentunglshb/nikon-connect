package com.example.n_control.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.n_control.nikon.LiveViewFpsTracker
import com.example.n_control.nikon.LiveViewFrame
import com.example.n_control.nikon.LiveViewFrameSummary
import com.example.n_control.nikon.NikonCamera
import com.example.n_control.nikon.inspectLiveViewFrame
import com.example.n_control.ptp.DeviceInfo
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.usb.AndroidLiveViewFrameStore
import com.example.n_control.usb.AndroidUsbCameraPort
import com.example.n_control.usb.LiveViewFrameStore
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
 * Phân loại lỗi chụp ảnh để tầng UI hiển thị thông điệp đa ngôn ngữ (i18n).
 */
enum class CaptureErrorReason {
    DEVICE_BUSY,
    PROTOCOL_ERROR,
    UNEXPECTED_ERROR
}

/**
 * Trạng thái thực hiện lệnh chụp ảnh hiện tại (dùng khi đã kết nối).
 */
sealed interface CaptureStatus {
    data object Idle : CaptureStatus
    data class Capturing(val autofocus: Boolean) : CaptureStatus
    data class Succeeded(val shotCount: Int) : CaptureStatus
    data class Failed(
        val reason: CaptureErrorReason,
        val detail: String? = null
    ) : CaptureStatus
}

/**
 * Trạng thái thao tác Live View (bật/tắt, lấy khung và lưu kiểm tra header ở T13).
 */
sealed interface LiveViewStatus {
    data object Idle : LiveViewStatus
    data object Busy : LiveViewStatus
    data class FrameSaved(
        val summary: LiveViewFrameSummary,
        val filePath: String
    ) : LiveViewStatus
    data class Failed(val detail: String? = null) : LiveViewStatus
}

/**
 * Trạng thái luồng hiển thị Live View toàn màn hình (T16).
 */
data class LiveViewDisplayState(
    val isOpen: Boolean = false,
    val isStreaming: Boolean = false,
    val latestFrame: LiveViewFrame? = null,
    val fps: Double = 0.0,
    val errorDetail: String? = null
)

/**
 * Trạng thái kết nối máy ảnh Nikon qua USB hiển thị cho tầng UI.
 */
sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class WaitingPermission(val deviceName: String) : ConnectionState
    data class Connecting(val deviceName: String) : ConnectionState
    data class Connected(
        val deviceName: String,
        val deviceInfo: DeviceInfo,
        val captureStatus: CaptureStatus = CaptureStatus.Idle,
        val shotCount: Int = 0,
        val autofocusEnabled: Boolean = true,
        val liveViewActive: Boolean = false,
        val liveViewStatus: LiveViewStatus = LiveViewStatus.Idle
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

        val isCameraBusy: Boolean
            get() = captureStatus is CaptureStatus.Capturing || liveViewStatus is LiveViewStatus.Busy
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
    private val frameStore: LiveViewFrameStore? = null,
    private val cameraFactory: (PtpTransport) -> NikonCamera = { transport ->
        NikonCamera(PtpSession(transport, ioDispatcher))
    }
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val closeScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _liveViewDisplay = MutableStateFlow(LiveViewDisplayState())
    val liveViewDisplay: StateFlow<LiveViewDisplayState> = _liveViewDisplay.asStateFlow()

    private val fpsTracker = LiveViewFpsTracker()
    private var connectionGeneration: Long = 0L
    private var activeDeviceId: Int? = null
    private var activeCamera: NikonCamera? = null
    private var connectJob: Job? = null
    private var captureJob: Job? = null
    private var liveViewJob: Job? = null
    private var liveViewStreamJob: Job? = null
    private var pendingStreamStopJob: Job? = null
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

    /**
     * Bật/tắt tự động lấy nét (AF) trước khi nhả màn trập.
     */
    fun setAutofocus(enabled: Boolean) {
        val currentState = _state.value as? ConnectionState.Connected ?: return
        if (currentState.isCameraBusy) return
        if (currentState.autofocusEnabled == enabled) return
        _state.value = currentState.copy(autofocusEnabled = enabled)
    }

    /**
     * Chụp một tấm ảnh trên máy ảnh đang kết nối và chờ máy sẵn sàng.
     */
    fun capturePhoto(autofocus: Boolean? = null) {
        val currentState = _state.value as? ConnectionState.Connected ?: return
        if (currentState.isCameraBusy) return
        val camera = activeCamera ?: return
        val generation = connectionGeneration
        val useAf = autofocus ?: currentState.autofocusEnabled
        val wasStreaming = _liveViewDisplay.value.isStreaming

        _state.value = currentState.copy(
            autofocusEnabled = useAf,
            captureStatus = CaptureStatus.Capturing(autofocus = useAf)
        )
        captureJob = scope.launch {
            try {
                if (wasStreaming) {
                    val existingStream = liveViewStreamJob
                    liveViewStreamJob = null
                    existingStream?.cancel()
                    existingStream?.join()
                }
                pendingStreamStopJob?.join()
                withContext(ioDispatcher) {
                    camera.capture(autofocus = useAf)
                }
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                val updatedCount = latest.shotCount + 1
                _state.value = latest.copy(
                    shotCount = updatedCount,
                    captureStatus = CaptureStatus.Succeeded(shotCount = updatedCount)
                )
                if (wasStreaming && _liveViewDisplay.value.isOpen) {
                    launchLiveViewStream(camera, generation)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: PtpTransportException) {
                if (generation != connectionGeneration) return@launch
                teardownConnection()
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.USB_OPEN_FAILED,
                    detail = e.message
                )
            } catch (e: PtpProtocolException) {
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                val reason = if (e.responseCode == PtpConstants.RESPONSE_DEVICE_BUSY) {
                    CaptureErrorReason.DEVICE_BUSY
                } else {
                    CaptureErrorReason.PROTOCOL_ERROR
                }
                _state.value = latest.copy(
                    captureStatus = CaptureStatus.Failed(reason = reason, detail = e.message)
                )
                if (wasStreaming && _liveViewDisplay.value.isOpen) {
                    launchLiveViewStream(camera, generation)
                }
            } catch (e: Exception) {
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                _state.value = latest.copy(
                    captureStatus = CaptureStatus.Failed(
                        reason = CaptureErrorReason.UNEXPECTED_ERROR,
                        detail = e.message
                    )
                )
                if (wasStreaming && _liveViewDisplay.value.isOpen) {
                    launchLiveViewStream(camera, generation)
                }
            }
        }
    }

    /**
     * Mở màn hình Live View toàn màn hình và bắt đầu luồng khung hình liên tục (T16).
     */
    fun startLiveViewStream() {
        val currentState = _state.value as? ConnectionState.Connected ?: return
        if (!currentState.supportsLiveView || currentState.isCameraBusy) return
        val camera = activeCamera ?: return
        val generation = connectionGeneration

        launchLiveViewStream(camera, generation)
    }

    /**
     * Dừng luồng Live View toàn màn hình, tắt Live View trên máy ảnh và giải phóng khung cuối.
     */
    fun stopLiveViewStream() {
        val generation = connectionGeneration
        val existingStream = liveViewStreamJob
        liveViewStreamJob = null
        existingStream?.cancel()
        fpsTracker.reset()
        _liveViewDisplay.value = LiveViewDisplayState(isOpen = false, isStreaming = false)

        if (existingStream != null) {
            val previousStop = pendingStreamStopJob
            pendingStreamStopJob = scope.launch {
                previousStop?.join()
                existingStream.join()
                if (generation != connectionGeneration || _liveViewDisplay.value.isStreaming) {
                    return@launch
                }
                val currentState = _state.value as? ConnectionState.Connected ?: return@launch
                val stillActive = activeCamera?.isLiveViewActive ?: false
                if (currentState.liveViewActive != stillActive) {
                    _state.value = currentState.copy(liveViewActive = stillActive)
                }
            }
        } else {
            val currentState = _state.value as? ConnectionState.Connected ?: return
            val stillActive = activeCamera?.isLiveViewActive ?: false
            if (currentState.liveViewActive != stillActive) {
                _state.value = currentState.copy(liveViewActive = stillActive)
            }
        }
    }

    private fun launchLiveViewStream(camera: NikonCamera, generation: Long) {
        val previousStream = liveViewStreamJob
        val previousStop = pendingStreamStopJob
        previousStream?.cancel()
        fpsTracker.reset()
        _liveViewDisplay.value = LiveViewDisplayState(
            isOpen = true,
            isStreaming = true,
            latestFrame = _liveViewDisplay.value.latestFrame,
            fps = 0.0,
            errorDetail = null
        )

        val connected = _state.value as? ConnectionState.Connected
        if (connected != null && !connected.liveViewActive) {
            _state.value = connected.copy(liveViewActive = true)
        }

        liveViewStreamJob = scope.launch {
            try {
                // Đợi stream cũ hoàn tất cleanup EndLiveView trước khi khởi tạo stream mới
                previousStream?.join()
                previousStop?.join()
                if (generation != connectionGeneration) return@launch

                camera.liveViewFrames(autoManageLiveView = true).collect { frame ->
                    if (generation != connectionGeneration) return@collect
                    val fps = fpsTracker.recordFrame(frame.timestampMs)
                    _liveViewDisplay.value = LiveViewDisplayState(
                        isOpen = true,
                        isStreaming = true,
                        latestFrame = frame,
                        fps = fps,
                        errorDetail = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: PtpTransportException) {
                if (generation != connectionGeneration) return@launch
                teardownConnection()
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.USB_OPEN_FAILED,
                    detail = e.message
                )
            } catch (e: Exception) {
                if (generation != connectionGeneration) return@launch
                _liveViewDisplay.value = _liveViewDisplay.value.copy(
                    isOpen = true,
                    isStreaming = false,
                    errorDetail = e.message
                )
                val latest = _state.value as? ConnectionState.Connected
                if (latest != null) {
                    _state.value = latest.copy(liveViewActive = camera.isLiveViewActive)
                }
            }
        }
    }

    /**
     * Bật hoặc tắt chế độ Live View trên máy ảnh đang kết nối.
     */
    fun toggleLiveView() {
        val currentState = _state.value as? ConnectionState.Connected ?: return
        if (!currentState.supportsLiveView || currentState.isCameraBusy) return
        val camera = activeCamera ?: return
        val generation = connectionGeneration
        val turningOn = !currentState.liveViewActive

        _state.value = currentState.copy(liveViewStatus = LiveViewStatus.Busy)
        liveViewJob = scope.launch {
            try {
                pendingStreamStopJob?.join()
                withContext(ioDispatcher) {
                    if (turningOn) {
                        camera.startLiveView()
                    } else {
                        camera.endLiveView()
                    }
                }
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                _state.value = latest.copy(
                    liveViewActive = turningOn,
                    liveViewStatus = LiveViewStatus.Idle
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: PtpTransportException) {
                if (generation != connectionGeneration) return@launch
                teardownConnection()
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.USB_OPEN_FAILED,
                    detail = e.message
                )
            } catch (e: Exception) {
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                _state.value = latest.copy(
                    liveViewActive = camera.isLiveViewActive,
                    liveViewStatus = LiveViewStatus.Failed(e.message)
                )
            }
        }
    }

    /**
     * Lấy một khung Live View raw, phân tích vị trí header/JPEG và lưu ra file để kiểm tra (T13).
     */
    fun grabLiveViewFrame() {
        val currentState = _state.value as? ConnectionState.Connected ?: return
        if (!currentState.liveViewActive || currentState.isCameraBusy) return
        val camera = activeCamera ?: return
        val generation = connectionGeneration

        _state.value = currentState.copy(liveViewStatus = LiveViewStatus.Busy)
        liveViewJob = scope.launch {
            try {
                val (summary, savedPath) = withContext(ioDispatcher) {
                    val rawFrame = camera.getLiveViewImage()
                    val frameSummary = inspectLiveViewFrame(rawFrame)
                    val path = frameStore?.saveFrame(rawFrame).orEmpty()
                    frameSummary to path
                }
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                _state.value = latest.copy(
                    liveViewStatus = LiveViewStatus.FrameSaved(
                        summary = summary,
                        filePath = savedPath
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: PtpTransportException) {
                if (generation != connectionGeneration) return@launch
                teardownConnection()
                _state.value = ConnectionState.Error(
                    reason = ConnectionErrorReason.USB_OPEN_FAILED,
                    detail = e.message
                )
            } catch (e: Exception) {
                if (generation != connectionGeneration) return@launch
                val latest = _state.value as? ConnectionState.Connected ?: return@launch
                _state.value = latest.copy(
                    liveViewStatus = LiveViewStatus.Failed(e.message)
                )
            }
        }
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
        captureJob?.cancel()
        captureJob = null
        liveViewJob?.cancel()
        liveViewJob = null
        liveViewStreamJob?.cancel()
        liveViewStreamJob = null
        pendingStreamStopJob?.cancel()
        pendingStreamStopJob = null
        fpsTracker.reset()
        _liveViewDisplay.value = LiveViewDisplayState()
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
                if (camera.isLiveViewActive) {
                    runCatching { camera.endLiveView(timeoutMs = GRACEFUL_CLOSE_TIMEOUT_MS) }
                }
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
                        usbPort = AndroidUsbCameraPort(application),
                        frameStore = AndroidLiveViewFrameStore(application)
                    ) as T
                }
            }
    }
}

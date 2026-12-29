package com.example.n_control.nikon

import com.example.n_control.ptp.DeviceInfo
import com.example.n_control.ptp.DeviceInfoParser
import com.example.n_control.ptp.DevicePropDesc
import com.example.n_control.ptp.DevicePropDescParser
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Lớp điều khiển máy ảnh Nikon ở tầng giao thức (thuần Kotlin, không import `android.*`).
 * Mọi lệnh PTP đều đi qua [PtpSession].
 */
class NikonCamera(
    private val session: PtpSession,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val timeSource: TimeSource = TimeSource.Monotonic
) : AutoCloseable {

    @Volatile
    private var supportedOperations: Set<Int>? = null

    @Volatile
    private var supportedProperties: Set<Int>? = null

    @Volatile
    var isLiveViewActive: Boolean = false
        private set

    val isSessionOpen: Boolean
        get() = session.isSessionOpen

    /**
     * Đọc thông tin thiết bị bằng lệnh chuẩn `GetDeviceInfo` (0x1001).
     * Lệnh này có thể gọi trước khi mở session.
     */
    suspend fun getDeviceInfo(): DeviceInfo {
        val response = session.execute(PtpConstants.OPERATION_GET_DEVICE_INFO)
        val payload = response.data
            ?: throw PtpProtocolException("GetDeviceInfo không trả về dữ liệu")
        return DeviceInfoParser.parse(payload).also { info ->
            supportedOperations = info.operationsSupported
            supportedProperties = info.devicePropertiesSupported
        }
    }

    /**
     * Đọc mô tả thuộc tính thiết bị (`GetDevicePropDesc` 0x1014), gồm giá trị hiện tại,
     * quyền ghi (`GetSet`) và danh sách giá trị hợp lệ.
     */
    suspend fun getDevicePropDesc(propertyCode: Int): DevicePropDesc {
        if (!isSessionOpen) {
            openSession()
        }
        val response = session.execute(
            operationCode = PtpConstants.OPERATION_GET_DEVICE_PROP_DESC,
            propertyCode
        )
        val payload = response.data
            ?: throw PtpProtocolException(
                "GetDevicePropDesc(0x${propertyCode.toString(16).uppercase().padStart(4, '0')}) không trả về dữ liệu"
            )
        return DevicePropDescParser.parse(payload)
    }

    /**
     * Đọc ISO (`0x500F`), khẩu độ (`0x5007`) và tốc độ màn trập (ưu tiên Nikon `0xD100`,
     * fallback chuẩn `0x500D`) cùng danh sách giá trị hợp lệ.
     */
    suspend fun getExposureSettings(): ExposureSettings {
        if (!isSessionOpen) {
            openSession()
        }
        val props = supportedProperties

        val iso = readOptionalProp(props, NikonExposureProperties.EXPOSURE_INDEX)
            ?.toExposureParameter(::formatIsoValue)
        val aperture = readOptionalProp(props, NikonExposureProperties.F_NUMBER)
            ?.toExposureParameter(::formatApertureValue)

        val shutter = when {
            props == null || NikonExposureProperties.NIKON_EXPOSURE_TIME in props -> {
                val nikonShutter = readOptionalProp(props, NikonExposureProperties.NIKON_EXPOSURE_TIME)
                    ?.toExposureParameter(::formatNikonShutterSpeed)
                nikonShutter ?: readOptionalProp(props, NikonExposureProperties.EXPOSURE_TIME)
                    ?.toExposureParameter(::formatStandardExposureTime)
            }
            else -> {
                readOptionalProp(props, NikonExposureProperties.EXPOSURE_TIME)
                    ?.toExposureParameter(::formatStandardExposureTime)
            }
        }

        return ExposureSettings(
            iso = iso,
            aperture = aperture,
            shutterSpeed = shutter
        )
    }

    private suspend fun readOptionalProp(
        knownProps: Set<Int>?,
        propertyCode: Int
    ): DevicePropDesc? {
        if (knownProps != null && propertyCode !in knownProps) return null
        return try {
            getDevicePropDesc(propertyCode)
        } catch (e: PtpProtocolException) {
            if (e.responseCode == PtpConstants.RESPONSE_OPERATION_NOT_SUPPORTED ||
                e.responseCode == PtpConstants.RESPONSE_DEVICE_PROP_NOT_SUPPORTED
            ) {
                null
            } else {
                throw e
            }
        }
    }

    /**
     * Mở phiên điều khiển PTP (`OpenSession` 0x1002), tự động xử lý trường hợp máy báo phiên đã mở (`0x201E`).
     */
    suspend fun openSession(sessionId: Int = PtpSession.DEFAULT_SESSION_ID) {
        session.openSession(sessionId = sessionId)
    }

    /**
     * Đóng phiên điều khiển PTP (`CloseSession` 0x1003) êm đẹp trước khi đóng kết nối USB.
     */
    suspend fun closeSession(timeoutMs: Int = PtpTransport.DEFAULT_TIMEOUT_MS) {
        isLiveViewActive = false
        session.closeSession(timeoutMs = timeoutMs)
    }

    /**
     * Bật chế độ Live View (`PTP_OC_NIKON_StartLiveView` 0x9201) và chờ máy sẵn sàng.
     */
    suspend fun startLiveView(
        readyTimeoutMs: Long = DEFAULT_READY_TIMEOUT_MS,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS
    ) {
        if (!isSessionOpen) {
            openSession()
        }
        session.execute(operationCode = OPERATION_START_LIVE_VIEW)
        val ops = supportedOperations
        val supportsDeviceReady = ops == null || OPERATION_DEVICE_READY in ops
        if (supportsDeviceReady) {
            waitUntilReady(timeoutMs = readyTimeoutMs, pollIntervalMs = pollIntervalMs)
        }
        isLiveViewActive = true
    }

    /**
     * Tắt chế độ Live View (`PTP_OC_NIKON_EndLiveView` 0x9202).
     */
    suspend fun endLiveView(timeoutMs: Int = PtpTransport.DEFAULT_TIMEOUT_MS) {
        if (!isSessionOpen) {
            isLiveViewActive = false
            return
        }
        try {
            session.execute(
                operationCode = OPERATION_END_LIVE_VIEW,
                timeoutMs = timeoutMs
            )
        } finally {
            isLiveViewActive = false
        }
    }

    /**
     * Lấy một khung hình Live View raw (header Nikon + JPEG) qua `PTP_OC_NIKON_GetLiveViewImg` (0x9203).
     * Tự thử lại ngắn khi máy tạm báo `0x2019` (`RESPONSE_DEVICE_BUSY`).
     */
    suspend fun getLiveViewImage(
        maxBusyRetries: Int = DEFAULT_LIVE_VIEW_BUSY_RETRIES,
        retryDelayMs: Long = DEFAULT_LIVE_VIEW_RETRY_DELAY_MS
    ): ByteArray {
        require(maxBusyRetries >= 0) { "maxBusyRetries must be >= 0" }
        require(retryDelayMs >= 0) { "retryDelayMs must be >= 0" }

        var attempts = 0
        while (true) {
            val response = session.execute(
                operationCode = OPERATION_GET_LIVE_VIEW_IMG,
                okCodes = DEVICE_READY_OK_CODES
            )
            if (response.code == PtpConstants.RESPONSE_OK) {
                return response.data
                    ?: throw PtpProtocolException("GetLiveViewImg không trả về dữ liệu")
            }
            if (attempts >= maxBusyRetries) {
                throw PtpProtocolException(
                    message = "Máy ảnh bận khi lấy khung Live View sau ${attempts + 1} lần thử",
                    responseCode = PtpConstants.RESPONSE_DEVICE_BUSY
                )
            }
            attempts++
            if (retryDelayMs > 0) {
                delayFn(retryDelayMs)
            }
        }
    }

    /**
     * Luồng khung hình Live View liên tục qua [Flow], dùng buffer `capacity = 1` với
     * [BufferOverflow.DROP_OLDEST] để luôn bỏ khung cũ khi UI vẽ không kịp.
     *
     * - Khi [autoManageLiveView] = true: tự bật Live View lúc bắt đầu collect (nếu chưa bật)
     *   và tự gọi [endLiveView] khi kết thúc/hủy collect (trừ khi đã gặp lỗi transport rút cáp).
     * - Bỏ qua tối đa [maxConsecutiveMalformedFrames] khung JPEG hỏng thoáng qua liên tiếp
     *   trước khi ném [PtpProtocolException].
     */
    fun liveViewFrames(
        autoManageLiveView: Boolean = true,
        minFrameIntervalMs: Long = 0L,
        maxBusyRetries: Int = DEFAULT_LIVE_VIEW_BUSY_RETRIES,
        retryDelayMs: Long = DEFAULT_LIVE_VIEW_RETRY_DELAY_MS,
        maxConsecutiveMalformedFrames: Int = DEFAULT_MAX_MALFORMED_FRAMES
    ): Flow<LiveViewFrame> {
        require(minFrameIntervalMs >= 0L) { "minFrameIntervalMs must be >= 0" }
        require(maxBusyRetries >= 0) { "maxBusyRetries must be >= 0" }
        require(retryDelayMs >= 0L) { "retryDelayMs must be >= 0" }
        require(maxConsecutiveMalformedFrames >= 0) { "maxConsecutiveMalformedFrames must be >= 0" }

        return flow {
            val startedByFlow = autoManageLiveView && !isLiveViewActive
            var transportFailed = false
            val streamOrigin = timeSource.markNow()
            var sequenceNumber = 0L
            var consecutiveMalformed = 0

            try {
                if (startedByFlow) {
                    startLiveView()
                }

                while (currentCoroutineContext().isActive) {
                    val frameStart = timeSource.markNow()
                    val rawBytes = getLiveViewImage(
                        maxBusyRetries = maxBusyRetries,
                        retryDelayMs = retryDelayMs
                    )
                    val slice = try {
                        findLiveViewJpegSlice(rawBytes)
                    } catch (e: PtpProtocolException) {
                        consecutiveMalformed++
                        if (consecutiveMalformed > maxConsecutiveMalformedFrames) {
                            throw e
                        }
                        continue
                    }

                    consecutiveMalformed = 0
                    sequenceNumber++
                    emit(
                        LiveViewFrame(
                            sequenceNumber = sequenceNumber,
                            timestampMs = streamOrigin.elapsedNow().inWholeMilliseconds,
                            rawBytes = rawBytes,
                            jpegSlice = slice
                        )
                    )

                    if (minFrameIntervalMs > 0L) {
                        val elapsedMs = frameStart.elapsedNow().inWholeMilliseconds
                        val remainingMs = minFrameIntervalMs - elapsedMs
                        if (remainingMs > 0L) {
                            delayFn(remainingMs)
                        }
                    }
                    yield()
                }
            } catch (e: PtpTransportException) {
                transportFailed = true
                isLiveViewActive = false
                throw e
            } finally {
                if (startedByFlow && isLiveViewActive && !transportFailed) {
                    withContext(NonCancellable) {
                        runCatching { endLiveView(timeoutMs = END_LIVE_VIEW_CLEANUP_TIMEOUT_MS) }
                    }
                }
            }
        }.buffer(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    /**
     * Chụp một tấm ảnh lưu vào thẻ nhớ máy ảnh, sau đó chờ máy trở về trạng thái sẵn sàng.
     * Ưu tiên `PTP_OC_NIKON_InitiateCaptureRecInMedia` (`0x9207`), fallback sang `PTP_OC_InitiateCapture` (`0x100E`).
     */
    suspend fun capture(
        autofocus: Boolean = true,
        readyTimeoutMs: Long = DEFAULT_READY_TIMEOUT_MS,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS
    ) {
        if (!isSessionOpen) {
            openSession()
        }

        val ops = supportedOperations
        val useNikonCapture = ops == null || OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA in ops
        if (useNikonCapture) {
            val afParam = if (autofocus) CAPTURE_AF_ENABLED else CAPTURE_AF_DISABLED
            session.execute(
                operationCode = OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA,
                afParam,
                CAPTURE_TARGET_MEDIA,
                timeoutMs = CAPTURE_COMMAND_TIMEOUT_MS
            )
        } else {
            session.execute(
                operationCode = PtpConstants.OPERATION_INITIATE_CAPTURE,
                0,
                0,
                timeoutMs = CAPTURE_COMMAND_TIMEOUT_MS
            )
        }

        val supportsDeviceReady = ops == null || OPERATION_DEVICE_READY in ops
        if (supportsDeviceReady) {
            waitUntilReady(timeoutMs = readyTimeoutMs, pollIntervalMs = pollIntervalMs)
        }
    }

    /**
     * Thăm dò `PTP_OC_NIKON_DeviceReady` (`0x90C8`) cho đến khi máy ảnh trả `RESPONSE_OK` (`0x2001`).
     * Ném [PtpProtocolException] với mã `RESPONSE_DEVICE_BUSY` nếu quá [timeoutMs].
     */
    suspend fun waitUntilReady(
        timeoutMs: Long = DEFAULT_READY_TIMEOUT_MS,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS
    ) {
        require(timeoutMs >= 0) { "timeoutMs must be >= 0" }
        require(pollIntervalMs >= 0) { "pollIntervalMs must be >= 0" }

        val start = timeSource.markNow()
        val deadline = timeoutMs.milliseconds
        while (true) {
            val response = session.execute(
                operationCode = OPERATION_DEVICE_READY,
                okCodes = DEVICE_READY_OK_CODES
            )
            if (response.code == PtpConstants.RESPONSE_OK) {
                return
            }
            if (start.elapsedNow() >= deadline) {
                throw PtpProtocolException(
                    message = "Máy ảnh vẫn bận sau ${timeoutMs}ms",
                    responseCode = PtpConstants.RESPONSE_DEVICE_BUSY
                )
            }
            if (pollIntervalMs > 0) {
                delayFn(pollIntervalMs)
            }
        }
    }

    override fun close() {
        isLiveViewActive = false
        session.close()
    }

    companion object {
        // Nguồn: libgphoto2 camlibs/ptp2/ptp.h
        const val OPERATION_DEVICE_READY: Int = 0x90C8 // PTP_OC_NIKON_DeviceReady
        const val OPERATION_START_LIVE_VIEW: Int = 0x9201 // PTP_OC_NIKON_StartLiveView
        const val OPERATION_END_LIVE_VIEW: Int = 0x9202 // PTP_OC_NIKON_EndLiveView
        const val OPERATION_GET_LIVE_VIEW_IMG: Int = 0x9203 // PTP_OC_NIKON_GetLiveViewImg
        const val OPERATION_INITIATE_CAPTURE_REC_IN_MEDIA: Int = 0x9207 // PTP_OC_NIKON_InitiateCaptureRecInMedia

        // Tham số cho ptp_nikon_capture2 (libgphoto2 camlibs/ptp2/ptp.h):
        // af ? 0xfffffffe : 0xffffffff, target = 0 (media card)
        const val CAPTURE_AF_ENABLED: Int = -2 // 0xFFFFFFFE
        const val CAPTURE_AF_DISABLED: Int = -1 // 0xFFFFFFFF
        const val CAPTURE_TARGET_MEDIA: Int = 0

        const val CAPTURE_COMMAND_TIMEOUT_MS: Int = 10_000
        const val DEFAULT_READY_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_POLL_INTERVAL_MS: Long = 100L
        const val DEFAULT_LIVE_VIEW_BUSY_RETRIES: Int = 20
        const val DEFAULT_LIVE_VIEW_RETRY_DELAY_MS: Long = 50L
        const val DEFAULT_MAX_MALFORMED_FRAMES: Int = 3
        private const val END_LIVE_VIEW_CLEANUP_TIMEOUT_MS: Int = 500

        private val DEVICE_READY_OK_CODES: Set<Int> = setOf(
            PtpConstants.RESPONSE_OK,
            PtpConstants.RESPONSE_DEVICE_BUSY
        )
    }
}

package com.example.n_control.nikon

import com.example.n_control.ptp.DeviceInfo
import com.example.n_control.ptp.DeviceInfoParser
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport

/**
 * Lớp điều khiển máy ảnh Nikon ở tầng giao thức (thuần Kotlin, không import `android.*`).
 * Mọi lệnh PTP đều đi qua [PtpSession].
 */
class NikonCamera(
    private val session: PtpSession
) : AutoCloseable {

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
        return DeviceInfoParser.parse(payload)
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
        session.closeSession(timeoutMs = timeoutMs)
    }

    override fun close() {
        session.close()
    }

    companion object {
        // Nguồn: libgphoto2 camlibs/ptp2/ptp.h (PTP_OC_NIKON_StartLiveView)
        const val OPERATION_START_LIVE_VIEW: Int = 0x9201
    }
}

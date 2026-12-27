package com.example.n_control.nikon

import com.example.n_control.ptp.DeviceInfo
import com.example.n_control.ptp.DeviceInfoParser
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpProtocolException
import com.example.n_control.ptp.PtpSession

/**
 * Lớp điều khiển máy ảnh Nikon ở tầng giao thức (thuần Kotlin, không import `android.*`).
 * Mọi lệnh PTP đều đi qua [PtpSession].
 */
class NikonCamera(
    private val session: PtpSession
) : AutoCloseable {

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

    override fun close() {
        session.close()
    }

    companion object {
        // Nguồn: libgphoto2 camlibs/ptp2/ptp.h (PTP_OC_NIKON_StartLiveView)
        const val OPERATION_START_LIVE_VIEW: Int = 0x9201
    }
}

package com.example.n_control.usb

import com.example.n_control.ptp.PtpTransport
import kotlinx.coroutines.flow.Flow

/**
 * Thông tin rút gọn của một thiết bị USB máy ảnh, tách khỏi `android.hardware.usb.UsbDevice`
 * để tầng ViewModel có thể kiểm thử bằng unit test thuần JVM.
 */
data class UsbCameraDevice(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val productName: String?
) {
    val displayName: String
        get() = productName?.takeIf { it.isNotBlank() } ?: deviceName
}

/**
 * Sự kiện vòng đời USB từ hệ điều hành: cắm cáp, rút cáp và kết quả cấp quyền USB.
 */
sealed interface UsbEvent {
    data class Attached(val device: UsbCameraDevice) : UsbEvent
    data class Detached(val device: UsbCameraDevice) : UsbEvent
    data class PermissionResult(val device: UsbCameraDevice, val granted: Boolean) : UsbEvent
}

/**
 * Cổng giao tiếp với lớp USB Host của hệ điều hành (quét thiết bị, xin quyền, mở [PtpTransport]).
 */
interface UsbCameraPort {
    val events: Flow<UsbEvent>
    fun findNikonCamera(): UsbCameraDevice?
    fun hasPermission(device: UsbCameraDevice): Boolean
    fun requestPermission(device: UsbCameraDevice)
    fun openTransport(device: UsbCameraDevice): PtpTransport
}

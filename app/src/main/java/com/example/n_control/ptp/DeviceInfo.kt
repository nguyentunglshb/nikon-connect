package com.example.n_control.ptp

/**
 * Thông tin thiết bị trả về từ lệnh PTP `GetDeviceInfo` (0x1001).
 * Nguồn đối chiếu cấu trúc trường: chuẩn ISO 15740 và libgphoto2 `camlibs/ptp2/ptp-pack.c` (`ptp_unpack_DI`).
 */
data class DeviceInfo(
    val standardVersion: Int,
    val vendorExtensionId: Long,
    val vendorExtensionVersion: Int,
    val vendorExtensionDesc: String,
    val functionalMode: Int,
    val operationsSupported: Set<Int>,
    val eventsSupported: Set<Int>,
    val devicePropertiesSupported: Set<Int>,
    val captureFormats: Set<Int>,
    val imageFormats: Set<Int>,
    val manufacturer: String,
    val model: String,
    val deviceVersion: String,
    val serialNumber: String
)

/**
 * Giải mã payload nhị phân của `GetDeviceInfo` (0x1001) thành [DeviceInfo].
 */
object DeviceInfoParser {
    fun parse(data: ByteArray): DeviceInfo {
        val reader = PtpBinaryReader(data)
        val standardVersion = reader.readUInt16()
        val vendorExtensionId = reader.readUInt32()
        val vendorExtensionVersion = reader.readUInt16()
        val vendorExtensionDesc = reader.readPtpString()
        val functionalMode = reader.readUInt16()
        val operationsSupported = reader.readUInt16Array().toSet()
        val eventsSupported = reader.readUInt16Array().toSet()
        val devicePropertiesSupported = reader.readUInt16Array().toSet()
        val captureFormats = reader.readUInt16Array().toSet()
        val imageFormats = reader.readUInt16Array().toSet()
        val manufacturer = reader.readPtpString()
        val model = reader.readPtpString()
        val deviceVersion = reader.readPtpString()
        val serialNumber = if (reader.hasRemaining()) reader.readPtpString() else ""

        return DeviceInfo(
            standardVersion = standardVersion,
            vendorExtensionId = vendorExtensionId,
            vendorExtensionVersion = vendorExtensionVersion,
            vendorExtensionDesc = vendorExtensionDesc,
            functionalMode = functionalMode,
            operationsSupported = operationsSupported,
            eventsSupported = eventsSupported,
            devicePropertiesSupported = devicePropertiesSupported,
            captureFormats = captureFormats,
            imageFormats = imageFormats,
            manufacturer = manufacturer,
            model = model,
            deviceVersion = deviceVersion,
            serialNumber = serialNumber
        )
    }
}

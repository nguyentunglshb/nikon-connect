package com.example.nikonremote

import android.hardware.usb.*
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val firmware: String,
    val operations: Set<Int>
)

/** Giao tiếp PTP qua USB. Mọi hàm đều chặn luồng: gọi ở luồng nền. */
class NikonPtp(manager: UsbManager, device: UsbDevice) : AutoCloseable {
    private val intf: UsbInterface
    private val epIn: UsbEndpoint
    private val epOut: UsbEndpoint
    private val conn: UsbDeviceConnection
    private var transactionId = 0

    init {
        // Interface class 6 = Still Image (PTP)
        intf = (0 until device.interfaceCount).map { device.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE }
            ?: throw IOException("Không thấy giao tiếp PTP. Đặt USB trên máy là MTP/PTP.")
        val bulk = (0 until intf.endpointCount).map { intf.getEndpoint(it) }
            .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        epIn = bulk.first { it.direction == UsbConstants.USB_DIR_IN }
        epOut = bulk.first { it.direction == UsbConstants.USB_DIR_OUT }
        conn = manager.openDevice(device) ?: throw IOException("Không mở được thiết bị")
        // force = true: giành lại interface nếu hệ thống đang giữ
        if (!conn.claimInterface(intf, true)) {
            conn.close()
            throw IOException("Không claim được interface, thử rút cáp và cắm lại")
        }
    }

    fun getDeviceInfo(): DeviceInfo {
        // GetDeviceInfo (0x1001) không cần mở session
        val data = transaction(0x1001) ?: throw IOException("Máy không trả dữ liệu")
        return parseDeviceInfo(data)
    }

    /** Cần cho các bước sau (chụp, live view). */
    fun openSession() {
        transactionId = 0
        transaction(0x1002, 1, okCodes = setOf(0x2001, 0x201E)) // 0x201E: đã mở sẵn
    }

    fun transaction(
        code: Int,
        vararg params: Int,
        okCodes: Set<Int> = setOf(0x2001)
    ): ByteArray? {
        val length = 12 + params.size * 4
        val cmd = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
        cmd.putInt(length).putShort(1).putShort(code.toShort()).putInt(transactionId++)
        params.forEach { cmd.putInt(it) }
        if (conn.bulkTransfer(epOut, cmd.array(), length, TIMEOUT) != length) {
            throw IOException("Gửi lệnh thất bại")
        }

        var data: ByteArray? = null
        var container = readContainer()
        if (container.type() == 2) { // Data
            data = container.copyOfRange(12, container.size)
            container = readContainer()
        }
        if (container.type() != 3) throw IOException("Phản hồi không hợp lệ")
        val response = container.u16(6)
        if (response !in okCodes) throw IOException("Máy báo lỗi 0x%04X".format(response))
        return data
    }

    private fun readContainer(): ByteArray {
        val chunk = ByteArray(16 * 1024)
        var n = conn.bulkTransfer(epIn, chunk, chunk.size, TIMEOUT)
        if (n == 0) n = conn.bulkTransfer(epIn, chunk, chunk.size, TIMEOUT) // gói rỗng (ZLP)
        if (n < 12) throw IOException("Không nhận được phản hồi")

        val total = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
        if (total < 12 || total > MAX_SIZE) throw IOException("Độ dài gói bất thường: $total")
        val result = ByteArray(total)
        var offset = minOf(n, total)
        chunk.copyInto(result, 0, 0, offset)
        while (offset < total) {
            n = conn.bulkTransfer(epIn, chunk, chunk.size, TIMEOUT)
            if (n <= 0) throw IOException("Mất dữ liệu giữa chừng")
            val count = minOf(n, total - offset)
            chunk.copyInto(result, offset, 0, count)
            offset += count
        }
        return result
    }

    private fun ByteArray.u16(at: Int) =
        (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

    private fun ByteArray.type() = u16(4)

    private fun parseDeviceInfo(data: ByteArray): DeviceInfo {
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun u16() = b.short.toInt() and 0xFFFF
        fun string(): String {
            val chars = b.get().toInt() and 0xFF
            val s = String(CharArray(chars) { b.char })
            return s.trimEnd('\u0000')
        }
        fun array() = List(b.int) { u16() }

        u16(); b.int; u16(); string(); u16() // phiên bản, phần mở rộng, chế độ
        val operations = array().toSet()
        repeat(4) { array() } // events, properties, capture formats, image formats
        return DeviceInfo(string(), string(), string(), operations)
    }

    override fun close() {
        conn.releaseInterface(intf)
        conn.close()
    }

    private companion object {
        const val TIMEOUT = 3000
        const val MAX_SIZE = 64 * 1024 * 1024
    }
}

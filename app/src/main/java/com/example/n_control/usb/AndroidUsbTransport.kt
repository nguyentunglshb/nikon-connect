package com.example.n_control.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.ptp.validateTransferBounds
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cài đặt [PtpTransport] trên Android USB Host API (bulk IN/OUT trên Still Image interface).
 *
 * Mọi lời gọi [write], [read], [close] và khởi tạo [open] thực hiện I/O USB chặn luồng,
 * cần chạy ngoài main thread.
 */
class AndroidUsbTransport private constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val endpointIn: UsbEndpoint,
    private val endpointOut: UsbEndpoint
) : PtpTransport {

    private val closed = AtomicBoolean(false)

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMs: Int
    ) {
        validateTransferBounds(buffer.size, offset, length, timeoutMs)
        ensureOpen()

        if (length == 0) {
            val transferred = connection.bulkTransfer(endpointOut, buffer, offset, 0, timeoutMs)
            if (transferred < 0) {
                throw PtpTransportException("Gửi gói rỗng USB thất bại (mã: $transferred)")
            }
            return
        }

        var written = 0
        while (written < length) {
            val chunkLength = minOf(length - written, MAX_BULK_TRANSFER_SIZE)
            val transferred = connection.bulkTransfer(
                endpointOut,
                buffer,
                offset + written,
                chunkLength,
                timeoutMs
            )
            if (transferred <= 0) {
                throw PtpTransportException(
                    "Gửi dữ liệu USB thất bại tại byte $written/$length (mã: $transferred)"
                )
            }
            written += transferred
        }
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMs: Int
    ): Int {
        validateTransferBounds(buffer.size, offset, length, timeoutMs)
        ensureOpen()
        if (length == 0) return 0

        val requestLength = minOf(length, MAX_BULK_TRANSFER_SIZE)
        val transferred = connection.bulkTransfer(
            endpointIn,
            buffer,
            offset,
            requestLength,
            timeoutMs
        )
        if (transferred < 0) {
            throw PtpTransportException("Đọc dữ liệu USB thất bại hoặc quá thời gian (mã: $transferred)")
        }
        return transferred
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            connection.releaseInterface(usbInterface)
        } finally {
            connection.close()
        }
    }

    private fun ensureOpen() {
        if (closed.get()) {
            throw PtpTransportException("Kết nối USB đã đóng")
        }
    }

    companion object {
        // Giới hạn an toàn cho một lần bulkTransfer trên Android USB Host.
        private const val MAX_BULK_TRANSFER_SIZE = 16 * 1024

        /**
         * Tìm interface Still Image (PTP, USB class 6), cặp bulk endpoint IN/OUT,
         * mở kết nối và claim interface từ [UsbManager].
         */
        fun open(manager: UsbManager, device: UsbDevice): AndroidUsbTransport {
            val ptpInterface = (0 until device.interfaceCount)
                .asSequence()
                .map { device.getInterface(it) }
                .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE }
                ?: throw PtpTransportException(
                    "Không tìm thấy giao tiếp PTP (Still Image). Hãy kiểm tra chế độ USB trên máy ảnh."
                )

            var bulkIn: UsbEndpoint? = null
            var bulkOut: UsbEndpoint? = null
            for (index in 0 until ptpInterface.endpointCount) {
                val endpoint = ptpInterface.getEndpoint(index)
                if (endpoint.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                when (endpoint.direction) {
                    UsbConstants.USB_DIR_IN -> if (bulkIn == null) bulkIn = endpoint
                    UsbConstants.USB_DIR_OUT -> if (bulkOut == null) bulkOut = endpoint
                }
            }

            val epIn = bulkIn ?: throw PtpTransportException("Không tìm thấy endpoint USB bulk IN")
            val epOut = bulkOut ?: throw PtpTransportException("Không tìm thấy endpoint USB bulk OUT")

            val connection = manager.openDevice(device)
                ?: throw PtpTransportException("Không mở được thiết bị USB (kiểm tra quyền USB)")

            // force = true để giành lại interface nếu hệ thống đang giữ
            val claimed = try {
                connection.claimInterface(ptpInterface, true)
            } catch (t: Throwable) {
                connection.close()
                throw t
            }
            if (!claimed) {
                connection.close()
                throw PtpTransportException("Không claim được interface USB, hãy thử rút cáp và cắm lại")
            }

            return AndroidUsbTransport(
                connection = connection,
                usbInterface = ptpInterface,
                endpointIn = epIn,
                endpointOut = epOut
            )
        }
    }
}

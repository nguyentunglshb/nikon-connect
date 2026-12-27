package com.example.n_control.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.merge

/**
 * Triển khai [UsbCameraPort] bằng Android USB Host API.
 * Luôn giữ `applicationContext` để tránh rò rỉ Activity.
 *
 * Lưu ý AOSP: `ACTION_USB_DEVICE_ATTACHED` chỉ gửi tới Activity qua `<intent-filter>` trong
 * Manifest (`onCreate`/`onNewIntent`), không phát tới dynamic `BroadcastReceiver`.
 * Activity cần gọi [onUsbIntent] (hoặc `ConnectionViewModel.refreshConnection()`) khi nhận intent.
 */
class AndroidUsbCameraPort(context: Context) : UsbCameraPort {

    private val appContext: Context = context.applicationContext
    private val usbManager: UsbManager =
        appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val permissionAction: String = "${appContext.packageName}.USB_PERMISSION"
    private val attachedEvents = MutableSharedFlow<UsbEvent>(extraBufferCapacity = 8)

    private val broadcastEvents: Flow<UsbEvent> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val usbDevice = IntentCompat.getParcelableExtra(
                    intent,
                    UsbManager.EXTRA_DEVICE,
                    UsbDevice::class.java
                ) ?: return
                if (usbDevice.vendorId != NIKON_VENDOR_ID) return

                val cameraDevice = usbDevice.toCameraDevice()
                when (intent.action) {
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                        trySend(UsbEvent.Detached(cameraDevice))
                    }
                    permissionAction -> {
                        val granted = intent.getBooleanExtra(
                            UsbManager.EXTRA_PERMISSION_GRANTED,
                            false
                        )
                        trySend(UsbEvent.PermissionResult(cameraDevice, granted))
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        awaitClose {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }

    override val events: Flow<UsbEvent> = merge(attachedEvents, broadcastEvents)

    /**
     * Chuyển tiếp Intent `ACTION_USB_DEVICE_ATTACHED` nhận được từ Activity (`onCreate`/`onNewIntent`).
     */
    fun onUsbIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val usbDevice = IntentCompat.getParcelableExtra(
            intent,
            UsbManager.EXTRA_DEVICE,
            UsbDevice::class.java
        ) ?: return
        if (usbDevice.vendorId != NIKON_VENDOR_ID) return
        attachedEvents.tryEmit(UsbEvent.Attached(usbDevice.toCameraDevice()))
    }

    override fun findNikonCamera(): UsbCameraDevice? {
        val nikonDevices = usbManager.deviceList.values
            .filter { it.vendorId == NIKON_VENDOR_ID }
        if (nikonDevices.isEmpty()) return null

        val preferred = nikonDevices.firstOrNull { device ->
            (0 until device.interfaceCount).any { idx ->
                device.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE
            }
        } ?: nikonDevices.first()
        return preferred.toCameraDevice()
    }

    override fun hasPermission(device: UsbCameraDevice): Boolean {
        val usbDevice = findAndroidDevice(device.deviceId) ?: return false
        return usbManager.hasPermission(usbDevice)
    }

    override fun requestPermission(device: UsbCameraDevice) {
        val usbDevice = findAndroidDevice(device.deviceId) ?: return
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(permissionAction).setPackage(appContext.packageName)
        val pendingIntent = PendingIntent.getBroadcast(appContext, device.deviceId, intent, flags)
        usbManager.requestPermission(usbDevice, pendingIntent)
    }

    override fun openTransport(device: UsbCameraDevice): PtpTransport {
        val usbDevice = findAndroidDevice(device.deviceId)
            ?: throw PtpTransportException("Không còn thấy thiết bị USB (có thể cáp đã rút)")
        return AndroidUsbTransport.open(usbManager, usbDevice)
    }

    private fun findAndroidDevice(deviceId: Int): UsbDevice? =
        usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId }

    private fun UsbDevice.toCameraDevice(): UsbCameraDevice = UsbCameraDevice(
        deviceId = deviceId,
        deviceName = deviceName,
        vendorId = vendorId,
        productId = productId,
        productName = productName
    )

    companion object {
        // Nikon Corporation USB Vendor ID (0x04B0)
        const val NIKON_VENDOR_ID: Int = 0x04B0
    }
}

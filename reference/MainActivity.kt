package com.example.nikonremote

import android.app.Activity
import android.app.PendingIntent
import android.content.*
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

private const val ACTION_PERMISSION = "com.example.nikonremote.USB_PERMISSION"
private const val NIKON_VENDOR_ID = 0x04B0

class MainActivity : Activity() {
    private lateinit var text: TextView
    private val usb by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connect()
            else text.text = "Bạn chưa cấp quyền USB"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            textSize = 18f
            setPadding(48, 96, 48, 48)
            setOnClickListener { connect() } // chạm để thử lại
        }
        setContentView(text)
        ContextCompat.registerReceiver(
            this, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        connect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        connect()
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    private fun connect() {
        val camera = usb.deviceList.values.firstOrNull { it.vendorId == NIKON_VENDOR_ID }
        if (camera == null) {
            text.text = "Cắm máy Nikon vào rồi chạm màn hình"
            return
        }
        if (usb.hasPermission(camera)) readInfo(camera) else askPermission(camera)
    }

    private fun askPermission(device: UsbDevice) {
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(ACTION_PERMISSION).setPackage(packageName)
        usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, flags))
    }

    private fun readInfo(device: UsbDevice) {
        text.text = "Đang đọc thông tin máy..."
        thread {
            val message = try {
                NikonPtp(usb, device).use { ptp ->
                    val info = ptp.getDeviceInfo()
                    val liveView = if (0x9201 in info.operations) "có" else "chưa thấy"
                    "${info.manufacturer} ${info.model}\nFirmware: ${info.firmware}\n" +
                        "Số lệnh hỗ trợ: ${info.operations.size}\nLệnh live view: $liveView"
                }
            } catch (e: Exception) {
                "Lỗi: ${e.message}"
            }
            runOnUiThread { text.text = message }
        }
    }
}

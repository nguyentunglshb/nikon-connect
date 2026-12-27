package com.example.n_control.usb

import android.content.Context
import java.io.File

/**
 * Lưu khung Live View raw ra bộ nhớ ngoài/nội bộ của app để kiểm tra header ở T13/T14.
 */
fun interface LiveViewFrameStore {
    /** Lưu [bytes] và trả về đường dẫn file đã lưu. */
    fun saveFrame(bytes: ByteArray): String
}

class AndroidLiveViewFrameStore(
    context: Context,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : LiveViewFrameStore {

    private val appContext: Context = context.applicationContext

    override fun saveFrame(bytes: ByteArray): String {
        val baseDir = appContext.getExternalFilesDir(LIVE_VIEW_DIR)
            ?: File(appContext.filesDir, LIVE_VIEW_DIR)
        if (!baseDir.exists()) {
            baseDir.mkdirs()
        }
        val file = File(baseDir, "zf_liveview_${nowMs()}.bin")
        file.writeBytes(bytes)
        return file.absolutePath
    }

    companion object {
        private const val LIVE_VIEW_DIR = "liveview"
    }
}

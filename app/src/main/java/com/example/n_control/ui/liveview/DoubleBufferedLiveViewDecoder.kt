package com.example.n_control.ui.liveview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.n_control.nikon.LiveViewFrame

/**
 * Kết quả decode kèm [sequenceNumber] để Compose luôn nhận diện khung hình mới
 * ngay cả khi [DoubleBufferedLiveViewDecoder] tái sử dụng lại cùng một instance [Bitmap].
 */
data class RenderedLiveViewFrame(
    val sequenceNumber: Long,
    val image: ImageBitmap,
    val width: Int,
    val height: Int
)

/**
 * Bộ giải mã JPEG zero-copy dùng kỹ thuật double-buffering 2 [Bitmap] (`inBitmap`).
 *
 * Hai buffer A/B được luân phiên để luồng decode không bao giờ ghi đè lên [Bitmap] mà
 * RenderThread đang vẽ, đồng thời tránh cấp phát vùng nhớ Bitmap mới ở ~30fps suốt 10 phút.
 * Chỉ gọi [decode] tuần tự trên một luồng nền duy nhất.
 */
class DoubleBufferedLiveViewDecoder {
    private var bufferA: Bitmap? = null
    private var bufferB: Bitmap? = null
    private var useBufferA: Boolean = true

    @Synchronized
    fun decode(frame: LiveViewFrame): RenderedLiveViewFrame? {
        val slice = frame.jpegSlice
        val reusable = if (useBufferA) bufferA else bufferB
        val options = BitmapFactory.Options().apply {
            inMutable = true
            inSampleSize = 1
            inPreferredConfig = Bitmap.Config.ARGB_8888
            if (reusable != null && !reusable.isRecycled) {
                inBitmap = reusable
            }
        }

        val bitmap = try {
            BitmapFactory.decodeByteArray(frame.rawBytes, slice.offset, slice.length, options)
        } catch (_: IllegalArgumentException) {
            // Kích thước khung hình thay đổi khiến inBitmap không tương thích -> cấp phát lại sạch
            options.inBitmap = null
            BitmapFactory.decodeByteArray(frame.rawBytes, slice.offset, slice.length, options)
        } ?: return null

        if (useBufferA) {
            bufferA = bitmap
        } else {
            bufferB = bitmap
        }
        useBufferA = !useBufferA

        return RenderedLiveViewFrame(
            sequenceNumber = frame.sequenceNumber,
            image = bitmap.asImageBitmap(),
            width = bitmap.width,
            height = bitmap.height
        )
    }

    /**
     * Bỏ tham chiếu tới 2 buffer để GC thu hồi an toàn (không gọi `recycle()` đột ngột
     * khi Compose RenderThread có thể vẫn đang giữ khung cuối cùng).
     */
    @Synchronized
    fun reset() {
        bufferA = null
        bufferB = null
        useBufferA = true
    }
}

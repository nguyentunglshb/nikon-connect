package com.example.n_control.nikon

import com.example.n_control.ptp.DevicePropDesc
import com.example.n_control.ptp.PtpPropValue
import kotlin.math.roundToInt

/**
 * Mã thuộc tính phơi sáng chuẩn PTP và phần mở rộng Nikon.
 * Nguồn đối chiếu: libgphoto2 `camlibs/ptp2/ptp.h`.
 */
object NikonExposureProperties {
    const val F_NUMBER: Int = 0x5007 // PTP_DPC_FNumber
    const val EXPOSURE_TIME: Int = 0x500D // PTP_DPC_ExposureTime (1/10000 s)
    const val EXPOSURE_INDEX: Int = 0x500F // PTP_DPC_ExposureIndex (ISO)
    const val NIKON_EXPOSURE_TIME: Int = 0xD100 // PTP_DPC_NIKON_ExposureTime (num<<16 | den)

    // Giá trị đặc biệt trên Nikon ExposureTime (0xD100) — libgphoto2 camlibs/ptp2/config.c
    const val SHUTTER_BULB: Long = 0xFFFF_FFFFL
    const val SHUTTER_TIME: Long = 0xFFFF_FFFEL
    const val SHUTTER_X250: Long = 0xFFFF_FFFDL
    const val ISO_AUTO_SENTINEL: Long = 0xFFFFL
}

/**
 * Một lựa chọn phơi sáng gồm giá trị thô gửi qua PTP và nhãn hiển thị cho người dùng.
 */
data class ExposureOption(
    val rawValue: Long,
    val label: String
)

/**
 * Trạng thái một thông số phơi sáng (ISO, khẩu độ hoặc tốc độ màn trập).
 */
data class ExposureParameter(
    val propertyCode: Int,
    val dataType: Int,
    val current: ExposureOption,
    val options: List<ExposureOption>,
    val isWritable: Boolean
)

/**
 * Bộ 3 thông số phơi sáng chính đọc từ máy ảnh Nikon.
 * Các trường có thể `null` nếu máy ảnh không báo hỗ trợ thuộc tính tương ứng.
 */
data class ExposureSettings(
    val iso: ExposureParameter?,
    val aperture: ExposureParameter?,
    val shutterSpeed: ExposureParameter?
)

/**
 * Chuyển đổi [DevicePropDesc] sang [ExposureParameter] kèm danh sách tùy chọn đã định dạng nhãn.
 */
fun DevicePropDesc.toExposureParameter(formatter: (Long) -> String): ExposureParameter? {
    val currentRaw = (currentValue as? PtpPropValue.IntValue)?.value ?: return null
    val options = allowedValues
        .mapNotNull { it as? PtpPropValue.IntValue }
        .map { ExposureOption(rawValue = it.value, label = formatter(it.value)) }
    val currentOption = options.firstOrNull { it.rawValue == currentRaw }
        ?: ExposureOption(rawValue = currentRaw, label = formatter(currentRaw))
    return ExposureParameter(
        propertyCode = propertyCode,
        dataType = dataType,
        current = currentOption,
        options = options,
        isWritable = writable && options.isNotEmpty()
    )
}

/** Định dạng giá trị ISO (PTP `0x500F`). */
fun formatIsoValue(rawValue: Long): String = when (rawValue) {
    NikonExposureProperties.ISO_AUTO_SENTINEL -> "Auto"
    else -> rawValue.toString()
}

/**
 * Định dạng khẩu độ từ `PTP_DPC_FNumber` (`0x5007`, đơn vị f-number × 100).
 * Ví dụ: `140` -> `"f/1.4"`, `280` -> `"f/2.8"`, `800` -> `"f/8"`, `1100` -> `"f/11"`.
 */
fun formatApertureValue(rawValue: Long): String {
    if (rawValue <= 0L) return "f/--"
    val whole = rawValue / 100L
    val hundredths = rawValue % 100L
    return when {
        hundredths == 0L -> "f/$whole"
        hundredths % 10L == 0L -> "f/$whole.${hundredths / 10L}"
        else -> "f/$whole.${hundredths.toString().padStart(2, '0')}"
    }
}

/**
 * Định dạng tốc độ màn trập Nikon từ `PTP_DPC_NIKON_ExposureTime` (`0xD100`):
 * 16 bit cao là tử số (`numerator`), 16 bit thấp là mẫu số (`denominator`).
 * Ví dụ: `0x0001_007D` -> `"1/125"`, `0x000A_000A` -> `"1\""`, `0x0005_000A` -> `"0.5\""`.
 */
fun formatNikonShutterSpeed(rawValue: Long): String {
    when (rawValue) {
        NikonExposureProperties.SHUTTER_BULB -> return "Bulb"
        NikonExposureProperties.SHUTTER_TIME -> return "Time"
        NikonExposureProperties.SHUTTER_X250 -> return "X250"
    }
    val numerator = (rawValue ushr 16) and 0xFFFFL
    val denominator = rawValue and 0xFFFFL
    if (numerator == 0L || denominator == 0L) return "--"

    return if (numerator < denominator) {
        val seconds = numerator.toDouble() / denominator.toDouble()
        // Nếu dạng 1/N (vd 1/125, 1/4000) hiển thị phân số; nếu >= 0.3s (vd 5/10 = 0.5") hiển thị thập phân
        if (numerator == 1L) {
            "1/$denominator"
        } else if (seconds >= 0.3) {
            formatSecondsDecimal(seconds)
        } else {
            val inverse = (denominator.toDouble() / numerator.toDouble()).roundToInt()
            "1/$inverse"
        }
    } else {
        formatSecondsDecimal(numerator.toDouble() / denominator.toDouble())
    }
}

/**
 * Định dạng tốc độ màn trập chuẩn PTP từ `PTP_DPC_ExposureTime` (`0x500D`, đơn vị 1/10.000 giây).
 */
fun formatStandardExposureTime(rawValue: Long): String {
    if (rawValue == NikonExposureProperties.SHUTTER_BULB) return "Bulb"
    if (rawValue <= 0L) return "--"
    val seconds = rawValue.toDouble() / 10_000.0
    return if (seconds >= 0.3) {
        formatSecondsDecimal(seconds)
    } else {
        val denominator = (10_000.0 / rawValue.toDouble()).roundToInt().coerceAtLeast(1)
        "1/$denominator"
    }
}

private fun formatSecondsDecimal(seconds: Double): String {
    val tenths = (seconds * 10.0).roundToInt()
    val whole = tenths / 10
    val frac = tenths % 10
    return if (frac == 0) {
        "${whole}\""
    } else {
        "${whole}.${frac}\""
    }
}

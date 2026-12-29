package com.example.n_control.ptp

/**
 * Mã kiểu dữ liệu chuẩn PTP cho Device Property (`PTP_DTC_*`).
 * Nguồn đối chiếu: libgphoto2 `camlibs/ptp2/ptp.h`.
 */
object PtpDataType {
    const val INT8: Int = 0x0001
    const val UINT8: Int = 0x0002
    const val INT16: Int = 0x0003
    const val UINT16: Int = 0x0004
    const val INT32: Int = 0x0005
    const val UINT32: Int = 0x0006
    const val STRING: Int = 0xFFFF
}

/**
 * Giá trị một thuộc tính thiết bị PTP sau khi giải mã.
 */
sealed interface PtpPropValue {
    data class IntValue(val value: Long) : PtpPropValue
    data class StringValue(val value: String) : PtpPropValue
}

/**
 * Ràng buộc tập giá trị hợp lệ của một Device Property theo ISO 15740 (`FormFlag`).
 */
sealed interface DevicePropForm {
    data object None : DevicePropForm
    data class Range(
        val min: PtpPropValue,
        val max: PtpPropValue,
        val step: PtpPropValue
    ) : DevicePropForm

    data class Enum(val values: List<PtpPropValue>) : DevicePropForm
}

/**
 * Mô tả đầy đủ của một thuộc tính thiết bị trả về từ `GetDevicePropDesc` (`0x1014`).
 * Nguồn đối chiếu cấu trúc nhị phân: ISO 15740 & libgphoto2 `camlibs/ptp2/ptp-pack.c` (`ptp_unpack_DPD`).
 */
data class DevicePropDesc(
    val propertyCode: Int,
    val dataType: Int,
    val writable: Boolean,
    val factoryDefault: PtpPropValue,
    val currentValue: PtpPropValue,
    val form: DevicePropForm
) {
    /**
     * Danh sách giá trị hợp lệ có thể chọn (từ `Enum` hoặc mở rộng từ `Range` số nguyên).
     */
    val allowedValues: List<PtpPropValue>
        get() = when (form) {
            DevicePropForm.None -> emptyList()
            is DevicePropForm.Enum -> form.values
            is DevicePropForm.Range -> expandIntegerRange(form)
        }

    private companion object {
        const val MAX_RANGE_EXPANSION = 512

        fun expandIntegerRange(range: DevicePropForm.Range): List<PtpPropValue> {
            val min = (range.min as? PtpPropValue.IntValue)?.value ?: return emptyList()
            val max = (range.max as? PtpPropValue.IntValue)?.value ?: return emptyList()
            val step = (range.step as? PtpPropValue.IntValue)?.value ?: return emptyList()
            if (step <= 0L || max < min) return emptyList()

            val result = mutableListOf<PtpPropValue>()
            var current = min
            while (current <= max && result.size < MAX_RANGE_EXPANSION) {
                result.add(PtpPropValue.IntValue(current))
                if (max - current < step) break
                current += step
            }
            return result
        }
    }
}

/**
 * Giải mã payload nhị phân của `GetDevicePropDesc` (`0x1014`) thành [DevicePropDesc].
 */
object DevicePropDescParser {
    private const val FORM_NONE = 0x00
    private const val FORM_RANGE = 0x01
    private const val FORM_ENUM = 0x02

    fun parse(data: ByteArray): DevicePropDesc {
        val reader = PtpBinaryReader(data)
        val propertyCode = reader.readUInt16()
        val dataType = reader.readUInt16()
        val getSet = reader.readUInt8()
        val writable = when (getSet) {
            0x00 -> false
            0x01 -> true
            else -> throw PtpProtocolException("Giá trị GetSet không hợp lệ trong DevicePropDesc: $getSet")
        }

        val factoryDefault = readValue(reader, dataType)
        val currentValue = readValue(reader, dataType)
        val formFlag = reader.readUInt8()
        val form = when (formFlag) {
            FORM_NONE -> DevicePropForm.None
            FORM_RANGE -> DevicePropForm.Range(
                min = readValue(reader, dataType),
                max = readValue(reader, dataType),
                step = readValue(reader, dataType)
            )
            FORM_ENUM -> {
                val count = reader.readUInt16()
                val minBytesPerItem = minElementBytes(dataType)
                if (count * minBytesPerItem > reader.remaining) {
                    throw PtpProtocolException(
                        "Số phần tử Enum ($count) vượt quá dữ liệu còn lại (${reader.remaining} byte)"
                    )
                }
                DevicePropForm.Enum(List(count) { readValue(reader, dataType) })
            }
            else -> throw PtpProtocolException("FormFlag không hợp lệ trong DevicePropDesc: $formFlag")
        }

        return DevicePropDesc(
            propertyCode = propertyCode,
            dataType = dataType,
            writable = writable,
            factoryDefault = factoryDefault,
            currentValue = currentValue,
            form = form
        )
    }

    private fun readValue(reader: PtpBinaryReader, dataType: Int): PtpPropValue =
        when (dataType) {
            PtpDataType.INT8 -> PtpPropValue.IntValue(reader.readInt8().toLong())
            PtpDataType.UINT8 -> PtpPropValue.IntValue(reader.readUInt8().toLong())
            PtpDataType.INT16 -> PtpPropValue.IntValue(reader.readInt16().toLong())
            PtpDataType.UINT16 -> PtpPropValue.IntValue(reader.readUInt16().toLong())
            PtpDataType.INT32 -> PtpPropValue.IntValue(reader.readInt32().toLong())
            PtpDataType.UINT32 -> PtpPropValue.IntValue(reader.readUInt32())
            PtpDataType.STRING -> PtpPropValue.StringValue(reader.readPtpString())
            else -> throw PtpProtocolException(
                "Kiểu dữ liệu PTP chưa hỗ trợ: 0x${dataType.toString(16).uppercase().padStart(4, '0')}"
            )
        }

    private fun minElementBytes(dataType: Int): Int = when (dataType) {
        PtpDataType.INT8, PtpDataType.UINT8, PtpDataType.STRING -> 1
        PtpDataType.INT16, PtpDataType.UINT16 -> 2
        PtpDataType.INT32, PtpDataType.UINT32 -> 4
        else -> 1
    }
}

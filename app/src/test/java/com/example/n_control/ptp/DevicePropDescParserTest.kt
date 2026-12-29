package com.example.n_control.ptp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DevicePropDescParserTest {

    @Test
    fun parse_readsUInt16EnumProperty() {
        val bytes = buildPropDescBytes(
            propertyCode = 0x500F, // ISO
            dataType = PtpDataType.UINT16,
            getSet = 0x01,
            defaultValue = 100L,
            currentValue = 400L,
            formFlag = 0x02,
            enumValues = listOf(100L, 200L, 400L, 800L, 1600L)
        )

        val desc = DevicePropDescParser.parse(bytes)

        assertEquals(0x500F, desc.propertyCode)
        assertEquals(PtpDataType.UINT16, desc.dataType)
        assertTrue(desc.writable)
        assertEquals(PtpPropValue.IntValue(100L), desc.factoryDefault)
        assertEquals(PtpPropValue.IntValue(400L), desc.currentValue)
        assertEquals(
            listOf(100L, 200L, 400L, 800L, 1600L).map { PtpPropValue.IntValue(it) },
            desc.allowedValues
        )
    }

    @Test
    fun parse_readsUInt32EnumIncludingUnsignedHighValues() {
        val bytes = buildPropDescBytes(
            propertyCode = 0xD100, // Nikon ExposureTime
            dataType = PtpDataType.UINT32,
            getSet = 0x00,
            defaultValue = 0x0001_007DL, // 1/125
            currentValue = 0xFFFF_FFFFL, // Bulb
            formFlag = 0x02,
            enumValues = listOf(0x0001_0FA0L, 0x0001_007DL, 0xFFFF_FFFFL)
        )

        val desc = DevicePropDescParser.parse(bytes)

        assertFalse(desc.writable)
        assertEquals(PtpPropValue.IntValue(0xFFFF_FFFFL), desc.currentValue)
        assertEquals(
            listOf(0x0001_0FA0L, 0x0001_007DL, 0xFFFF_FFFFL).map { PtpPropValue.IntValue(it) },
            desc.allowedValues
        )
    }

    @Test
    fun parse_readsRangeFormAndExpandsAllowedValues() {
        val bytes = buildPropDescBytes(
            propertyCode = 0x5010,
            dataType = PtpDataType.INT16,
            getSet = 0x01,
            defaultValue = 0L,
            currentValue = -333L,
            formFlag = 0x01,
            rangeTriple = Triple(-1000L, 1000L, 500L)
        )

        val desc = DevicePropDescParser.parse(bytes)

        assertEquals(PtpPropValue.IntValue(-333L), desc.currentValue)
        assertTrue(desc.form is DevicePropForm.Range)
        assertEquals(
            listOf(-1000L, -500L, 0L, 500L, 1000L).map { PtpPropValue.IntValue(it) },
            desc.allowedValues
        )
    }

    @Test
    fun parse_readsNoneFormAndStringProperty() {
        val out = ByteArrayOutputStream()
        out.writeU16(0xD001)
        out.writeU16(PtpDataType.STRING)
        out.write(0x01)
        out.writePtpString("Default")
        out.writePtpString("Standard")
        out.write(0x00) // FormFlag = None

        val desc = DevicePropDescParser.parse(out.toByteArray())

        assertEquals(PtpPropValue.StringValue("Default"), desc.factoryDefault)
        assertEquals(PtpPropValue.StringValue("Standard"), desc.currentValue)
        assertEquals(DevicePropForm.None, desc.form)
        assertEquals(emptyList<PtpPropValue>(), desc.allowedValues)
    }

    @Test
    fun parse_rejectsMalformedGetSetFormFlagDataTypeAndOversizedEnum() {
        // GetSet không hợp lệ (0x02)
        val badGetSet = buildPropDescBytes(
            propertyCode = 0x500F,
            dataType = PtpDataType.UINT16,
            getSet = 0x02,
            defaultValue = 100L,
            currentValue = 100L,
            formFlag = 0x00
        )
        assertThrows(PtpProtocolException::class.java) { DevicePropDescParser.parse(badGetSet) }

        // FormFlag không hợp lệ (0x09)
        val badForm = buildPropDescBytes(
            propertyCode = 0x500F,
            dataType = PtpDataType.UINT16,
            getSet = 0x01,
            defaultValue = 100L,
            currentValue = 100L,
            formFlag = 0x09
        )
        assertThrows(PtpProtocolException::class.java) { DevicePropDescParser.parse(badForm) }

        // DataType chưa hỗ trợ (0x1234)
        val badType = ByteArrayOutputStream().apply {
            writeU16(0x500F)
            writeU16(0x1234)
            write(0x01)
            writeU16(0)
        }.toByteArray()
        assertThrows(PtpProtocolException::class.java) { DevicePropDescParser.parse(badType) }

        // Enum count quá lớn so với payload còn lại -> chống OOM
        val out = ByteArrayOutputStream()
        out.writeU16(0x500F)
        out.writeU16(PtpDataType.UINT16)
        out.write(0x01)
        out.writeU16(100)
        out.writeU16(100)
        out.write(0x02)
        out.writeU16(5000) // báo 5000 phần tử nhưng không có byte theo sau
        assertThrows(PtpProtocolException::class.java) {
            DevicePropDescParser.parse(out.toByteArray())
        }
    }

    companion object {
        fun buildPropDescBytes(
            propertyCode: Int,
            dataType: Int,
            getSet: Int,
            defaultValue: Long,
            currentValue: Long,
            formFlag: Int,
            enumValues: List<Long> = emptyList(),
            rangeTriple: Triple<Long, Long, Long>? = null
        ): ByteArray {
            val out = ByteArrayOutputStream()
            out.writeU16(propertyCode)
            out.writeU16(dataType)
            out.write(getSet and 0xFF)
            out.writeTypedValue(dataType, defaultValue)
            out.writeTypedValue(dataType, currentValue)
            out.write(formFlag and 0xFF)
            when (formFlag) {
                0x01 -> {
                    val (min, max, step) = requireNotNull(rangeTriple)
                    out.writeTypedValue(dataType, min)
                    out.writeTypedValue(dataType, max)
                    out.writeTypedValue(dataType, step)
                }
                0x02 -> {
                    out.writeU16(enumValues.size)
                    enumValues.forEach { out.writeTypedValue(dataType, it) }
                }
            }
            return out.toByteArray()
        }

        private fun ByteArrayOutputStream.writeTypedValue(dataType: Int, value: Long) {
            when (dataType) {
                PtpDataType.INT8, PtpDataType.UINT8 -> write((value and 0xFF).toInt())
                PtpDataType.INT16, PtpDataType.UINT16 -> writeU16((value and 0xFFFF).toInt())
                PtpDataType.INT32, PtpDataType.UINT32 -> {
                    write((value and 0xFF).toInt())
                    write(((value ushr 8) and 0xFF).toInt())
                    write(((value ushr 16) and 0xFF).toInt())
                    write(((value ushr 24) and 0xFF).toInt())
                }
                else -> error("Unsupported test dataType $dataType")
            }
        }

        private fun ByteArrayOutputStream.writeU16(value: Int) {
            write(value and 0xFF)
            write((value ushr 8) and 0xFF)
        }

        private fun ByteArrayOutputStream.writePtpString(value: String) {
            val withNull = "$value\u0000"
            write(withNull.length)
            for (ch in withNull) {
                writeU16(ch.code)
            }
        }
    }
}

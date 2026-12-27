package com.example.n_control.ptp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class DeviceInfoParserTest {

    @Test
    fun parse_readsFullNikonZfDeviceInfo() {
        val bytes = buildDeviceInfoBytes(
            standardVersion = 100,
            vendorExtensionId = 0x0000_000AL,
            vendorExtensionVersion = 100,
            vendorExtensionDesc = "microsoft.com: 1.0",
            functionalMode = 0,
            operations = listOf(0x1001, 0x1002, 0x100E, 0x9201),
            events = listOf(0x4001, 0x4004),
            deviceProperties = listOf(0x500F, 0x5007, 0x500D),
            captureFormats = listOf(0x3801),
            imageFormats = listOf(0x3801, 0x3000),
            manufacturer = "Nikon Corporation",
            model = "Zf",
            deviceVersion = "V2.00",
            serialNumber = "3001234"
        )

        val info = DeviceInfoParser.parse(bytes)

        assertEquals(100, info.standardVersion)
        assertEquals(0x0000_000AL, info.vendorExtensionId)
        assertEquals(100, info.vendorExtensionVersion)
        assertEquals("microsoft.com: 1.0", info.vendorExtensionDesc)
        assertEquals(0, info.functionalMode)
        assertEquals(setOf(0x1001, 0x1002, 0x100E, 0x9201), info.operationsSupported)
        assertEquals(setOf(0x4001, 0x4004), info.eventsSupported)
        assertEquals(setOf(0x500F, 0x5007, 0x500D), info.devicePropertiesSupported)
        assertEquals(setOf(0x3801), info.captureFormats)
        assertEquals(setOf(0x3801, 0x3000), info.imageFormats)
        assertEquals("Nikon Corporation", info.manufacturer)
        assertEquals("Zf", info.model)
        assertEquals("V2.00", info.deviceVersion)
        assertEquals("3001234", info.serialNumber)
    }

    @Test
    fun parse_handlesEmptyStringsAndMissingOptionalSerialNumber() {
        val bytes = buildDeviceInfoBytes(
            vendorExtensionDesc = "",
            operations = emptyList(),
            events = emptyList(),
            deviceProperties = emptyList(),
            captureFormats = emptyList(),
            imageFormats = emptyList(),
            manufacturer = "Nikon",
            model = "Zf",
            deviceVersion = "V1.00",
            serialNumber = null
        )

        val info = DeviceInfoParser.parse(bytes)

        assertEquals("", info.vendorExtensionDesc)
        assertEquals(emptySet<Int>(), info.operationsSupported)
        assertEquals("Nikon", info.manufacturer)
        assertEquals("Zf", info.model)
        assertEquals("V1.00", info.deviceVersion)
        assertEquals("", info.serialNumber)
    }

    @Test
    fun parse_handlesStringWithoutTrailingNullTerminator() {
        val out = ByteArrayOutputStream()
        // 3 ký tự UTF-16LE "Zf1" không có '\u0000' ở cuối
        out.write(3)
        out.writeU16('Z'.code)
        out.writeU16('f'.code)
        out.writeU16('1'.code)

        val reader = PtpBinaryReader(out.toByteArray())
        assertEquals("Zf1", reader.readPtpString())
    }

    @Test
    fun parse_throwsProtocolExceptionOnTruncatedPayload() {
        val valid = buildDeviceInfoBytes(
            manufacturer = "Nikon Corporation",
            model = "Zf",
            deviceVersion = "V2.00",
            serialNumber = "3001234"
        )
        val truncated = valid.copyOfRange(0, valid.size - 5)

        assertThrows(PtpProtocolException::class.java) {
            DeviceInfoParser.parse(truncated)
        }
        assertThrows(PtpProtocolException::class.java) {
            DeviceInfoParser.parse(ByteArray(0))
        }
    }

    @Test
    fun parse_throwsProtocolExceptionWhenArrayCountExceedsRemainingBytes() {
        val out = ByteArrayOutputStream()
        out.writeU16(100) // standardVersion
        out.writeU32(0) // vendorExtensionId
        out.writeU16(100) // vendorExtensionVersion
        out.write(0) // vendorExtensionDesc = ""
        out.writeU16(0) // functionalMode
        out.writeU32(1_000_000) // operationsSupported count quá lớn so với payload

        assertThrows(PtpProtocolException::class.java) {
            DeviceInfoParser.parse(out.toByteArray())
        }
    }

    companion object {
        fun buildDeviceInfoBytes(
            standardVersion: Int = 100,
            vendorExtensionId: Long = 0x0000_000AL,
            vendorExtensionVersion: Int = 100,
            vendorExtensionDesc: String = "",
            functionalMode: Int = 0,
            operations: List<Int> = listOf(0x1001),
            events: List<Int> = emptyList(),
            deviceProperties: List<Int> = emptyList(),
            captureFormats: List<Int> = emptyList(),
            imageFormats: List<Int> = emptyList(),
            manufacturer: String = "Nikon Corporation",
            model: String = "Zf",
            deviceVersion: String = "V2.00",
            serialNumber: String? = "3001234"
        ): ByteArray {
            val out = ByteArrayOutputStream()
            out.writeU16(standardVersion)
            out.writeU32(vendorExtensionId)
            out.writeU16(vendorExtensionVersion)
            out.writePtpString(vendorExtensionDesc)
            out.writeU16(functionalMode)
            out.writeU16Array(operations)
            out.writeU16Array(events)
            out.writeU16Array(deviceProperties)
            out.writeU16Array(captureFormats)
            out.writeU16Array(imageFormats)
            out.writePtpString(manufacturer)
            out.writePtpString(model)
            out.writePtpString(deviceVersion)
            if (serialNumber != null) {
                out.writePtpString(serialNumber)
            }
            return out.toByteArray()
        }

        private fun ByteArrayOutputStream.writeU16(value: Int) {
            write(value and 0xFF)
            write((value ushr 8) and 0xFF)
        }

        private fun ByteArrayOutputStream.writeU32(value: Long) {
            write((value and 0xFF).toInt())
            write(((value ushr 8) and 0xFF).toInt())
            write(((value ushr 16) and 0xFF).toInt())
            write(((value ushr 24) and 0xFF).toInt())
        }

        private fun ByteArrayOutputStream.writePtpString(value: String) {
            if (value.isEmpty()) {
                write(0)
                return
            }
            val withNull = "$value\u0000"
            write(withNull.length)
            for (ch in withNull) {
                writeU16(ch.code)
            }
        }

        private fun ByteArrayOutputStream.writeU16Array(values: List<Int>) {
            writeU32(values.size.toLong())
            for (v in values) {
                writeU16(v)
            }
        }
    }
}

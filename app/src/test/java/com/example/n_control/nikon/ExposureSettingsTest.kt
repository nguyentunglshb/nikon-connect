package com.example.n_control.nikon

import com.example.n_control.ptp.DeviceInfoParserTest
import com.example.n_control.ptp.DevicePropDescParserTest
import com.example.n_control.ptp.PtpConstants
import com.example.n_control.ptp.PtpDataType
import com.example.n_control.ptp.PtpSession
import com.example.n_control.ptp.PtpTransport
import com.example.n_control.ptp.PtpTransportException
import com.example.n_control.ptp.validateTransferBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExposureSettingsTest {

    @Test
    fun formatters_renderStandardPhotographyLabels() {
        assertEquals("100", formatIsoValue(100))
        assertEquals("6400", formatIsoValue(6400))
        assertEquals("Auto", formatIsoValue(NikonExposureProperties.ISO_AUTO_SENTINEL))

        assertEquals("f/1.4", formatApertureValue(140))
        assertEquals("f/2.8", formatApertureValue(280))
        assertEquals("f/8", formatApertureValue(800))
        assertEquals("f/11", formatApertureValue(1100))
        assertEquals("f/2.85", formatApertureValue(285))

        assertEquals("1/4000", formatNikonShutterSpeed(0x0001_0FA0L))
        assertEquals("1/125", formatNikonShutterSpeed(0x0001_007DL))
        assertEquals("0.5\"", formatNikonShutterSpeed(0x0005_000AL))
        assertEquals("1\"", formatNikonShutterSpeed(0x000A_000AL))
        assertEquals("30\"", formatNikonShutterSpeed(0x012C_000AL))
        assertEquals("Bulb", formatNikonShutterSpeed(NikonExposureProperties.SHUTTER_BULB))
        assertEquals("Time", formatNikonShutterSpeed(NikonExposureProperties.SHUTTER_TIME))
        assertEquals("X250", formatNikonShutterSpeed(NikonExposureProperties.SHUTTER_X250))

        assertEquals("1/125", formatStandardExposureTime(80))
        assertEquals("0.5\"", formatStandardExposureTime(5_000))
        assertEquals("1\"", formatStandardExposureTime(10_000))
    }

    @Test
    fun getExposureSettings_readsIsoApertureAndNikonShutterSpeed() = runBlocking {
        val isoBytes = DevicePropDescParserTest.buildPropDescBytes(
            propertyCode = NikonExposureProperties.EXPOSURE_INDEX,
            dataType = PtpDataType.UINT16,
            getSet = 0x01,
            defaultValue = 100L,
            currentValue = 400L,
            formFlag = 0x02,
            enumValues = listOf(100L, 200L, 400L, 800L)
        )
        val apertureBytes = DevicePropDescParserTest.buildPropDescBytes(
            propertyCode = NikonExposureProperties.F_NUMBER,
            dataType = PtpDataType.UINT16,
            getSet = 0x01,
            defaultValue = 280L,
            currentValue = 200L,
            formFlag = 0x02,
            enumValues = listOf(140L, 200L, 280L, 400L)
        )
        val shutterBytes = DevicePropDescParserTest.buildPropDescBytes(
            propertyCode = NikonExposureProperties.NIKON_EXPOSURE_TIME,
            dataType = PtpDataType.UINT32,
            getSet = 0x00, // Giả lập chế độ Aperture Priority (A): không cho đổi tốc độ
            defaultValue = 0x0001_007DL,
            currentValue = 0x0001_007DL,
            formFlag = 0x02,
            enumValues = listOf(0x0001_0FA0L, 0x0001_007DL, 0x000A_000AL)
        )
        val deviceInfoBytes = DeviceInfoParserTest.buildDeviceInfoBytes(
            deviceProperties = listOf(
                NikonExposureProperties.EXPOSURE_INDEX,
                NikonExposureProperties.F_NUMBER,
                NikonExposureProperties.NIKON_EXPOSURE_TIME,
                NikonExposureProperties.EXPOSURE_TIME
            )
        )

        val transport = PropTransport(
            deviceInfoBytes = deviceInfoBytes,
            propPayloads = mapOf(
                NikonExposureProperties.EXPOSURE_INDEX to isoBytes,
                NikonExposureProperties.F_NUMBER to apertureBytes,
                NikonExposureProperties.NIKON_EXPOSURE_TIME to shutterBytes
            )
        )
        val camera = NikonCamera(PtpSession(transport, ioDispatcher = Dispatchers.Unconfined))

        camera.getDeviceInfo()
        val settings = camera.getExposureSettings()

        val iso = settings.iso
        assertNotNull(iso)
        assertEquals("400", iso!!.current.label)
        assertTrue(iso.isWritable)
        assertEquals(listOf("100", "200", "400", "800"), iso.options.map { it.label })

        val aperture = settings.aperture
        assertNotNull(aperture)
        assertEquals("f/2", aperture!!.current.label)
        assertTrue(aperture.isWritable)
        assertEquals(listOf("f/1.4", "f/2", "f/2.8", "f/4"), aperture.options.map { it.label })

        val shutter = settings.shutterSpeed
        assertNotNull(shutter)
        assertEquals(NikonExposureProperties.NIKON_EXPOSURE_TIME, shutter!!.propertyCode)
        assertEquals("1/125", shutter.current.label)
        assertFalse(shutter.isWritable)
        assertEquals(listOf("1/4000", "1/125", "1\""), shutter.options.map { it.label })
    }

    @Test
    fun getExposureSettings_fallsBackToStandardExposureTimeWhenNikonPropAbsent() = runBlocking {
        val standardShutterBytes = DevicePropDescParserTest.buildPropDescBytes(
            propertyCode = NikonExposureProperties.EXPOSURE_TIME,
            dataType = PtpDataType.UINT32,
            getSet = 0x01,
            defaultValue = 80L,
            currentValue = 10_000L,
            formFlag = 0x02,
            enumValues = listOf(80L, 5_000L, 10_000L)
        )
        val deviceInfoBytes = DeviceInfoParserTest.buildDeviceInfoBytes(
            deviceProperties = listOf(NikonExposureProperties.EXPOSURE_TIME)
        )

        val transport = PropTransport(
            deviceInfoBytes = deviceInfoBytes,
            propPayloads = mapOf(NikonExposureProperties.EXPOSURE_TIME to standardShutterBytes)
        )
        val camera = NikonCamera(PtpSession(transport, ioDispatcher = Dispatchers.Unconfined))

        camera.getDeviceInfo()
        val settings = camera.getExposureSettings()

        assertEquals(null, settings.iso)
        assertEquals(null, settings.aperture)
        val shutter = settings.shutterSpeed
        assertNotNull(shutter)
        assertEquals(NikonExposureProperties.EXPOSURE_TIME, shutter!!.propertyCode)
        assertEquals("1\"", shutter.current.label)
        assertEquals(listOf("1/125", "0.5\"", "1\""), shutter.options.map { it.label })
    }

    @Test
    fun getExposureSettings_withoutDeviceInfoFallsBackWhenNikonShutterReturns0x200A() = runBlocking {
        val standardShutterBytes = DevicePropDescParserTest.buildPropDescBytes(
            propertyCode = NikonExposureProperties.EXPOSURE_TIME,
            dataType = PtpDataType.UINT32,
            getSet = 0x01,
            defaultValue = 80L,
            currentValue = 80L,
            formFlag = 0x02,
            enumValues = listOf(80L)
        )
        val transport = PropTransport(
            deviceInfoBytes = DeviceInfoParserTest.buildDeviceInfoBytes(),
            propPayloads = mapOf(NikonExposureProperties.EXPOSURE_TIME to standardShutterBytes)
        )
        val camera = NikonCamera(PtpSession(transport, ioDispatcher = Dispatchers.Unconfined))

        // Chưa gọi getDeviceInfo() -> Nikon 0xD100 trả 0x200A -> tự fallback sang 0x500D
        val settings = camera.getExposureSettings()

        assertEquals(null, settings.iso)
        assertEquals(null, settings.aperture)
        assertNotNull(settings.shutterSpeed)
        assertEquals(NikonExposureProperties.EXPOSURE_TIME, settings.shutterSpeed!!.propertyCode)
        assertEquals("1/125", settings.shutterSpeed!!.current.label)
    }

    private class PropTransport(
        private val deviceInfoBytes: ByteArray,
        private val propPayloads: Map<Int, ByteArray>
    ) : PtpTransport {
        private val queue = ArrayDeque<ByteArray>()

        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val opCode = (buffer[offset + 6].toInt() and 0xFF) or
                ((buffer[offset + 7].toInt() and 0xFF) shl 8)
            val txId = (buffer[offset + 8].toInt() and 0xFF) or
                ((buffer[offset + 9].toInt() and 0xFF) shl 8) or
                ((buffer[offset + 10].toInt() and 0xFF) shl 16) or
                ((buffer[offset + 11].toInt() and 0xFF) shl 24)
            when (opCode) {
                PtpConstants.OPERATION_GET_DEVICE_INFO -> {
                    queue.addLast(encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, deviceInfoBytes))
                    queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                }
                PtpConstants.OPERATION_GET_DEVICE_PROP_DESC -> {
                    val propCode = (buffer[offset + 12].toInt() and 0xFF) or
                        ((buffer[offset + 13].toInt() and 0xFF) shl 8)
                    val payload = propPayloads[propCode]
                    if (payload != null) {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_DATA, opCode, txId, payload))
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                    } else {
                        queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, 0x200A, txId))
                    }
                }
                else -> {
                    queue.addLast(encodeContainer(PtpConstants.CONTAINER_RESPONSE, PtpConstants.RESPONSE_OK, txId))
                }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            validateTransferBounds(buffer.size, offset, length, timeoutMs)
            val next = queue.removeFirstOrNull()
                ?: throw PtpTransportException("No queued response")
            next.copyInto(buffer, destinationOffset = offset)
            return next.size
        }

        override fun close() = Unit

        private fun encodeContainer(
            type: Int,
            code: Int,
            txId: Int,
            payload: ByteArray = ByteArray(0)
        ): ByteArray {
            val total = PtpConstants.HEADER_SIZE + payload.size
            val out = ByteArray(total)
            out[0] = (total and 0xFF).toByte()
            out[1] = ((total ushr 8) and 0xFF).toByte()
            out[2] = ((total ushr 16) and 0xFF).toByte()
            out[3] = ((total ushr 24) and 0xFF).toByte()
            out[4] = (type and 0xFF).toByte()
            out[5] = ((type ushr 8) and 0xFF).toByte()
            out[6] = (code and 0xFF).toByte()
            out[7] = ((code ushr 8) and 0xFF).toByte()
            out[8] = (txId and 0xFF).toByte()
            out[9] = ((txId ushr 8) and 0xFF).toByte()
            out[10] = ((txId ushr 16) and 0xFF).toByte()
            out[11] = ((txId ushr 24) and 0xFF).toByte()
            payload.copyInto(out, destinationOffset = PtpConstants.HEADER_SIZE)
            return out
        }
    }
}

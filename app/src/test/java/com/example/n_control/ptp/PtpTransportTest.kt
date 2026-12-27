package com.example.n_control.ptp

import org.junit.Assert.assertThrows
import org.junit.Test

class PtpTransportTest {

    @Test
    fun validateTransferBounds_acceptsValidRanges() {
        validateTransferBounds(bufferSize = 16, offset = 0, length = 16, timeoutMs = 3_000)
        validateTransferBounds(bufferSize = 16, offset = 4, length = 12, timeoutMs = 0)
        validateTransferBounds(bufferSize = 0, offset = 0, length = 0, timeoutMs = 100)
        validateTransferBounds(bufferSize = 16, offset = 16, length = 0, timeoutMs = 100)
    }

    @Test
    fun validateTransferBounds_rejectsNegativeParameters() {
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(bufferSize = -1, offset = 0, length = 0, timeoutMs = 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(bufferSize = 16, offset = -1, length = 4, timeoutMs = 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(bufferSize = 16, offset = 0, length = -1, timeoutMs = 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(bufferSize = 16, offset = 0, length = 4, timeoutMs = -1)
        }
    }

    @Test
    fun validateTransferBounds_rejectsOutOfRangeOrOverflow() {
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(bufferSize = 16, offset = 17, length = 0, timeoutMs = 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(bufferSize = 16, offset = 10, length = 7, timeoutMs = 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateTransferBounds(
                bufferSize = 16,
                offset = Int.MAX_VALUE,
                length = 1,
                timeoutMs = 100
            )
        }
    }
}

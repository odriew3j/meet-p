package io.github.odriew3j.meetp

import io.github.odriew3j.meetp.domain.util.RoomCodeValidator
import io.github.odriew3j.meetp.domain.util.ServerUrlValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomCodeValidatorTest {

    @Test
    fun normalizesWhitespaceCaseAndPersianArabicDigits() {
        assertEquals("AB123", RoomCodeValidator.normalizeOrNull(" ab ۱۲٣ "))
        assertEquals("", RoomCodeValidator.normalizeOrNull(""))
        assertEquals("", RoomCodeValidator.normalizeOrNull("   "))
        assertEquals("R0987654321", RoomCodeValidator.normalizeOrNull("r۰۹۸۷۶۵۴۳۲۱"))
    }

    @Test
    fun rejectsNonLatinOrTooLongCodes() {
        assertNull(RoomCodeValidator.normalizeOrNull("سلام"))
        assertNull(RoomCodeValidator.normalizeOrNull("room-1"))
        assertNull(RoomCodeValidator.normalizeOrNull("A".repeat(33)))
        assertEquals("A".repeat(32), RoomCodeValidator.normalizeOrNull("A".repeat(32)))
    }

    @Test
    fun validatesServerUrlByBuildSecurityPolicy() {
        assertEquals(
            ServerUrlValidation.Valid("wss://meet.odview.ir"),
            RoomCodeValidator.validateServerUrl("  wss://meet.odview.ir/ ", allowCleartext = false),
        )
        assertEquals(
            ServerUrlValidation.CleartextBlocked,
            RoomCodeValidator.validateServerUrl("ws://192.168.1.10:8765", allowCleartext = false),
        )
        assertEquals(
            ServerUrlValidation.Valid("ws://192.168.1.10:8765"),
            RoomCodeValidator.validateServerUrl("ws://192.168.1.10:8765", allowCleartext = true),
        )
        assertEquals(
            ServerUrlValidation.Invalid,
            RoomCodeValidator.validateServerUrl("https://meet.odview.ir", allowCleartext = true),
        )
        assertEquals(
            ServerUrlValidation.Invalid,
            RoomCodeValidator.validateServerUrl("wss://", allowCleartext = true),
        )
    }
}

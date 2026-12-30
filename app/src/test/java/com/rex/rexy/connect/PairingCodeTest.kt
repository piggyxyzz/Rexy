package com.rex.rexy.connect

import java.security.MessageDigest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingCodeTest {
    @Test fun comparisonRequiresTheCommittedNonceAndBothIdentities() {
        val phone = "a".repeat(64)
        val desktop = "b".repeat(64)
        val nonce = "c".repeat(64)
        val commitment = MessageDigest.getInstance("SHA-256")
            .digest("rexy-connect/pair-code/1/desktop/$phone$desktop$nonce".toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
        val comparison = PairingCode(phone, desktop, commitment)
        val code = requireNotNull(comparison.reveal(nonce))
        assertTrue(code.matches(Regex("[0-9]{8}")))
        assertEquals(code, comparison.reveal(nonce))
        assertNull(comparison.reveal("d".repeat(64)))
        assertNull(PairingCode(phone, "e".repeat(64), commitment).reveal(nonce))
        assertNull(PairingCode("f".repeat(64), desktop, commitment).reveal(nonce))
    }
}

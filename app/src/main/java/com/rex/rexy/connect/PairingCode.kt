package com.rex.rexy.connect

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

internal class PairingCode(
    phonePin: String,
    desktopPin: String,
    private val desktopCommitment: String
) {
    private val identities = phonePin + desktopPin
    val nonce: String = ByteArray(32).also(SecureRandom()::nextBytes)
        .joinToString("") { "%02x".format(Locale.ROOT, it) }
    val commitment: String = digest("phone", nonce)
        .joinToString("") { "%02x".format(Locale.ROOT, it) }

    fun reveal(desktopNonce: String): String? {
        val expected = digest("desktop", desktopNonce)
        val received = ByteArray(32) { index ->
            desktopCommitment.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
        if (!MessageDigest.isEqual(expected, received)) return null
        val value = BigInteger(1, digest("code", nonce + desktopNonce).copyOf(8))
        return value.mod(BigInteger.valueOf(100_000_000)).toString().padStart(8, '0')
    }

    private fun digest(purpose: String, data: String): ByteArray = MessageDigest.getInstance("SHA-256")
        .digest("rexy-connect/pair-code/1/$purpose/$identities$data".toByteArray(Charsets.US_ASCII))
}

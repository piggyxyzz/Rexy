package com.rex.rexy.connect

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509TrustManager

internal class ConnectIdentity(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "rexy-connect-desktop-v1"))
    private val store: KeyStore
    val fingerprint: String
    val tls: SSLContext

    init {
        synchronized(keyLock) {
            store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!store.containsAlias(ALIAS)) {
                // A newly generated phone identity has never approved a desktop.
                revoke()
                KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                    initialize(
                        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                            // Conscrypt supplies the handshake digest when signing with an
                            // Android Keystore EC key. SHA-256 also signs the certificate.
                            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                            .setCertificateNotAfter(Date(4_102_444_800_000L))
                            .build()
                    )
                }.generateKeyPair()
            }
        }
        fingerprint = fingerprint(store.getCertificate(ALIAS).encoded)
        tls = SSLContext.getInstance("TLS").apply {
            init(arrayOf(ServerKey()), arrayOf(PeerCertificate()), null)
        }
    }

    @Synchronized fun trusted(): String? = try {
        file.readFully().toString(Charsets.US_ASCII).takeIf { PIN.matches(it) }
    } catch (_: java.io.FileNotFoundException) {
        null
    }

    @Synchronized fun authorize(pin: String): Boolean {
        require(PIN.matches(pin))
        val known = trusted()
        if (known != null) return known == pin
        val output = file.startWrite()
        try {
            output.write(pin.toByteArray(Charsets.US_ASCII))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        // AtomicFile can report a failed rename only through the system log.
        return trusted() == pin
    }

    @Synchronized fun revoke() {
        file.delete()
        check(trusted() == null) { "Could not revoke USB access" }
    }

    private inner class ServerKey : X509ExtendedKeyManager() {
        override fun getServerAliases(type: String, issuers: Array<out java.security.Principal>?): Array<String>? =
            if (type == "EC" || type.startsWith("EC_")) arrayOf(ALIAS) else null
        override fun chooseServerAlias(type: String, issuers: Array<out java.security.Principal>?, socket: java.net.Socket?) =
            getServerAliases(type, issuers)?.firstOrNull()
        override fun chooseEngineServerAlias(type: String, issuers: Array<out java.security.Principal>?, engine: SSLEngine?) =
            getServerAliases(type, issuers)?.firstOrNull()
        override fun getCertificateChain(alias: String): Array<X509Certificate>? =
            if (alias == ALIAS) store.getCertificateChain(ALIAS).map { it as X509Certificate }.toTypedArray() else null
        override fun getPrivateKey(alias: String): java.security.PrivateKey? =
            if (alias == ALIAS) store.getKey(ALIAS, null) as java.security.PrivateKey else null
        override fun getClientAliases(type: String, issuers: Array<out java.security.Principal>?): Array<String>? = null
        override fun chooseClientAlias(types: Array<out String>, issuers: Array<out java.security.Principal>?,
            socket: java.net.Socket?): String? = null
    }

    private class PeerCertificate : X509TrustManager {
        // TLS verifies possession. Authorization comes from the approved certificate fingerprint.
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            if (chain.size != 1) throw java.security.cert.CertificateException("Expected one desktop certificate")
            chain[0].checkValidity()
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            throw java.security.cert.CertificateException("Connect is a TLS server")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val ALIAS = "rexy-connect-phone-v2"
        private val keyLock = Any()
        private val PIN = Regex("[0-9a-f]{64}")

        fun fingerprint(certificate: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
    }
}

package com.rex.rexy.connect

import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectTlsTest {
    @Test fun pairingRequiresBothApprovalsOnTheSameOpenSessionAndRespectsRevocation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.rex.rexy.instrumented")
        val identity = ConnectControl.identity(context)
        val desktop = "a".repeat(64)
        val other = "b".repeat(64)
        ConnectControl.resume()
        ConnectControl.revoke()
        ConnectControl.openPairingView()
        try {
            val closed = checkNotNull(ConnectControl.start(Socket()))
            assertTrue(ConnectControl.showComparison(closed, desktop, "12345678"))
            ConnectControl.approve(requireNotNull(ConnectControl.state.value.pending).id)
            assertFalse(ConnectControl.isAuthorized(closed))
            closed.socket.close()
            assertFalse(ConnectControl.confirmComparison(closed))
            assertNull(identity.trusted())

            val active = checkNotNull(ConnectControl.start(Socket()))
            assertFalse(ConnectControl.authenticate(active, desktop))
            assertTrue(ConnectControl.showComparison(active, desktop, "87654321"))
            ConnectControl.approve(requireNotNull(ConnectControl.state.value.pending).id)
            assertTrue(ConnectControl.confirmComparison(active))
            assertTrue(ConnectControl.isAuthorized(active))
            assertEquals(desktop, ConnectIdentity(context).trusted())
            assertFalse(identity.authorize(other))

            val next = checkNotNull(ConnectControl.start(Socket()))
            assertFalse(ConnectControl.authenticate(next, other))
            assertFalse(ConnectControl.showComparison(next, other, "12345678"))
            assertTrue(ConnectControl.authenticate(next, desktop))
            ConnectControl.revoke()
            assertFalse(ConnectControl.isAuthorized(next))
            assertNull(ConnectIdentity(context).trusted())
        } finally {
            ConnectControl.closePairingView()
            ConnectControl.revoke()
            ConnectControl.phase(ConnectControl.Phase.Disconnected)
        }
    }

    @Test fun keystoreIdentityAuthenticatesOnLayeredTlsSocket() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identity = ConnectIdentity(context)
        val client = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                    throw CertificateException("Client certificate was not requested in this regression")
                }

                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    if (ConnectIdentity.fingerprint(chain.single().encoded) != identity.fingerprint) {
                        throw CertificateException("Unexpected phone identity")
                    }
                }
            }), null)
        }

        val local = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val worker = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0, 1, local).use { listener ->
                listener.soTimeout = 5_000
                val reply = worker.submit {
                    listener.accept().use { raw ->
                        val server = identity.tls.socketFactory.createSocket(raw, "localhost", raw.port, true) as SSLSocket
                        server.use {
                            it.useClientMode = false
                            it.soTimeout = 5_000
                            it.startHandshake()
                            assertEquals(42, it.inputStream.read())
                            it.outputStream.write(24)
                        }
                    }
                }
                try {
                    (client.socketFactory.createSocket(local, listener.localPort) as SSLSocket).use {
                        it.soTimeout = 5_000
                        it.startHandshake()
                        it.outputStream.write(42)
                        assertEquals(24, it.inputStream.read())
                    }
                } catch (clientFailure: Exception) {
                    try {
                        reply.get(5, TimeUnit.SECONDS)
                    } catch (serverFailure: java.util.concurrent.ExecutionException) {
                        throw AssertionError("Server TLS handshake failed", serverFailure.cause)
                            .apply { addSuppressed(clientFailure) }
                    }
                    throw clientFailure
                }
                reply.get(5, TimeUnit.SECONDS)
            }
        } finally {
            worker.shutdownNow()
        }
    }
}

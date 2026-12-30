package com.rex.rexy.connect

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * AOA has no per-client EOF. A host's fresh link ID replaces its previous TLS stream.
 * Short USB transfers avoid waiting for an implicit zero-length USB packet.
 */
internal class AoaLink(private val descriptor: ParcelFileDescriptor) {
    private val usbInput = FileInputStream(descriptor.fileDescriptor)
    private val usbOutput = FileOutputStream(descriptor.fileDescriptor)
    private var active: Peer? = null

    private class Peer(val id: ByteArray, val bridge: Socket, val tls: Socket) {
        var server: Job? = null

        fun close() {
            // Closing the sockets alone cannot wake a pending phone approval.
            server?.cancel()
            closeSockets()
        }

        fun closeSockets() {
            runCatching { bridge.close() }
            runCatching { tls.close() }
        }
    }

    private fun socketPair(id: ByteArray): Peer {
        val local = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        return ServerSocket(0, 4, local).use { listener ->
            listener.soTimeout = 1_000
            val bridge = Socket(local, listener.localPort)
            try {
                val accepted = listener.accept()
                if (accepted.port != bridge.localPort) {
                    accepted.close()
                    throw IOException("Unexpected local TLS peer")
                }
                bridge.tcpNoDelay = true
                accepted.tcpNoDelay = true
                Peer(id, bridge, accepted)
            } catch (error: Exception) {
                bridge.close()
                throw error
            }
        }
    }

    fun run(scope: CoroutineScope, serve: suspend (Socket) -> Unit) {
        val poll = StructPollfd().apply {
            fd = descriptor.fileDescriptor
            events = OsConstants.POLLIN.toShort()
        }
        val descriptors = arrayOf(poll)
        val packet = ByteArray(16_384)
        try {
            while (scope.isActive) {
                if (Os.poll(descriptors, 250) == 0) continue
                if (poll.revents.toInt() and OsConstants.POLLIN == 0) break
                val length = usbInput.read(packet)
                if (length < 0) break
                if (length < HEADER) continue
                val kind = packet[0].toInt() and 0xff
                val id = packet.copyOfRange(1, HEADER)
                when {
                    kind == OPEN && length == HEADER -> {
                        val previouslyOpened = synchronized(this) {
                            active?.id?.contentEquals(id) == true
                        }
                        if (previouslyOpened) {
                            acknowledge(id)
                            continue
                        }
                        val peer = socketPair(id)
                        synchronized(this) {
                            active?.close()
                            active = peer
                        }
                        acknowledge(id)
                        peer.server = scope.launch {
                            try {
                                serve(peer.tls)
                            } finally {
                                peer.closeSockets()
                            }
                        }
                        scope.launch { pumpToUsb(peer) }
                    }
                    kind == DATA && length > HEADER -> {
                        val peer = synchronized(this) { active?.takeIf { it.id.contentEquals(id) } } ?: continue
                        try {
                            peer.bridge.getOutputStream().write(packet, HEADER, length - HEADER)
                        } catch (_: IOException) {
                            peer.close()
                        }
                    }
                    kind == CLOSE && length == HEADER -> {
                        val peer = synchronized(this) { active?.takeIf { it.id.contentEquals(id) } } ?: continue
                        peer.close()
                    }
                }
            }
        } finally {
            synchronized(this) {
                active?.close()
                active = null
            }
        }
    }

    private fun acknowledge(id: ByteArray) {
        val header = ByteArray(HEADER)
        header[0] = ACK.toByte()
        id.copyInto(header, 1)
        synchronized(this) { usbOutput.write(header) }
    }

    private fun pumpToUsb(peer: Peer) {
        val packet = ByteArray(MAX_PACKET)
        packet[0] = DATA.toByte()
        peer.id.copyInto(packet, 1)
        try {
            val input = peer.bridge.getInputStream()
            while (true) {
                val length = input.read(packet, HEADER, packet.size - HEADER)
                if (length < 0) return
                synchronized(this) {
                    if (active !== peer) return
                    val packetSize = length + HEADER
                    if (packetSize % 64 == 0) {
                        val last = packet[packetSize - 1]
                        usbOutput.write(packet, 0, packetSize - 1)
                        packet[HEADER] = last
                        usbOutput.write(packet, 0, HEADER + 1)
                    } else {
                        usbOutput.write(packet, 0, packetSize)
                    }
                }
            }
        } catch (_: IOException) {
            peer.close()
        } finally {
            synchronized(this) {
                if (active === peer) {
                    active = null
                    packet[0] = CLOSE.toByte()
                    runCatching { usbOutput.write(packet, 0, HEADER) }
                }
            }
        }
    }

    private companion object {
        const val OPEN = 0xa1
        const val DATA = 0xa2
        const val ACK = 0xa3
        const val CLOSE = 0xa4
        const val HEADER = 9
        const val MAX_PACKET = 511
    }
}

package com.rootindex.app.data.adb

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

interface AdbTransport {
    fun write(data: ByteArray): Boolean
    /** Number of bytes read, or a negative number on error or timeout. */
    fun read(buffer: ByteArray, length: Int, timeoutMs: Int): Int
    fun close()
}

/**
 * The small part of the ADB protocol needed to run one shell command on a booted phone over USB:
 * connect, authenticate, open a stream (a shell command or an app install), read it to the end.
 */
class AdbClient(private val transport: AdbTransport, private val key: AdbKey) {

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private var peerMaxData = MAX_DATA
    private var nextId = 1

    /** [onApprovalNeeded] is called when the person has to allow this host on the target phone's screen. */
    fun connect(onApprovalNeeded: () -> Unit) {
        send(CNXN, VERSION, MAX_DATA, "host::\u0000".toByteArray())
        var signed = false
        var offeredKey = false
        repeat(MAX_MESSAGES) {
            val message = receive(if (offeredKey) APPROVAL_TIMEOUT_MS else TIMEOUT_MS)
            when {
                message.command == CNXN -> {
                    peerMaxData = message.arg1
                    return
                }
                message.command == AUTH && message.arg0 == AUTH_TOKEN -> when {
                    !signed -> {
                        send(AUTH, AUTH_SIGNATURE, 0, key.sign(message.data))
                        signed = true
                    }
                    !offeredKey -> {
                        send(AUTH, AUTH_PUBLIC_KEY, 0, key.publicKeyPayload())
                        offeredKey = true
                        onApprovalNeeded()
                    }
                    else -> throw IOException("The phone did not accept this app's debugging key")
                }
            }
        }
        throw IOException("The phone did not finish the debugging connection")
    }

    /** Runs [command] in the phone's shell and returns everything it printed. */
    fun shell(command: String, timeoutMs: Int = SHELL_TIMEOUT_MS): String =
        Stream("shell:$command").use { it.readToEnd(timeoutMs) }

    /**
     * Installs [apk] by streaming it straight into the phone's package installer, so no copy is left on the
     * phone. Returns what the installer printed. [onSent] is told the running number of bytes sent.
     */
    fun install(apk: File, onSent: (Long) -> Unit): String {
        val length = apk.length()
        return Stream("exec:cmd package install -r -S $length").use { stream ->
            // A chunk that is not a multiple of the USB packet size always ends in a short packet.
            val chunk = ByteArray(peerMaxData.coerceIn(MAX_DATA, READ_CHUNK) - 1)
            var sent = 0L
            apk.inputStream().use { input ->
                while (!stream.closed) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    stream.write(chunk.copyOf(n))
                    if (!stream.closed) {
                        sent += n
                        onSent(sent)
                    }
                }
            }
            stream.readToEnd(INSTALL_TIMEOUT_MS)
        }
    }

    /** One open service on the phone. */
    private inner class Stream(service: String) : AutoCloseable {
        private val local = nextId++
        private var remote = 0
        private val out = ByteArrayOutputStream()
        var closed = false
            private set

        init {
            send(OPEN, local, 0, "$service\u0000".toByteArray())
            // The phone must accept the stream before anything may be written to it.
            await(TIMEOUT_MS) { it.command == OKAY }
            if (remote == 0) throw IOException("The phone refused to open the connection for this command")
        }

        fun write(data: ByteArray) {
            send(WRTE, local, remote, data)
            await(INSTALL_TIMEOUT_MS) { it.command == OKAY }
        }

        fun readToEnd(timeoutMs: Int): String {
            if (!closed) await(timeoutMs) { false }
            return out.toString("UTF-8")
        }

        /** Handles this stream's messages until [done] matches or the phone closes the stream. */
        private fun await(timeoutMs: Int, done: (Message) -> Boolean) {
            repeat(MAX_MESSAGES) {
                val message = receive(timeoutMs)
                if (message.arg1 != local) return@repeat
                when (message.command) {
                    OKAY -> {
                        remote = message.arg0
                    }
                    WRTE -> {
                        remote = message.arg0
                        if (out.size() + message.data.size > MAX_OUTPUT) throw IOException("Too much output from the phone")
                        out.write(message.data)
                        send(OKAY, local, remote, ByteArray(0))
                    }
                    CLSE -> {
                        closed = true
                        if (remote != 0) send(CLSE, local, remote, ByteArray(0))
                        return
                    }
                }
                if (done(message)) return
            }
            throw IOException("The phone did not finish the command")
        }

        override fun close() = Unit
    }

    private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1)
            .putInt(data.size).putInt(checksum(data)).putInt(command.inv())
            .array()
        if (!transport.write(header) || (data.isNotEmpty() && !transport.write(data))) {
            throw IOException("USB write failed")
        }
    }

    private fun receive(timeoutMs: Int): Message {
        val header = ByteArray(HEADER)
        if (transport.read(header, HEADER, timeoutMs) != HEADER) throw IOException("The phone did not answer in time")
        val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = b.int
        val arg0 = b.int
        val arg1 = b.int
        val length = b.int
        b.int // checksum: newer phones leave it at zero
        if (b.int != command.inv() || length !in 0..MAX_ACCEPTED) throw IOException("Unreadable reply from the phone")
        val data = ByteArray(length)
        var done = 0
        while (done < length) {
            val chunk = ByteArray(minOf(length - done, READ_CHUNK))
            val n = transport.read(chunk, chunk.size, TIMEOUT_MS)
            if (n <= 0) throw IOException("The phone stopped part of the way through a reply")
            chunk.copyInto(data, done, 0, n)
            done += n
        }
        return Message(command, arg0, arg1, data)
    }

    private fun checksum(data: ByteArray): Int = data.sumOf { it.toInt() and 0xFF }

    companion object {
        const val CNXN = 0x4e584e43
        const val AUTH = 0x48545541
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_PUBLIC_KEY = 3
        private const val VERSION = 0x01000000
        private const val MAX_DATA = 4096
        private const val MAX_ACCEPTED = 1 shl 20
        private const val MAX_OUTPUT = 64 * 1024
        private const val HEADER = 24
        private const val READ_CHUNK = 16 * 1024
        private const val MAX_MESSAGES = 256
        private const val TIMEOUT_MS = 10_000
        private const val APPROVAL_TIMEOUT_MS = 60_000
        private const val SHELL_TIMEOUT_MS = 40_000
        private const val INSTALL_TIMEOUT_MS = 120_000
    }
}

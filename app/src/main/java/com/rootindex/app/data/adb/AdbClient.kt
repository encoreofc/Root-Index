package com.rootindex.app.data.adb

import java.io.ByteArrayOutputStream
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
 * connect, authenticate, open a shell stream, read it to the end.
 */
class AdbClient(private val transport: AdbTransport, private val key: AdbKey) {

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    /** [onApprovalNeeded] is called when the person has to allow this host on the target phone's screen. */
    fun connect(onApprovalNeeded: () -> Unit) {
        send(CNXN, VERSION, MAX_DATA, "host::\u0000".toByteArray())
        var signed = false
        var offeredKey = false
        repeat(MAX_MESSAGES) {
            val message = receive(if (offeredKey) APPROVAL_TIMEOUT_MS else TIMEOUT_MS)
            when {
                message.command == CNXN -> return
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
    fun shell(command: String, timeoutMs: Int = SHELL_TIMEOUT_MS): String {
        val local = 1
        var remote = 0
        val out = ByteArrayOutputStream()
        send(OPEN, local, 0, "shell:$command\u0000".toByteArray())
        repeat(MAX_MESSAGES) {
            val message = receive(timeoutMs)
            if (message.arg1 != local) return@repeat
            when (message.command) {
                OKAY -> remote = message.arg0
                WRTE -> {
                    remote = message.arg0
                    if (out.size() + message.data.size > MAX_OUTPUT) throw IOException("Too much output from the phone")
                    out.write(message.data)
                    send(OKAY, local, remote, ByteArray(0))
                }
                CLSE -> {
                    if (remote == 0) throw IOException("The phone refused to open a shell")
                    send(CLSE, local, remote, ByteArray(0))
                    return out.toString("UTF-8")
                }
            }
        }
        throw IOException("The phone did not finish the command")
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
    }
}

package com.rootindex.app.data.adb

import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** This app's USB debugging identity: one RSA key, made on first use and kept in private storage. */
class AdbKey(private val pair: KeyPair) {

    /** The 20-byte token is signed as if it were already a SHA-1 digest. */
    fun sign(token: ByteArray): ByteArray = Signature.getInstance("NONEwithRSA").run {
        initSign(pair.private)
        update(SHA1_PREFIX)
        update(token)
        sign()
    }

    /** Android's own public key layout, base64, followed by a name and a zero byte. */
    fun publicKeyPayload(): ByteArray {
        val key = pair.public as RSAPublicKey
        val n = key.modulus
        val word = BigInteger.ONE.shiftLeft(32)
        val n0inv = word.subtract(n.mod(word).modInverse(word))
        val rr = BigInteger.ONE.shiftLeft(KEY_BITS * 2).mod(n)
        val struct = ByteBuffer.allocate(4 + 4 + KEY_BYTES * 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(KEY_BYTES / 4)
            .putInt(n0inv.toInt())
            .put(littleEndian(n))
            .put(littleEndian(rr))
            .putInt(key.publicExponent.toInt())
            .array()
        return (Base64.getEncoder().encodeToString(struct) + " rootindex@android\u0000").toByteArray()
    }

    private fun littleEndian(value: BigInteger): ByteArray {
        val big = value.toByteArray()
        return ByteArray(KEY_BYTES) { i -> if (i < big.size) big[big.size - 1 - i] else 0 }
    }

    companion object {
        private const val KEY_BITS = 2048
        private const val KEY_BYTES = KEY_BITS / 8
        private val SHA1_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        )

        fun loadOrCreate(directory: File): AdbKey {
            val private = File(directory, "adbkey")
            val public = File(directory, "adbkey.pub")
            if (private.isFile && public.isFile) {
                try {
                    val factory = KeyFactory.getInstance("RSA")
                    return AdbKey(
                        KeyPair(
                            factory.generatePublic(X509EncodedKeySpec(public.readBytes())),
                            factory.generatePrivate(PKCS8EncodedKeySpec(private.readBytes()))
                        )
                    )
                } catch (_: Exception) {
                    // A damaged key file is replaced; the phone will simply ask for approval again.
                }
            }
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(KEY_BITS) }.generateKeyPair()
            directory.mkdirs()
            private.writeBytes(pair.private.encoded)
            public.writeBytes(pair.public.encoded)
            return AdbKey(pair)
        }
    }
}

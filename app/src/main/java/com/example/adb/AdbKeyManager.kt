package com.example.adb

import android.content.Context
import android.util.Base64
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

/**
 * Manages the local-only 2048-bit RSA keypair used for ADB AUTH_SIGNATURE & AUTH_RSAPUBLICKEY.
 * Keys remain strictly in private internal storage (never synced or transmitted over network).
 */
class AdbKeyManager(private val context: Context) {

    companion object {
        private const val PRIVATE_KEY_FILE = "mirrorbridge_adb_rsa.pkcs8"
        private const val PUBLIC_KEY_FILE = "mirrorbridge_adb_rsa.x509"
        private const val KEY_LENGTH_WORDS = 64 // 2048 bits / 32 bits
        private const val ADB_PUBLIC_KEY_BYTES = 4 + 4 + (KEY_LENGTH_WORDS * 4) + (KEY_LENGTH_WORDS * 4) + 4

        // ASN.1 DER DigestInfo prefix for SHA-1 (required because ADB AUTH_TOKEN is already a raw 20-byte SHA-1 hash)
        private val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2B, 0x0E,
            0x03, 0x02, 0x1A, 0x05, 0x00, 0x04, 0x14
        )
    }

    @Volatile
    private var cachedKeyPair: KeyPair? = null

    @Synchronized
    fun getOrCreateKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }

        val privFile = File(context.filesDir, PRIVATE_KEY_FILE)
        val pubFile = File(context.filesDir, PUBLIC_KEY_FILE)

        if (privFile.exists() && pubFile.exists()) {
            runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val privateKey = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                val publicKey = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                return KeyPair(publicKey, privateKey).also { cachedKeyPair = it }
            }
        }
        return rotateKeyPair()
    }

    @Synchronized
    fun rotateKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        val pair = generator.generateKeyPair()

        File(context.filesDir, PRIVATE_KEY_FILE).writeBytes(pair.private.encoded)
        File(context.filesDir, PUBLIC_KEY_FILE).writeBytes(pair.public.encoded)
        cachedKeyPair = pair
        return pair
    }

    /**
     * Signs the 20-byte ADB AUTH_TOKEN challenge using PKCS#1 v1.5 padding over
     * (SHA-1 DigestInfo ASN.1 prefix || token), matching AOSP adbd's RSA_verify(NID_sha1, ...).
     */
    fun signAuthToken(token: ByteArray): ByteArray {
        val pair = getOrCreateKeyPair()
        val digestInfo = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
        System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_INFO_PREFIX.size)
        System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_INFO_PREFIX.size, token.size)

        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pair.private)
        return cipher.doFinal(digestInfo)
    }

    /**
     * Encodes the RSA public key in AOSP's 524-byte RSAPublicKey struct format,
     * Base64-encoded with the user@host identifier and trailing NUL byte.
     */
    fun getAdbPublicKeyPayload(identity: String = "mirrorbridge@android"): ByteArray {
        val pubKey = getOrCreateKeyPair().public as RSAPublicKey
        val binaryStruct = encodeAospRsaPublicKey(pubKey)
        val base64 = Base64.encodeToString(binaryStruct, Base64.NO_WRAP)
        return "$base64 $identity\u0000".toByteArray(Charsets.UTF_8)
    }

    fun getSha256Fingerprint(): String {
        val pubKey = getOrCreateKeyPair().public as RSAPublicKey
        val struct = encodeAospRsaPublicKey(pubKey)
        val digest = MessageDigest.getInstance("SHA-256").digest(struct)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    fun getMd5Fingerprint(): String {
        val pubKey = getOrCreateKeyPair().public as RSAPublicKey
        val struct = encodeAospRsaPublicKey(pubKey)
        val digest = MessageDigest.getInstance("MD5").digest(struct)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun encodeAospRsaPublicKey(publicKey: RSAPublicKey): ByteArray {
        val modulus = publicKey.modulus
        val r32 = BigInteger.ONE.shiftLeft(32)
        val r = BigInteger.ONE.shiftLeft(KEY_LENGTH_WORDS * 32)
        val rr = r.modPow(BigInteger.valueOf(2), modulus)

        // n0inv = - (modulus mod 2^32)^(-1) mod 2^32
        val n0 = modulus.mod(r32)
        val n0inv = r32.subtract(n0.modInverse(r32)).mod(r32).toInt()

        val nLimbs = toLittleEndianLimbs(modulus, KEY_LENGTH_WORDS)
        val rrLimbs = toLittleEndianLimbs(rr, KEY_LENGTH_WORDS)

        val buffer = ByteBuffer.allocate(ADB_PUBLIC_KEY_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(KEY_LENGTH_WORDS)
        buffer.putInt(n0inv)
        for (limb in nLimbs) buffer.putInt(limb)
        for (limb in rrLimbs) buffer.putInt(limb)
        buffer.putInt(publicKey.publicExponent.toInt())
        return buffer.array()
    }

    private fun toLittleEndianLimbs(value: BigInteger, wordCount: Int): IntArray {
        val limbs = IntArray(wordCount)
        var current = value
        val mask = BigInteger.valueOf(0xFFFFFFFFL)
        for (i in 0 until wordCount) {
            limbs[i] = current.and(mask).toInt()
            current = current.shiftRight(32)
        }
        return limbs
    }
}

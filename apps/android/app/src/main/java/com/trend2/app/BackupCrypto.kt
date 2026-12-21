package com.trend2.app

import java.security.GeneralSecurityException
import java.io.DataInputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal data class BackupCiphertext(
    val salt: ByteArray,
    val iv: ByteArray,
    val ciphertext: ByteArray
)

/** Platform-independent authenticated backup crypto; file selection remains an Android concern. */
internal object BackupCrypto {
    const val ITERATIONS = 310_000
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val TAG_BITS = 128


    private val STREAM_MAGIC = byteArrayOf(0x54, 0x32, 0x42, 0x4B, 0x55, 0x50, 0x30, 0x32)

    fun isStreamingFormat(prefix: ByteArray): Boolean =
        prefix.size >= STREAM_MAGIC.size &&
            prefix.copyOfRange(0, STREAM_MAGIC.size).contentEquals(STREAM_MAGIC)

    /**
     * Writes a versioned AES-GCM authenticated stream. Callers may gzip JSON before passing
     * it to the provided output stream; no plaintext or ciphertext-sized byte arrays are created.
     */
    suspend fun encryptStream(
        output: OutputStream,
        password: CharArray,
        writePlaintext: suspend (OutputStream) -> Unit
    ) {
        require(password.size >= 12) { "BACKUP_PASSWORD_TOO_SHORT" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        var keyBytes: ByteArray? = null
        var cipherOutput: CipherOutputStream? = null
        try {
            keyBytes = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            val header = DataOutputStream(output)
            header.write(STREAM_MAGIC)
            header.writeByte(SALT_BYTES)
            header.write(salt)
            header.writeByte(IV_BYTES)
            header.write(iv)
            header.flush()
            cipherOutput = CipherOutputStream(output, cipher)
            val nonClosing = object : FilterOutputStream(cipherOutput) {
                override fun close() { flush() /* encryptStream owns the GCM finalization */ }
            }
            writePlaintext(nonClosing)
            cipherOutput.close()
            cipherOutput = null
        } finally {
            runCatching { cipherOutput?.close() }
            keyBytes?.fill(0)
            salt.fill(0)
            iv.fill(0)
            password.fill('\u0000')
        }
    }

    /**
     * Reads the streaming v2 container. GCM authentication is checked when the input reaches EOF.
     * Consumers must read the entire stream before committing any imported data.
     */
    suspend fun decryptStream(
        input: InputStream,
        password: CharArray,
        consumePlaintext: suspend (InputStream) -> Unit
    ) {
        require(password.size >= 12) { "BACKUP_PASSWORD_TOO_SHORT" }
        val header = DataInputStream(input)
        val magic = ByteArray(STREAM_MAGIC.size)
        header.readFully(magic)
        require(magic.contentEquals(STREAM_MAGIC)) { "BACKUP_STREAM_MAGIC_INVALID" }
        val saltLength = header.readUnsignedByte()
        require(saltLength == SALT_BYTES) { "BACKUP_CRYPTO_FIELDS_INVALID" }
        val salt = ByteArray(saltLength)
        header.readFully(salt)
        val ivLength = header.readUnsignedByte()
        require(ivLength == IV_BYTES) { "BACKUP_CRYPTO_FIELDS_INVALID" }
        val iv = ByteArray(ivLength)
        header.readFully(iv)
        var keyBytes: ByteArray? = null
        var cipherInput: CipherInputStream? = null
        try {
            keyBytes = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipherInput = CipherInputStream(header, cipher)
            val nonClosing = object : FilterInputStream(cipherInput) {
                override fun close() { /* outer function owns the authenticated cipher stream */ }
            }
            consumePlaintext(nonClosing)
            // Drain to EOF so the GCM tag is always verified even when a parser stops early.
            val buffer = ByteArray(16 * 1024)
            while (cipherInput.read(buffer) >= 0) Unit
            cipherInput.close()
            cipherInput = null
        } catch (error: Exception) {
            throw GeneralSecurityException("BACKUP_STREAM_AUTHENTICATION_FAILED", error)
        } finally {
            runCatching { cipherInput?.close() }
            keyBytes?.fill(0)
            salt.fill(0)
            iv.fill(0)
            password.fill('\u0000')
        }
    }

    fun encrypt(plaintext: ByteArray, password: CharArray): BackupCiphertext {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        try {
            require(password.size >= 12) { "BACKUP_PASSWORD_TOO_SHORT" }
            val keyBytes = deriveKey(password, salt)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
                return BackupCiphertext(salt, iv, cipher.doFinal(plaintext))
            } finally {
                keyBytes.fill(0)
            }
        } catch (error: Exception) {
            salt.fill(0)
            iv.fill(0)
            throw error
        } finally {
            password.fill('\u0000')
        }
    }

    @Throws(GeneralSecurityException::class)
    fun decrypt(payload: BackupCiphertext, password: CharArray): ByteArray {
        try {
            require(password.size >= 12) { "BACKUP_PASSWORD_TOO_SHORT" }
            require(payload.salt.size == SALT_BYTES && payload.iv.size == IV_BYTES && payload.ciphertext.size >= TAG_BITS / 8) {
                "BACKUP_CRYPTO_FIELDS_INVALID"
            }
            val keyBytes = deriveKey(password, payload.salt)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, payload.iv))
                return cipher.doFinal(payload.ciphertext)
            } finally {
                keyBytes.fill(0)
            }
        } finally {
            password.fill('\u0000')
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val chars = password.copyOf()
        val spec = PBEKeySpec(chars, salt, ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }
}

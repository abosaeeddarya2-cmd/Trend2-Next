package com.trend2.app

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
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

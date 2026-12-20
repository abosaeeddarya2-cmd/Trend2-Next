package com.trend2.app

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    @Test fun encryptDecryptRoundTripsLargePayloadExactly() {
        val plain = ByteArray(384 * 1024 + 19).also { SecureRandom().nextBytes(it) }
        val encrypted = BackupCrypto.encrypt(plain, "correct horse battery".toCharArray())
        assertEquals(16, encrypted.salt.size)
        assertEquals(12, encrypted.iv.size)
        assertArrayEquals(plain, BackupCrypto.decrypt(encrypted, "correct horse battery".toCharArray()))
    }

    @Test fun wrongPasswordFailsAuthenticatedDecryption() {
        val encrypted = BackupCrypto.encrypt("Trend2 local backup".toByteArray(), "correct horse battery".toCharArray())
        assertThrows(AEADBadTagException::class.java) {
            BackupCrypto.decrypt(encrypted, "incorrect password value".toCharArray())
        }
    }

    @Test fun tamperingWithCiphertextIsRejected() {
        val encrypted = BackupCrypto.encrypt("Trend2 local backup".toByteArray(), "correct horse battery".toCharArray())
        encrypted.ciphertext[encrypted.ciphertext.lastIndex] = (encrypted.ciphertext.last().toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) {
            BackupCrypto.decrypt(encrypted, "correct horse battery".toCharArray())
        }
    }

    @Test fun encryptionAndDecryptionClearMutablePasswordBuffers() {
        val encryptPassword = "correct horse battery".toCharArray()
        val encrypted = BackupCrypto.encrypt("backup".toByteArray(), encryptPassword)
        assertTrue(encryptPassword.all { it == '\u0000' })

        val decryptPassword = "correct horse battery".toCharArray()
        assertArrayEquals("backup".toByteArray(), BackupCrypto.decrypt(encrypted, decryptPassword))
        assertTrue(decryptPassword.all { it == '\u0000' })
    }

    @Test fun rejectsShortPasswordsAndMalformedFields() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(byteArrayOf(1, 2, 3), "short".toCharArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(BackupCiphertext(ByteArray(8), ByteArray(12), ByteArray(16)), "correct horse battery".toCharArray())
        }
    }
}

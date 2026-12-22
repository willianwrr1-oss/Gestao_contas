package com.willian.nuvem.data

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Criptografia do arquivo de configurações: chave derivada da senha (PBKDF2) e AES-256-GCM.
 * Formato: "NDBK1" + sal (16) + iv (12) + dados cifrados com etiqueta de autenticação.
 */
object BackupCrypto {
    private val MAGIC = "NDBK1".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 310_000

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    fun seal(plain: ByteArray, password: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    fun open(data: ByteArray, password: String): ByteArray {
        require(data.size > 49 && data.copyOfRange(0, 5).contentEquals(MAGIC)) {
            "Este não é um arquivo de configurações do Next Drive."
        }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, data.copyOfRange(5, 21)), GCMParameterSpec(128, data, 21, 12))
        c.updateAAD(MAGIC)
        return c.doFinal(data, 33, data.size - 33)
    }
}

package com.music.chordly

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** First 32 bytes authorize history requests. The last 32 never leave the client. */
internal class HistoryEnvelope(code: String) {
    private val bytes = Base64.getUrlDecoder().decode(code).also { require(it.size == 64 && encode(it) == code) }
    val handle = encode(bytes.copyOfRange(0, 32))
    private val key = SecretKeySpec(bytes, 32, 32, "AES")
    fun seal(data: ByteArray): ByteArray {
        require(data.size in 1..32739)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        cipher.updateAAD(byteArrayOf(1))
        return byteArrayOf(1) + cipher.iv + cipher.doFinal(data)
    }
    fun open(data: ByteArray): ByteArray {
        require(data.size in 30..32768 && data.first() == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 1, 12))
        cipher.updateAAD(byteArrayOf(1))
        return cipher.doFinal(data, 13, data.size - 13)
    }
    companion object {
        private fun encode(data: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(data)
        fun createCode() = encode(ByteArray(64).also { SecureRandom().nextBytes(it) })
    }
}

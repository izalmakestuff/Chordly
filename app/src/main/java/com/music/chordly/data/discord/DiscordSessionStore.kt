package com.music.chordly.data.discord

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The SDK rotates refresh grants. Never store the bearer token or export the grant in backups. */
internal class DiscordSessionStore(context: Context, id: Long) {
    private val alias = "chordly.discord.$id"
    private val file = AtomicFile(File(context.noBackupFilesDir, alias))
    private val keyStore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(): SecretKey = keyStore.getKey(alias, null) as? SecretKey
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }

    @Synchronized fun hasGrant(): Boolean = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()

    @Synchronized fun read(): ByteArray? = runCatching {
        val bytes = file.readFully()
        require(bytes.size in 29..16412)
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            doFinal(bytes, 12, bytes.size - 12)
        }
    }.getOrNull()

    @Synchronized fun save(grant: ByteArray) {
        try {
            require(grant.size in 1..16384)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.iv + cipher.doFinal(grant)
            val out = file.startWrite()
            try {
                out.write(sealed)
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
                throw e
            }
        } finally {
            grant.fill(0)
        }
    }

    @Synchronized fun clear() {
        file.delete()
        runCatching { keyStore.deleteEntry(alias) }
    }
}

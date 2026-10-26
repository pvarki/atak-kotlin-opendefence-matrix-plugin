package fi.opendefence.atak.matrix.service

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A small secret on disk, sealed with AES-GCM under a key that never leaves Android Keystore (JM, docs/security.md).
 * The Matrix session's tokens and the store's key live here, in the plugin's no-backup directory.
 */
internal class SealedFile(
    private val file: File,
) {
    /** The plain bytes, or null when there is no file. Throws when the file does not open, e.g. after a key loss. */
    fun read(): ByteArray? = file.takeIf { it.isFile }?.readBytes()?.let(::open)

    fun write(plain: ByteArray) {
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(seal(plain))
        check(tmp.renameTo(file)) { "cannot replace $file" }
    }

    fun delete() {
        file.delete()
    }

    private companion object {
        const val ALIAS = "odmatrix-sealed"
        const val IV = 12
        const val TAG_BITS = 128

        fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
            val spec =
                KeyGenParameterSpec
                    .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
        }

        fun seal(plain: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            return cipher.iv + cipher.doFinal(plain)
        }

        fun open(sealed: ByteArray): ByteArray {
            require(sealed.size > IV) { "truncated" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV))
            return cipher.doFinal(sealed, IV, sealed.size - IV)
        }
    }
}

/** The key of the SDK's SQLite stores: 32 random bytes, made once and kept sealed. */
internal fun storeKey(file: SealedFile): ByteArray = file.read() ?: ByteArray(32).also { SecureRandom().nextBytes(it) }.also(file::write)

package com.ocarroeletrico.uikit

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted store for the few secrets and personal choices that stay on the phone: the
 * olh'o'posto token, the Garage (with vehicle nicknames), the Wallet and unsent drafts.
 *
 * - AES-256-GCM, key generated in the Android Keystore and never leaving it.
 * - StrongBox when the phone has a dedicated security chip (Titan M, Knox Vault), falling back
 *   automatically to the TEE when it does not.
 * - Every file is sealed with its own random IV; the app ships `allowBackup="false"` and
 *   `dataExtractionRules` excluding cloud backup and device transfer, so nothing leaves the phone.
 */
class KeystoreVault(
    private val context: Context,
    private val alias: String = "ocarroeletrico_vault",
) {
    private val dir = File(context.filesDir, "vault")
    private val lock = Any()

    /** "strongbox" on phones with a dedicated chip, "tee" otherwise (or when StrongBox failed). */
    val securityLevel: String
        get() = runCatching {
            val key = key()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val info = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java) as KeyInfo
                when (info.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> "strongbox"
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "tee"
                    else -> "software"
                }
            } else "tee"
        }.getOrDefault("unknown")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        // StrongBox first: a dedicated chip resists physical attacks the TEE does not.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generator.init(spec(strongBox = true))
                return generator.generateKey()
            } catch (_: Exception) {
                // No StrongBox on this phone (or its chip refused the key): use the TEE.
            }
        }
        generator.init(spec(strongBox = false))
        return generator.generateKey()
    }

    private fun spec(strongBox: Boolean): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setIsStrongBoxBacked(true)
        return builder.build()
    }

    /** [version][12-byte IV][ciphertext + 16-byte GCM tag]. */
    internal fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return byteArrayOf(FORMAT_VERSION) + iv + ciphertext
    }

    internal fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > 1 + IV_BYTES + TAG_BYTES) { "sealed value too short" }
        require(sealed[0] == FORMAT_VERSION) { "unknown vault format" }
        val iv = sealed.copyOfRange(1, 1 + IV_BYTES)
        val ciphertext = sealed.copyOfRange(1 + IV_BYTES, sealed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    /** Encrypts [value] under [name], replacing any previous one atomically. */
    fun put(name: String, value: String) {
        synchronized(lock) {
            dir.mkdirs()
            val file = fileFor(name)
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeBytes(seal(value.toByteArray(Charsets.UTF_8)))
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) throw java.io.IOException("could not save vault entry")
            }
        }
    }

    /** The stored value, or null when missing or unreadable (a key that was invalidated clears it). */
    fun get(name: String): String? = synchronized(lock) {
        val file = fileFor(name)
        if (!file.isFile) return null
        runCatching { String(open(file.readBytes()), Charsets.UTF_8) }.onFailure { file.delete() }.getOrNull()
    }

    fun delete(name: String) {
        synchronized(lock) { fileFor(name).delete() }
    }

    fun clear() {
        synchronized(lock) { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun fileFor(name: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(name.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it) }.take(32) + ".vault")
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = 16
    }
}

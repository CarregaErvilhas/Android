package com.ocarroeletrico.uikit

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/** Result of reading an encrypted entry, keeping missing entries distinct from transient Keystore/I/O failures. */
sealed class VaultRead {
    data class Found(val value: String) : VaultRead()
    object Missing : VaultRead()
    object Error : VaultRead()
}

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

    /**
     * "strongbox" on phones with a dedicated chip, "tee" for a hardware-backed key in the TEE,
     * "software" when the key is not hardware-backed, "unknown" when it cannot be verified.
     */
    val securityLevel: String
        get() = synchronized(lock) {
            runCatching {
                val key = key()
                val info = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java) as KeyInfo
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    when (info.securityLevel) {
                        KeyProperties.SECURITY_LEVEL_STRONGBOX -> "strongbox"
                        KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "tee"
                        else -> "software"
                    }
                } else if (info.isInsideSecureHardware) "tee" else "software"
            }.getOrDefault("unknown")
        }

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

    /** [version][12-byte IV][ciphertext + 16-byte GCM tag], binding [aad] so files cannot be swapped across keys. */
    internal fun seal(plain: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return byteArrayOf(FORMAT_VERSION) + iv + ciphertext
    }

    internal fun open(sealed: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        // The sealed form of an empty string is exactly version + IV + tag (29 bytes).
        require(sealed.size >= 1 + IV_BYTES + TAG_BYTES) { "sealed value too short" }
        require(sealed[0] == FORMAT_VERSION) { "unknown vault format" }
        val iv = sealed.copyOfRange(1, 1 + IV_BYTES)
        val ciphertext = sealed.copyOfRange(1 + IV_BYTES, sealed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    /**
     * Encrypts [value] under [name], replacing any previous one atomically. If the replacement
     * fails, the previous entry stays and an [IOException] is thrown for the caller to report.
     */
    fun put(name: String, value: String) {
        synchronized(lock) {
            dir.mkdirs()
            val file = fileFor(name)
            val tmp = File(dir, file.name + ".tmp")
            val aad = name.toByteArray(Charsets.UTF_8)
            tmp.writeBytes(seal(value.toByteArray(Charsets.UTF_8), aad))
            try {
                try {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (e: IOException) {
                tmp.delete()
                throw e
            }
        }
    }

    /**
     * Reads [name], distinguishing [VaultRead.Missing] from [VaultRead.Error].
     * Only deletes the file when the Keystore key itself is permanently invalidated; a GCM tag
     * mismatch or transient failure keeps the file intact (quarantined as Error) so user data
     * is never silently wiped by a single corrupted byte or transient keystore hiccup.
     */
    fun read(name: String): VaultRead = synchronized(lock) {
        val file = fileFor(name)
        if (!file.isFile) return VaultRead.Missing
        val aad = name.toByteArray(Charsets.UTF_8)
        try {
            VaultRead.Found(String(open(file.readBytes(), aad), Charsets.UTF_8))
        } catch (_: KeyPermanentlyInvalidatedException) {
            file.delete()
            VaultRead.Missing
        } catch (_: AEADBadTagException) {
            VaultRead.Error
        } catch (_: Exception) {
            VaultRead.Error
        }
    }

    /** Convenience accessor returning the stored value, or null when missing or unreadable. */
    fun get(name: String): String? = (read(name) as? VaultRead.Found)?.value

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

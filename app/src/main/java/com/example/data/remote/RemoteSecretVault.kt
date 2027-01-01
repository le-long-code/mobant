package com.example.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.KeyStore
import org.bouncycastle.util.encoders.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Abstraction for AEAD encryption so JVM unit tests can exercise vault storage
 * without requiring Android's hardware Keystore provider.
 */
interface VaultCipherProvider {
    fun encrypt(plaintext: ByteArray): EncryptedBlob
    fun decrypt(blob: EncryptedBlob): ByteArray
}

data class EncryptedBlob(
    val ivBase64: String,
    val ciphertextBase64: String,
)

class AndroidKeystoreCipherProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : VaultCipherProvider {

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plaintext: ByteArray): EncryptedBlob {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedBlob(
            ivBase64 = Base64.toBase64String(iv),
            ciphertextBase64 = Base64.toBase64String(ciphertext),
        )
    }

    override fun decrypt(blob: EncryptedBlob): ByteArray {
        val iv = Base64.decode(blob.ivBase64)
        val ciphertext = Base64.decode(blob.ciphertextBase64)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        return cipher.doFinal(ciphertext)
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "mobant_remote_secrets_aes_gcm_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

/**
 * Device-only encrypted vault storing Remote Servers credentials and SSH private keys
 * as per-entry AES-256-GCM blobs in an app-private file excluded from OS backups.
 */
class RemoteSecretVault(
    private val vaultFile: File,
    private val cipherProvider: VaultCipherProvider = AndroidKeystoreCipherProvider(),
) {
    private val lock = Any()

    constructor(context: Context) : this(
        vaultFile = File(context.applicationContext.filesDir, VAULT_FILE_NAME),
        cipherProvider = AndroidKeystoreCipherProvider(),
    )

    fun saveSecret(alias: String = UUID.randomUUID().toString(), payload: RemoteSecretPayload): String {
        val resolvedAlias = alias.ifBlank { UUID.randomUUID().toString() }
        val jsonBytes = JSONObject()
            .put("password", payload.password)
            .put("privateKeyPem", payload.privateKeyPem)
            .put("keyPassphrase", payload.keyPassphrase)
            .put("bearerToken", payload.bearerToken)
            .put("basicPassword", payload.basicPassword)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val encrypted = try {
            cipherProvider.encrypt(jsonBytes)
        } finally {
            jsonBytes.fill(0)
        }

        synchronized(lock) {
            val root = readVaultJsonStrictLocked()
            root.put(
                resolvedAlias,
                JSONObject()
                    .put("iv", encrypted.ivBase64)
                    .put("ct", encrypted.ciphertextBase64),
            )
            writeVaultJsonAtomicLocked(root)
        }
        return resolvedAlias
    }

    fun getSecret(alias: String): RemoteSecretPayload? {
        if (alias.isBlank()) return null
        val entry = synchronized(lock) {
            readVaultJsonOrEmptyLocked().optJSONObject(alias)
        } ?: return null

        val iv = entry.optString("iv", "")
        val ct = entry.optString("ct", "")
        if (iv.isBlank() || ct.isBlank()) return null

        val decrypted = try {
            cipherProvider.decrypt(EncryptedBlob(iv, ct))
        } catch (_: Exception) {
            return null
        }

        return try {
            val obj = JSONObject(decrypted.toString(Charsets.UTF_8))
            RemoteSecretPayload(
                password = obj.optString("password", ""),
                privateKeyPem = obj.optString("privateKeyPem", ""),
                keyPassphrase = obj.optString("keyPassphrase", ""),
                bearerToken = obj.optString("bearerToken", ""),
                basicPassword = obj.optString("basicPassword", ""),
            )
        } catch (_: Exception) {
            null
        } finally {
            decrypted.fill(0)
        }
    }

    fun hasSecret(alias: String): Boolean {
        if (alias.isBlank()) return false
        return synchronized(lock) {
            readVaultJsonOrEmptyLocked().has(alias)
        }
    }

    fun deleteSecret(alias: String) {
        if (alias.isBlank()) return
        synchronized(lock) {
            val root = readVaultJsonStrictLocked()
            if (root.has(alias)) {
                root.remove(alias)
                writeVaultJsonAtomicLocked(root)
            }
        }
    }

    fun listAliasesWithPrefix(prefix: String): List<String> {
        if (prefix.isBlank()) return emptyList()
        return synchronized(lock) {
            val root = readVaultJsonOrEmptyLocked()
            val out = mutableListOf<String>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.startsWith(prefix)) out.add(key)
            }
            out
        }
    }

    fun deleteAliasesWithPrefix(prefix: String): Int {
        if (prefix.isBlank()) return 0
        return synchronized(lock) {
            val root = readVaultJsonStrictLocked()
            val toRemove = mutableListOf<String>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.startsWith(prefix)) toRemove.add(key)
            }
            if (toRemove.isNotEmpty()) {
                toRemove.forEach { root.remove(it) }
                writeVaultJsonAtomicLocked(root)
            }
            toRemove.size
        }
    }

    private fun readVaultJsonStrictLocked(): JSONObject {
        if (!vaultFile.exists()) return JSONObject()
        return try {
            JSONObject(vaultFile.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            throw IOException("Refusing to overwrite unreadable or corrupt secret vault.", e)
        }
    }

    private fun readVaultJsonOrEmptyLocked(): JSONObject {
        if (!vaultFile.exists()) return JSONObject()
        return try {
            JSONObject(vaultFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun writeVaultJsonAtomicLocked(json: JSONObject) {
        val parent = vaultFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tempFile = File(parent, "${vaultFile.name}.tmp")
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        try {
            tempFile.outputStream().use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tempFile.renameTo(vaultFile)) {
                vaultFile.outputStream().use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                tempFile.delete()
            }
        } catch (e: IOException) {
            tempFile.delete()
            throw e
        } finally {
            bytes.fill(0)
        }
    }

    companion object {
        const val VAULT_FILE_NAME = "remote_secrets_vault.json"

        fun userPrefix(userId: Long): String = "u:$userId:"

        fun workspacePrefix(userId: Long, workspaceId: Long): String = "u:$userId:w:$workspaceId:"

        fun scopedAlias(
            userId: Long,
            workspaceId: Long?,
            entryUid: String = UUID.randomUUID().toString(),
        ): String {
            val safeUid = entryUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "")
                .ifEmpty { UUID.randomUUID().toString() }
            return if (workspaceId != null) {
                "u:$userId:w:$workspaceId:s:$safeUid"
            } else {
                "u:$userId:global:s:$safeUid"
            }
        }
    }
}

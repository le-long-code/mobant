package com.example

import com.example.data.local.TrustedHostKeyEntity
import com.example.data.remote.EncryptedBlob
import com.example.data.remote.RemoteAuthMethod
import com.example.data.remote.RemoteProtocolMode
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.RemoteSecretVault
import com.example.data.remote.RemoteServerDraft
import com.example.data.remote.RemoteValidationAndSecurity
import com.example.data.remote.SshKeyGenerator
import com.example.data.remote.TofuStatus
import com.example.data.remote.VaultCipherProvider
import java.io.File
import java.security.SecureRandom
import org.bouncycastle.util.encoders.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteServersSecurityAndValidationTest {

    @Test
    fun validateServerDraft_validCombinedServerWithGeneratedKey_passes() {
        val kp = SshKeyGenerator.generateEd25519KeyPair("unit-test")
        assertTrue(kp.privateKeyPem.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertTrue(kp.openSshPublicKey.startsWith("ssh-ed25519 "))
        assertTrue(kp.fingerprintSha256.startsWith("SHA256:"))

        val draft = RemoteServerDraft(
            name = "Prod VPS",
            host = "prod.example.com",
            sshPortText = "2222",
            protocolMode = RemoteProtocolMode.COMBINED,
            username = "deploy",
            authMethod = RemoteAuthMethod.SSH_KEY,
            baseRemotePath = "/var/www/docs",
            httpsBaseUrl = "https://api.example.com",
            privateKeyPemInput = kp.privateKeyPem,
        )
        val result = RemoteValidationAndSecurity.validateServerDraft(draft)
        assertTrue("Expected valid draft, got errors=${result.errors}", result.isValid)
    }

    @Test
    fun validateServerDraft_blocksInvalidPortCleartextHttpAndUrlCredentials() {
        val badDraft = RemoteServerDraft(
            name = "",
            host = "bad host/path",
            sshPortText = "70000",
            protocolMode = RemoteProtocolMode.COMBINED,
            username = "",
            authMethod = RemoteAuthMethod.SSH_KEY,
            privateKeyPemInput = "not-a-key",
            httpsBaseUrl = "http://user:pass@lan.local:8080",
            allowCleartextHttp = false,
        )
        val result = RemoteValidationAndSecurity.validateServerDraft(badDraft)
        assertFalse(result.isValid)
        assertTrue(result.errors.containsKey("name"))
        assertTrue(result.errors.containsKey("host"))
        assertTrue(result.errors.containsKey("sshPort"))
        assertTrue(result.errors.containsKey("username"))
        assertTrue(result.errors.containsKey("secret"))
        assertTrue(result.errors.containsKey("httpsBaseUrl"))
    }

    @Test
    fun validateBaseUrl_allowsHttpOnlyWhenExplicitlyOptedIn() {
        assertNotNull(RemoteValidationAndSecurity.validateBaseUrl("http://192.168.1.10:8080", allowCleartextHttp = false))
        assertNull(RemoteValidationAndSecurity.validateBaseUrl("http://192.168.1.10:8080", allowCleartextHttp = true))
        assertNotNull(RemoteValidationAndSecurity.validateBaseUrl("https://user:pass@api.example.com", allowCleartextHttp = false))
        assertEquals(
            "https://api.example.com/v1/upload",
            RemoteValidationAndSecurity.buildHttpsUrl("https://api.example.com/", "v1/upload", allowCleartextHttp = false),
        )
    }

    @Test
    fun pathAndFilenameSanitization_preventsTraversal() {
        assertEquals("/var/www", RemoteValidationAndSecurity.sanitizeRemotePath("/var/www/../www/./"))
        assertEquals("/etc/file.txt", RemoteValidationAndSecurity.joinRemotePath("/etc", "../../file.txt"))
        assertEquals("/var", RemoteValidationAndSecurity.parentRemotePath("/var/www"))
        assertEquals("/", RemoteValidationAndSecurity.parentRemotePath("/var"))
        assertEquals("report.pdf", RemoteValidationAndSecurity.sanitizeDownloadFilename("../../secret/report.pdf"))
        assertFalse(RemoteValidationAndSecurity.sanitizeDownloadFilename("..\\evil:name?.txt").contains('/'))
        assertFalse(RemoteValidationAndSecurity.sanitizeDownloadFilename("..\\evil:name?.txt").contains('\\'))
    }

    @Test
    fun tofuEvaluation_distinguishesNewMatchAndMismatch() {
        val fpA = RemoteValidationAndSecurity.formatSha256Fingerprint("key-A".toByteArray())
        val fpB = RemoteValidationAndSecurity.formatSha256Fingerprint("key-B".toByteArray())
        assertEquals(TofuStatus.NEW_HOST, RemoteValidationAndSecurity.evaluateTofuStatus(null, fpA))

        val pinned = TrustedHostKeyEntity(
            hostPortKey = "example.com:22",
            algorithm = "ssh-ed25519",
            fingerprintSha256 = fpA,
            publicKeyBase64 = "AAAA",
        )
        assertEquals(TofuStatus.MATCH, RemoteValidationAndSecurity.evaluateTofuStatus(pinned, fpA))
        assertEquals(TofuStatus.MISMATCH, RemoteValidationAndSecurity.evaluateTofuStatus(pinned, fpB))
    }

    @Test
    fun redaction_masksSensitiveHeadersAndSecrets() {
        val headers = mapOf(
            "Authorization" to "Bearer super-secret-token",
            "X-API-Key" to "sk-123456",
            "Content-Type" to "application/json",
        )
        val redacted = RemoteValidationAndSecurity.redactSensitiveHeaders(headers)
        assertFalse(redacted["Authorization"]!!.contains("super-secret-token"))
        assertFalse(redacted["X-API-Key"]!!.contains("sk-123456"))
        assertEquals("application/json", redacted["Content-Type"])

        val maskedLog = RemoteValidationAndSecurity.redactSecretsInText(
            "Failed using pass=MyTopSecretPass123!",
            listOf("MyTopSecretPass123!"),
        )
        assertFalse(maskedLog.contains("MyTopSecretPass123!"))
        assertTrue(maskedLog.contains("[REDACTED]"))
    }

    @Test
    fun secretVault_encryptsAndDeletesWithoutPlaintextLeak() {
        val tempFile = File.createTempFile("mobant_vault_test", ".json").apply { deleteOnExit() }
        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val key = keyGen.generateKey()
        val softwareCipher = object : VaultCipherProvider {
            override fun encrypt(plaintext: ByteArray): EncryptedBlob {
                val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
                return EncryptedBlob(
                    ivBase64 = Base64.toBase64String(iv),
                    ciphertextBase64 = Base64.toBase64String(cipher.doFinal(plaintext)),
                )
            }

            override fun decrypt(blob: EncryptedBlob): ByteArray {
                val iv = Base64.decode(blob.ivBase64)
                val ct = Base64.decode(blob.ciphertextBase64)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                return cipher.doFinal(ct)
            }
        }

        val vault = RemoteSecretVault(tempFile, softwareCipher)
        val payload = RemoteSecretPayload(
            password = "ultra-secret-password",
            bearerToken = "tok-987654321",
        )
        val alias = vault.saveSecret(payload = payload)
        assertTrue(vault.hasSecret(alias))

        val diskContents = tempFile.readText(Charsets.UTF_8)
        assertFalse(diskContents.contains("ultra-secret-password"))
        assertFalse(diskContents.contains("tok-987654321"))

        val restored = vault.getSecret(alias)
        assertNotNull(restored)
        assertEquals("ultra-secret-password", restored!!.password)
        assertEquals("tok-987654321", restored.bearerToken)

        vault.deleteSecret(alias)
        assertFalse(vault.hasSecret(alias))
        assertNull(vault.getSecret(alias))
        tempFile.delete()
    }
}

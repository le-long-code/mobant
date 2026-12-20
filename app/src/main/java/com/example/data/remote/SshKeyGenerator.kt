package com.example.data.remote

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.StringWriter
import java.security.SecureRandom
import org.bouncycastle.util.encoders.Base64
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter

object SshKeyGenerator {

    /**
     * Generates a fresh Ed25519 SSH keypair using Bouncy Castle's lightweight API
     * so it works reliably on all Android versions (API 24+) without touching
     * global JCA security providers.
     */
    fun generateEd25519KeyPair(comment: String = "mobant-tablet"): GeneratedKeyPair {
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = generator.generateKeyPair()

        val privateParams = pair.private as Ed25519PrivateKeyParameters
        val publicParams = pair.public as Ed25519PublicKeyParameters

        val openSshPrivateBytes = OpenSSHPrivateKeyUtil.encodePrivateKey(privateParams)
        val openSshPublicBytes = OpenSSHPublicKeyUtil.encodePublicKey(publicParams)

        val pemWriterString = StringWriter()
        PemWriter(pemWriterString).use { writer ->
            writer.writeObject(PemObject("OPENSSH PRIVATE KEY", openSshPrivateBytes))
        }
        val privateKeyPem = pemWriterString.toString()

        val sanitizedComment = comment.trim().replace(Regex("\\s+"), "_").ifEmpty { "mobant-tablet" }
        val publicBase64 = Base64.toBase64String(openSshPublicBytes)
        val openSshPublicKey = "ssh-ed25519 $publicBase64 $sanitizedComment"
        val fingerprint = RemoteValidationAndSecurity.formatSha256Fingerprint(openSshPublicBytes)

        openSshPrivateBytes.fill(0)

        return GeneratedKeyPair(
            algorithm = "ssh-ed25519",
            privateKeyPem = privateKeyPem,
            openSshPublicKey = openSshPublicKey,
            fingerprintSha256 = fingerprint,
        )
    }

    /**
     * Renders an offline QR code bitmap for displaying an OpenSSH public key
     * or server endpoint on the tablet screen.
     */
    fun renderQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        if (content.isBlank()) return null
        return try {
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        } catch (_: Exception) {
            null
        }
    }
}

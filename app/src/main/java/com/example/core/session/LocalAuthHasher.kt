package com.example.core.session

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.bouncycastle.util.encoders.Base64

data class PinHashRecord(
    val hashBase64: String,
    val saltBase64: String,
)

/**
 * Pure-Kotlin/JDK salted PBKDF2-HMAC-SHA256 PIN hasher with constant-time verification.
 * Uses BouncyCastle Base64 (already bundled in MOBANT) so API 24+ and JVM tests match identically.
 *
 * Security note: protects local profile switching on shared tablets against casual access;
 * it is not a replacement for Android OS Multiple Users / Managed Profiles on rooted devices.
 */
object LocalAuthHasher {
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 8

    private val secureRandom = SecureRandom()
    private val pinPattern = Regex("^\\d{$MIN_PIN_LENGTH,$MAX_PIN_LENGTH}$")

    fun isValidPinFormat(pin: String): Boolean = pinPattern.matches(pin)

    fun hashPin(pin: String, iterations: Int = ITERATIONS): PinHashRecord {
        require(isValidPinFormat(pin)) {
            "PIN must be $MIN_PIN_LENGTH to $MAX_PIN_LENGTH digits."
        }
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val derived = derive(pin.toCharArray(), salt, iterations)
        return try {
            PinHashRecord(
                hashBase64 = Base64.toBase64String(derived),
                saltBase64 = Base64.toBase64String(salt),
            )
        } finally {
            derived.fill(0)
            salt.fill(0)
        }
    }

    fun verifyPin(
        candidatePin: String,
        storedHashBase64: String,
        storedSaltBase64: String,
        iterations: Int = ITERATIONS,
    ): Boolean {
        if (storedHashBase64.isBlank() || storedSaltBase64.isBlank()) return false
        if (!isValidPinFormat(candidatePin)) return false
        val salt = try {
            Base64.decode(storedSaltBase64)
        } catch (_: Exception) {
            return false
        }
        val expectedHash = try {
            Base64.decode(storedHashBase64)
        } catch (_: Exception) {
            salt.fill(0)
            return false
        }
        if (salt.isEmpty() || expectedHash.isEmpty()) {
            salt.fill(0)
            expectedHash.fill(0)
            return false
        }
        val candidateHash = derive(candidatePin.toCharArray(), salt, iterations)
        return try {
            MessageDigest.isEqual(expectedHash, candidateHash)
        } finally {
            salt.fill(0)
            expectedHash.fill(0)
            candidateHash.fill(0)
        }
    }

    private fun derive(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }
}

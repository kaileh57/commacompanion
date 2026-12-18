package app.comma.link

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Anything the comma's link refuses: a malformed frame, a failed tag, a step out of order. */
class LinkError(message: String) : Exception(message)

/** The primitives sunnypilot's Bluetooth link is built from, with the same inputs and outputs as its Python. */
internal object Crypto {
    private val random = SecureRandom()

    fun random(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    fun sha256(vararg parts: ByteArray): ByteArray = digest("SHA-256", parts)
    fun sha512(vararg parts: ByteArray): ByteArray = digest("SHA-512", parts)

    private fun digest(alg: String, parts: Array<out ByteArray>) =
        MessageDigest.getInstance(alg).run { parts.forEach { update(it) }; digest() }

    fun hmac256(key: ByteArray, vararg data: ByteArray) = hmac("HmacSHA256", key, data)
    fun hmac512(key: ByteArray, vararg data: ByteArray) = hmac("HmacSHA512", key, data)

    private fun hmac(alg: String, key: ByteArray, data: Array<out ByteArray>) =
        Mac.getInstance(alg).run { init(SecretKeySpec(key, alg)); data.forEach { update(it) }; doFinal() }

    /** RFC 5869 with SHA-256. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmac256(salt, ikm)
        val out = java.io.ByteArrayOutputStream()
        var block = ByteArray(0)
        var i = 1
        while (out.size() < length) {
            block = hmac256(prk, block, info, byteArrayOf(i++.toByte()))
            out.write(block)
        }
        return out.toByteArray().copyOf(length)
    }

    /** X25519 with the usual clamping. An all-zero result means a low-order point, which the link refuses. */
    fun x25519(scalar: ByteArray, point: ByteArray): ByteArray {
        if (scalar.size != 32 || point.size != 32) throw LinkError("key size")
        val out = ByteArray(32)
        if (!X25519.calculateAgreement(scalar, 0, point, 0, out, 0)) throw LinkError("low-order point")
        return out
    }

    fun x25519Public(scalar: ByteArray) = ByteArray(32).also { X25519.scalarMultBase(scalar, 0, it, 0) }

    /** The 12-byte ChaCha20-Poly1305 nonce: four zero bytes, then the counter in little-endian order. */
    fun nonce(n: Long) = ByteArray(12).also { for (i in 0 until 8) it[4 + i] = (n ushr (8 * i)).toByte() }

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val c = ChaCha20Poly1305().apply { init(true, AEADParameters(KeyParameter(key), 128, nonce, aad)) }
        val out = ByteArray(c.getOutputSize(plain.size))
        val n = c.processBytes(plain, 0, plain.size, out, 0)
        c.doFinal(out, n)
        return out
    }

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray {
        val c = ChaCha20Poly1305().apply { init(false, AEADParameters(KeyParameter(key), 128, nonce, aad)) }
        val out = ByteArray(c.getOutputSize(sealed.size))
        return try {
            val n = c.processBytes(sealed, 0, sealed.size, out, 0)
            c.doFinal(out, n)
            out
        } catch (e: InvalidCipherTextException) {
            throw LinkError("authentication failed")
        }
    }

    /** Unpadded URL-safe base64, as sunnypilot writes keys. */
    fun b64(data: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    fun unb64(text: String): ByteArray = java.util.Base64.getUrlDecoder().decode(text)
}

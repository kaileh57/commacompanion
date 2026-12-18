package app.comma.link

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.json.Json
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The phone's keys for the comma. The P-256 signing key never leaves the Android Keystore. The X25519 key used to
 * resume is kept encrypted under a Keystore AES key, since the Keystore cannot hold X25519 on every phone.
 */
internal class KeystoreKeys(context: Context) : PhoneKeys {
    private val prefs = context.getSharedPreferences("comma-link", Context.MODE_PRIVATE)
    private val store = KeyStore.getInstance(STORE).apply { load(null) }

    private val signer: PrivateKey by lazy {
        (store.getKey(SIGN, null) as? PrivateKey) ?: KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).run {
            initialize(KeyGenParameterSpec.Builder(SIGN, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).build())
            generateKeyPair().private
        }
    }

    override val spki: ByteArray get() = signer.let { store.getCertificate(SIGN).publicKey.encoded }

    override fun sign(data: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run { initSign(signer); update(data); sign() }

    override val static: ByteArray by lazy {
        prefs.getString(STATIC, null)?.let { runCatching { open(Crypto.unb64(it)) }.getOrNull() }
            ?: Crypto.random(32).also { prefs.edit().putString(STATIC, Crypto.b64(seal(it))).apply() }
    }

    private fun wrapping(): SecretKey = (store.getKey(WRAP, null) as? SecretKey)
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(WRAP, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }

    private fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, wrapping()) }
        return c.iv + c.doFinal(plain)
    }

    private fun open(sealed: ByteArray): ByteArray =
        Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, wrapping(), GCMParameterSpec(128, sealed, 0, IV)) }
            .doFinal(sealed, IV, sealed.size - IV)

    /** The comma this phone paired with, and the address it was last reached at. */
    var grant: CommaGrant?
        get() = prefs.getString(GRANT, null)?.let { runCatching { Json.decodeFromString(CommaGrant.serializer(), it) }.getOrNull() }
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(GRANT).remove(ADDRESS) else putString(GRANT, Json.encodeToString(CommaGrant.serializer(), value))
            }.apply()
        }

    var address: String?
        get() = prefs.getString(ADDRESS, null)
        set(value) = prefs.edit().putString(ADDRESS, value).apply()

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val SIGN = "comma-link-sign"
        const val WRAP = "comma-link-wrap"
        const val AES = "AES/GCM/NoPadding"
        const val IV = 12
        const val STATIC = "static"
        const val GRANT = "grant"
        const val ADDRESS = "address"
    }
}

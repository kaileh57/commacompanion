package app.comma.navigation

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.comma.BuildConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The driver's own Google Maps key, sealed under an Android Keystore key. It goes only to Google's place search and
 * routes: never to a log, the comma or the car's status. A sealed key this phone can no longer open counts as unset.
 */
internal object MapsKey {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "maps-key-wrap"
    private const val AES = "AES/GCM/NoPadding"
    private const val IV = 12
    private const val TAG_BITS = 128
    private const val SEALED = "sealed"
    private val shape = Regex("AIza[0-9A-Za-z_-]{35}")
    private var prefs: SharedPreferences? = null
    @Volatile private var pasted = ""

    /** The key the services use: the driver's own, else the one this build carries, else none. */
    val value: String get() = pasted.ifEmpty { BuildConfig.MAPS_KEY }

    /** True when the driver entered a key on this phone. */
    val own: Boolean get() = pasted.isNotEmpty()

    fun attach(context: Context) {
        val store = context.getSharedPreferences("maps-key", Context.MODE_PRIVATE).also { prefs = it }
        pasted = store.getString(SEALED, null)?.let { runCatching { open(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull() }
            .orEmpty()
    }

    fun valid(text: String) = shape.matches(text.trim())

    /** Keeps [text] when it has the shape of a Google key. */
    fun save(text: String): Boolean {
        val key = text.trim()
        if (!valid(key)) return false
        prefs?.edit { putString(SEALED, Base64.encodeToString(seal(key.toByteArray()), Base64.NO_WRAP)) }
        pasted = key
        return true
    }

    fun clear() {
        prefs?.edit { remove(SEALED) }
        pasted = ""
    }

    private fun wrapping(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        return (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, wrapping()) }
        return c.iv + c.doFinal(plain)
    }

    private fun open(sealed: ByteArray): String =
        Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, wrapping(), GCMParameterSpec(TAG_BITS, sealed, 0, IV)) }
            .doFinal(sealed, IV, sealed.size - IV).decodeToString()
}

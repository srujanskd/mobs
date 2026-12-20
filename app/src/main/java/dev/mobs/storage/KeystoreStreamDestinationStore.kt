package dev.mobs.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import dev.mobs.stream.DestinationResult
import dev.mobs.stream.StreamDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypt the entire list, including full publish URLs, with the existing Keystore key. */
class KeystoreStreamDestinationStore(context: Context) : StreamDestinationStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override suspend fun load(): List<StreamConnection> = withContext(Dispatchers.IO) {
        try {
            val sealed = prefs.getString(KEY_CONNECTIONS, null)
            if (sealed == null) {
                // Keep the legacy entry until the first successful list write.
                val server = prefs.getString(KEY_SERVER, null) ?: return@withContext emptyList()
                val key = prefs.getString(KEY_STREAM_KEY, null) ?: return@withContext emptyList()
                val result = StreamDestination.parse(server, decrypt(key))
                return@withContext if (result is DestinationResult.Valid) {
                    listOf(StreamConnection.legacy(result.destination))
                } else emptyList()
            }
            val entries = JSONArray(decrypt(sealed))
            buildList {
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    val result = StreamDestination.parse(entry.getString("server"), entry.getString("key"))
                    if (result is DestinationResult.Valid) {
                        add(StreamConnection(entry.getString("name"), result.destination))
                    }
                }
            }
        } catch (e: Exception) {
            if (!e.isKeystoreFailure() && e !is IllegalArgumentException && e !is JSONException) throw e
            Log.w(TAG, "Saved connections are unreadable")
            emptyList()
        }
    }

    override suspend fun save(connections: List<StreamConnection>): Boolean = withContext(Dispatchers.IO) {
        try {
            val entries = JSONArray()
            for (connection in connections) {
                entries.put(JSONObject().put("name", connection.name)
                    .put("server", connection.destination.server)
                    .put("key", connection.destination.streamKey))
            }
            val edit = prefs.edit().remove(KEY_SERVER).remove(KEY_STREAM_KEY)
            if (connections.isEmpty()) edit.remove(KEY_CONNECTIONS)
            else edit.putString(KEY_CONNECTIONS, encrypt(entries.toString()))
            edit.commit()
        } catch (e: Exception) {
            if (!e.isKeystoreFailure()) throw e
            Log.w(TAG, "Unable to save connections", e)
            false
        }
    }

    /** Keystore operations can also fail with [ProviderException] on some devices, and with [IOException] on load. */
    private fun Exception.isKeystoreFailure() =
        this is GeneralSecurityException || this is ProviderException || this is IOException

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(byteArrayOf(iv.size.toByte()) + iv + sealed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        require(bytes.isNotEmpty()) { "Empty ciphertext" }
        val ivLength = bytes[0].toInt()
        require(ivLength in 1 until bytes.size) { "Bad IV length" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            existingKey() ?: throw GeneralSecurityException("No Keystore key"),
            GCMParameterSpec(TAG_BITS, bytes, 1, ivLength),
        )
        return String(cipher.doFinal(bytes, 1 + ivLength, bytes.size - 1 - ivLength), Charsets.UTF_8)
    }

    private fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as SecretKey?
    }

    private fun secretKey(): SecretKey = existingKey() ?: KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        .apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }
        .generateKey()

    private companion object {
        const val TAG = "DestinationStore"
        const val PREFS = "stream_destination"
        const val KEY_CONNECTIONS = "connections_sealed"
        const val KEY_SERVER = "server"
        const val KEY_STREAM_KEY = "stream_key_sealed"
        const val KEY_ALIAS = "dev.mobs.stream_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}

package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.SessionToken
import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

private val TOKEN_KEY = stringPreferencesKey("session_token")
private val ASSOCIATED_DATA = "calorie-tracker-session".toByteArray(Charsets.UTF_8)
private const val KEYSET_NAME = "session_keyset"
private const val KEYSET_PREFS = "session_keyset_prefs"
private const val MASTER_KEY_URI = "android-keystore://calorie_tracker_session_key"

/**
 * The session token in DataStore Preferences, sealed with Tink AEAD (AES-256-GCM) under a key
 * that lives in the Android Keystore. `androidx.security:security-crypto` is deprecated and is not
 * used. If the keystore loses the key (a restore to a new phone), the stored token cannot be
 * opened, is dropped, and the person signs in again.
 */
class EncryptedSessionStore(
    context: Context,
) : SessionStore {
    private val appContext = context.applicationContext
    private val aead: Aead by lazy { createAead(appContext) }

    override suspend fun read(): SessionToken? =
        withContext(Dispatchers.IO) {
            val sealed = appContext.sessionDataStore.data.first()[TOKEN_KEY]
            val token = sealed?.let(::open)
            if (sealed != null && token == null) {
                appContext.sessionDataStore.edit { it.remove(TOKEN_KEY) }
            }
            token
        }

    override suspend fun write(token: SessionToken) {
        withContext(Dispatchers.IO) {
            val sealed = aead.encrypt(token.value.toByteArray(Charsets.UTF_8), ASSOCIATED_DATA)
            appContext.sessionDataStore.edit { it[TOKEN_KEY] = Base64.encodeToString(sealed, Base64.NO_WRAP) }
        }
    }

    override suspend fun clear() {
        withContext(Dispatchers.IO) {
            appContext.sessionDataStore.edit { it.remove(TOKEN_KEY) }
        }
    }

    private fun open(sealed: String): SessionToken? =
        try {
            val plain = aead.decrypt(Base64.decode(sealed, Base64.NO_WRAP), ASSOCIATED_DATA)
            SessionToken(String(plain, Charsets.UTF_8))
        } catch (ignored: GeneralSecurityException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        }
}

private fun createAead(context: Context): Aead {
    AeadConfig.register()
    val keyset =
        AndroidKeysetManager
            .Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
    return keyset.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
}

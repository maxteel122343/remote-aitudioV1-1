package com.example.data.supabase

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SessionKeyProvider {
    fun getOrCreateSecretKey(): SecretKey
    fun deleteKey() {}
}

class AndroidKeyStoreProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : SessionKeyProvider {

    override fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            return existing.secretKey
        }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun deleteKey() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "careerhub_supabase_session_v1"
    }
}

class SessionEncryptionException(message: String, cause: Throwable? = null) : SecurityException(message, cause)

/**
 * Armazenamento criptografado de sessao Supabase em DataStore usando AES-256-GCM
 * protegido por chave no Android Keystore.
 *
 * Nunca armazena nem faz fallback para tokens em texto simples.
 * Se existirem chaves legadas em texto simples, tenta migra-las apenas se a
 * criptografia funcionar e remove imediatamente as chaves antigas apos a gravacao.
 */
class EncryptedSessionStore(
    private val dataStore: DataStore<Preferences>,
    private val keyProvider: SessionKeyProvider = AndroidKeyStoreProvider()
) {
    private val mutex = Mutex()

    object LegacyKeys {
        val ACCESS_TOKEN = stringPreferencesKey("sb_access_token")
        val REFRESH_TOKEN = stringPreferencesKey("sb_refresh_token")
        val USER_ID = stringPreferencesKey("sb_user_id")
        val EMAIL = stringPreferencesKey("sb_email")
        val EXPIRES_AT = longPreferencesKey("sb_expires_at")
    }

    object EncryptedKeys {
        val SESSION_BLOB = stringPreferencesKey("sb_encrypted_session_v1")
        val SCHEMA_VERSION = intPreferencesKey("sb_session_schema_version")
    }

    val sessionFlow: Flow<SupabaseSession?> = dataStore.data.map { prefs ->
        val encryptedBlob = prefs[EncryptedKeys.SESSION_BLOB]
        if (encryptedBlob.isNullOrBlank()) {
            null
        } else {
            runCatching { decryptSession(encryptedBlob) }.getOrNull()
        }
    }

    suspend fun saveSession(session: SupabaseSession) {
        if (session.accessToken.isBlank() || session.userId.isBlank()) {
            throw SessionEncryptionException("Sessao invalida: accessToken ou userId ausente.")
        }
        mutex.withLock {
            val sealed = try {
                encryptSession(session)
            } catch (t: Throwable) {
                throw SessionEncryptionException("Falha ao criptografar sessao com Android Keystore.", t)
            }
            dataStore.edit { prefs ->
                prefs[EncryptedKeys.SESSION_BLOB] = sealed
                prefs[EncryptedKeys.SCHEMA_VERSION] = CURRENT_SCHEMA_VERSION
                removeLegacyKeys(prefs)
            }
        }
    }

    /**
     * Migra sessao legada em texto simples apenas se a criptografia com Keystore
     * tiver sucesso, removendo os valores legados em seguida. Nunca retorna nem
     * faz fallback para texto simples em caso de falha.
     */
    suspend fun migrateLegacyPlaintextIfPresent(): Boolean = mutex.withLock {
        val prefs = dataStore.data.first()
        val hasLegacy = hasAnyLegacyKey(prefs)
        if (!hasLegacy) return@withLock false

        val alreadyEncrypted = !prefs[EncryptedKeys.SESSION_BLOB].isNullOrBlank()
        if (alreadyEncrypted) {
            dataStore.edit { removeLegacyKeys(it) }
            return@withLock true
        }

        val legacyToken = prefs[LegacyKeys.ACCESS_TOKEN].orEmpty()
        val legacyUid = prefs[LegacyKeys.USER_ID].orEmpty()
        if (legacyToken.isBlank() || legacyUid.isBlank()) {
            dataStore.edit { removeLegacyKeys(it) }
            return@withLock false
        }

        val legacySession = SupabaseSession(
            accessToken = legacyToken,
            refreshToken = prefs[LegacyKeys.REFRESH_TOKEN].orEmpty(),
            userId = legacyUid,
            email = prefs[LegacyKeys.EMAIL].orEmpty(),
            expiresAtEpochSec = prefs[LegacyKeys.EXPIRES_AT] ?: 0L
        )

        val sealed = try {
            encryptSession(legacySession)
        } catch (t: Throwable) {
            throw SessionEncryptionException(
                "Nao foi possivel migrar tokens antigos com seguranca via Android Keystore.",
                t
            )
        }

        dataStore.edit { mutablePrefs ->
            mutablePrefs[EncryptedKeys.SESSION_BLOB] = sealed
            mutablePrefs[EncryptedKeys.SCHEMA_VERSION] = CURRENT_SCHEMA_VERSION
            removeLegacyKeys(mutablePrefs)
        }
        true
    }

    suspend fun readSession(): SupabaseSession? {
        migrateLegacyPlaintextIfPresent()
        val blob = dataStore.data.first()[EncryptedKeys.SESSION_BLOB].orEmpty()
        if (blob.isBlank()) return null
        return try {
            decryptSession(blob)
        } catch (_: Throwable) {
            // Blob corrompido ou chave invalidada: apaga sessao corrompida sem fallback inseguro
            clear()
            null
        }
    }

    suspend fun clear() {
        mutex.withLock {
            dataStore.edit { prefs ->
                prefs.remove(EncryptedKeys.SESSION_BLOB)
                prefs.remove(EncryptedKeys.SCHEMA_VERSION)
                removeLegacyKeys(prefs)
            }
            keyProvider.deleteKey()
        }
    }

    private fun hasAnyLegacyKey(prefs: Preferences): Boolean =
        prefs.contains(LegacyKeys.ACCESS_TOKEN) ||
            prefs.contains(LegacyKeys.REFRESH_TOKEN) ||
            prefs.contains(LegacyKeys.USER_ID) ||
            prefs.contains(LegacyKeys.EMAIL) ||
            prefs.contains(LegacyKeys.EXPIRES_AT)

    private fun removeLegacyKeys(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(LegacyKeys.ACCESS_TOKEN)
        prefs.remove(LegacyKeys.REFRESH_TOKEN)
        prefs.remove(LegacyKeys.USER_ID)
        prefs.remove(LegacyKeys.EMAIL)
        prefs.remove(LegacyKeys.EXPIRES_AT)
    }

    private fun encryptSession(session: SupabaseSession): String {
        val secretKey = keyProvider.getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val jsonBytes = JSONObject().apply {
            put("accessToken", session.accessToken)
            put("refreshToken", session.refreshToken)
            put("userId", session.userId)
            put("email", session.email)
            put("expiresAtEpochSec", session.expiresAtEpochSec)
        }.toString().toByteArray(Charsets.UTF_8)
        val cipherBytes = cipher.doFinal(jsonBytes)
        val iv = cipher.iv ?: throw SessionEncryptionException("IV ausente na cifra AES-GCM.")
        val encoder = Base64.getEncoder()
        return "${encoder.encodeToString(iv)}:${encoder.encodeToString(cipherBytes)}"
    }

    private fun decryptSession(encodedBlob: String): SupabaseSession {
        val parts = encodedBlob.split(':', limit = 2)
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw SessionEncryptionException("Formato invalido de sessao criptografada.")
        }
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(parts[0])
        val cipherBytes = decoder.decode(parts[1])
        val secretKey = keyProvider.getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plainText = String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        val obj = JSONObject(plainText)
        val token = obj.getString("accessToken")
        val uid = obj.getString("userId")
        if (token.isBlank() || uid.isBlank()) {
            throw SessionEncryptionException("Sessao descriptografada incompleta.")
        }
        return SupabaseSession(
            accessToken = token,
            refreshToken = obj.optString("refreshToken"),
            userId = uid,
            email = obj.optString("email"),
            expiresAtEpochSec = obj.optLong("expiresAtEpochSec", 0L)
        )
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val CURRENT_SCHEMA_VERSION = 1
    }
}

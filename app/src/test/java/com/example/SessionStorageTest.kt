package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.data.supabase.EncryptedSessionStore
import com.example.data.supabase.SessionEncryptionException
import com.example.data.supabase.SessionKeyProvider
import com.example.data.supabase.SupabaseClient
import com.example.data.supabase.SupabaseSession
import com.example.data.supabase.authDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionStorageTest {

    private class InMemoryAesKeyProvider : SessionKeyProvider {
        private var key: SecretKey? = generate()

        override fun getOrCreateSecretKey(): SecretKey =
            key ?: generate().also { key = it }

        override fun deleteKey() {
            key = null
        }

        private fun generate(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }

    private class FailingKeyProvider : SessionKeyProvider {
        override fun getOrCreateSecretKey(): SecretKey {
            throw IllegalStateException("Keystore unavailable")
        }
    }

    private fun createTempDataStore(name: String): Pair<File, androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.filesDir, "datastore/$name-${System.nanoTime()}.preferences_pb")
        file.parentFile?.mkdirs()
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        return file to ds
    }

    @Test
    fun `persists encrypted session without storing plaintext tokens and reads it back`() = runTest {
        val (file, dataStore) = createTempDataStore("encrypted_persist")
        val store = EncryptedSessionStore(dataStore, InMemoryAesKeyProvider())
        val session = SupabaseSession(
            accessToken = "jwt.secret.access.token.value",
            refreshToken = "secret-refresh-token-value",
            userId = "user-abc-123",
            email = "candidate@careerhub.test",
            expiresAtEpochSec = 1_999_999_999L
        )

        store.saveSession(session)

        val rawBytesText = file.readText(Charsets.ISO_8859_1)
        assertFalse(rawBytesText.contains("jwt.secret.access.token.value"))
        assertFalse(rawBytesText.contains("secret-refresh-token-value"))

        val prefs = dataStore.data.first()
        assertFalse(prefs.contains(EncryptedSessionStore.LegacyKeys.ACCESS_TOKEN))
        assertFalse(prefs.contains(EncryptedSessionStore.LegacyKeys.REFRESH_TOKEN))
        assertTrue(prefs.contains(EncryptedSessionStore.EncryptedKeys.SESSION_BLOB))

        val loaded = store.readSession()
        assertNotNull(loaded)
        assertEquals(session, loaded)
        assertEquals(session, store.sessionFlow.first())
    }

    @Test
    fun `clear removes encrypted tokens and legacy keys on logout`() = runTest {
        val (_, dataStore) = createTempDataStore("encrypted_logout")
        val store = EncryptedSessionStore(dataStore, InMemoryAesKeyProvider())
        store.saveSession(
            SupabaseSession(
                accessToken = "jwt.logout.token",
                refreshToken = "refresh.logout.token",
                userId = "user-logout",
                email = "out@careerhub.test",
                expiresAtEpochSec = 1_999_999_999L
            )
        )
        assertNotNull(store.readSession())

        store.clear()

        assertNull(store.readSession())
        assertNull(store.sessionFlow.first())
        val prefs = dataStore.data.first()
        assertFalse(prefs.contains(EncryptedSessionStore.EncryptedKeys.SESSION_BLOB))
        assertFalse(prefs.contains(EncryptedSessionStore.LegacyKeys.ACCESS_TOKEN))
        assertFalse(prefs.contains(EncryptedSessionStore.LegacyKeys.REFRESH_TOKEN))
    }

    @Test
    fun `migrates legacy plaintext session securely and removes plaintext keys`() = runTest {
        val (_, dataStore) = createTempDataStore("legacy_migrate")
        dataStore.edit { prefs ->
            prefs[EncryptedSessionStore.LegacyKeys.ACCESS_TOKEN] = "legacy-plaintext-jwt-token"
            prefs[EncryptedSessionStore.LegacyKeys.REFRESH_TOKEN] = "legacy-plaintext-refresh-token"
            prefs[EncryptedSessionStore.LegacyKeys.USER_ID] = "legacy-user-42"
            prefs[EncryptedSessionStore.LegacyKeys.EMAIL] = "legacy@careerhub.test"
            prefs[EncryptedSessionStore.LegacyKeys.EXPIRES_AT] = 1_999_000_000L
        }

        val store = EncryptedSessionStore(dataStore, InMemoryAesKeyProvider())
        val migrated = store.migrateLegacyPlaintextIfPresent()
        assertTrue(migrated)

        val prefsAfter = dataStore.data.first()
        assertFalse(prefsAfter.contains(EncryptedSessionStore.LegacyKeys.ACCESS_TOKEN))
        assertFalse(prefsAfter.contains(EncryptedSessionStore.LegacyKeys.REFRESH_TOKEN))
        assertFalse(prefsAfter.contains(EncryptedSessionStore.LegacyKeys.USER_ID))
        assertTrue(prefsAfter.contains(EncryptedSessionStore.EncryptedKeys.SESSION_BLOB))

        val loaded = store.readSession()
        assertNotNull(loaded)
        assertEquals("legacy-plaintext-jwt-token", loaded?.accessToken)
        assertEquals("legacy-plaintext-refresh-token", loaded?.refreshToken)
        assertEquals("legacy-user-42", loaded?.userId)
    }

    @Test
    fun `refuses silent plaintext fallback when Keystore encryption fails`() = runTest {
        val (_, dataStore) = createTempDataStore("no_plaintext_fallback")
        dataStore.edit { prefs ->
            prefs[EncryptedSessionStore.LegacyKeys.ACCESS_TOKEN] = "legacy-plaintext-jwt-token"
            prefs[EncryptedSessionStore.LegacyKeys.REFRESH_TOKEN] = "legacy-plaintext-refresh-token"
            prefs[EncryptedSessionStore.LegacyKeys.USER_ID] = "legacy-user-42"
        }

        val failingStore = EncryptedSessionStore(dataStore, FailingKeyProvider())

        // sessionFlow must never expose plaintext legacy keys
        assertNull(failingStore.sessionFlow.first())

        // readSession / migration must fail explicitly rather than falling back to plaintext
        var failed = false
        try {
            failingStore.readSession()
        } catch (e: SessionEncryptionException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `supabase client signOut wipes encrypted session store`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyProvider = InMemoryAesKeyProvider()
        val store = EncryptedSessionStore(context.authDataStore, keyProvider)
        store.saveSession(
            SupabaseSession(
                accessToken = "client.jwt.token",
                refreshToken = "client.refresh.token",
                userId = "user-client-1",
                email = "client@careerhub.test",
                expiresAtEpochSec = 1_999_999_999L
            )
        )
        val client = SupabaseClient(
            context = context,
            supabaseUrl = "",
            supabaseAnonKey = "",
            keyProvider = keyProvider
        )
        assertNotNull(client.currentSession())

        client.signOut()

        assertNull(client.currentSession())
        assertNull(client.currentAccessToken())
    }
}

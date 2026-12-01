package com.audiotv.smb

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.smbConfigDataStore: DataStore<Preferences> by preferencesDataStore(name = "audiotv_smb_prefs")

class SmbConfigRepository(private val context: Context) {

    private object Keys {
        val HOST = stringPreferencesKey("smb_host")
        val PORT = intPreferencesKey("smb_port")
        val SHARE_NAME = stringPreferencesKey("smb_share_name")
        val BASE_PATH = stringPreferencesKey("smb_base_path")
        val DOMAIN = stringPreferencesKey("smb_domain")
        val IS_GUEST = booleanPreferencesKey("smb_is_guest")
        val SAVE_CREDENTIALS = booleanPreferencesKey("smb_save_credentials")
        val USERNAME_ENC = stringPreferencesKey("smb_username_enc")
        val PASSWORD_ENC = stringPreferencesKey("smb_password_enc")
        val LAST_SYNC_MS = longPreferencesKey("last_sync_ms")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    }

    // Holds credentials in memory only when the user opts out of saving them to disk.
    private val ephemeralCredentials = MutableStateFlow<Pair<String, String>?>(null)

    val configFlow: Flow<SmbShareConfig> = combine(
        context.smbConfigDataStore.data,
        ephemeralCredentials
    ) { prefs, ephemeral ->
        val saveCreds = prefs[Keys.SAVE_CREDENTIALS] ?: true
        val username = if (saveCreds) {
            CredentialCrypto.decrypt(prefs[Keys.USERNAME_ENC].orEmpty())
        } else {
            ephemeral?.first.orEmpty()
        }
        val password = if (saveCreds) {
            CredentialCrypto.decrypt(prefs[Keys.PASSWORD_ENC].orEmpty())
        } else {
            ephemeral?.second.orEmpty()
        }

        SmbShareConfig(
            host = prefs[Keys.HOST].orEmpty(),
            port = prefs[Keys.PORT] ?: 445,
            shareName = prefs[Keys.SHARE_NAME].orEmpty(),
            basePath = prefs[Keys.BASE_PATH].orEmpty(),
            username = username,
            password = password,
            domain = prefs[Keys.DOMAIN].orEmpty(),
            isGuest = prefs[Keys.IS_GUEST] ?: false,
            saveCredentials = saveCreds,
        )
    }

    val lastSyncTimeMsFlow: Flow<Long> = context.smbConfigDataStore.data.map {
        it[Keys.LAST_SYNC_MS] ?: 0L
    }

    val keepScreenOnFlow: Flow<Boolean> = context.smbConfigDataStore.data.map {
        it[Keys.KEEP_SCREEN_ON] ?: true
    }

    suspend fun getCurrentConfig(): SmbShareConfig = configFlow.first()

    suspend fun saveConfig(config: SmbShareConfig) {
        if (config.saveCredentials) {
            ephemeralCredentials.value = null
        } else {
            ephemeralCredentials.value = config.username to config.password
        }

        context.smbConfigDataStore.edit { prefs ->
            prefs[Keys.HOST] = config.host.trim()
            prefs[Keys.PORT] = config.port
            prefs[Keys.SHARE_NAME] = config.shareName.trim().trim('/', '\\')
            prefs[Keys.BASE_PATH] = config.basePath.trim().trim('/', '\\')
            prefs[Keys.DOMAIN] = config.domain.trim()
            prefs[Keys.IS_GUEST] = config.isGuest
            prefs[Keys.SAVE_CREDENTIALS] = config.saveCredentials

            if (config.saveCredentials && !config.isGuest) {
                prefs[Keys.USERNAME_ENC] = CredentialCrypto.encrypt(config.username)
                prefs[Keys.PASSWORD_ENC] = CredentialCrypto.encrypt(config.password)
            } else {
                prefs.remove(Keys.USERNAME_ENC)
                prefs.remove(Keys.PASSWORD_ENC)
            }
        }
    }

    suspend fun clearConfig() {
        ephemeralCredentials.value = null
        context.smbConfigDataStore.edit { it.clear() }
    }

    suspend fun updateLastSyncTime(timestampMs: Long) {
        context.smbConfigDataStore.edit { it[Keys.LAST_SYNC_MS] = timestampMs }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.smbConfigDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }
}

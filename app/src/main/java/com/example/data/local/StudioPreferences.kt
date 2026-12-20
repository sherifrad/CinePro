package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.SecureTokenCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "cinereel_prefs")

data class StudioSettings(
    val autoBackupEnabled: Boolean = true,
    val wifiOnlyBackup: Boolean = true,
    val gridOverlayEnabled: Boolean = true,
    val horizonLevelerEnabled: Boolean = true,
    val rawDngEnabled: Boolean = true,
    val highResPhotoEnabled: Boolean = false,
    val driveAccountEmail: String? = null,
    val driveAccessToken: String? = null,
    val driveRootFolderId: String? = null
) {
    val isDriveConnected: Boolean get() = !driveAccessToken.isNullOrBlank()
}

class StudioPreferences(private val context: Context) {
    private object Keys {
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup_enabled")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_backup")
        val GRID_OVERLAY = booleanPreferencesKey("grid_overlay_enabled")
        val HORIZON_LEVELER = booleanPreferencesKey("horizon_leveler_enabled")
        val RAW_DNG = booleanPreferencesKey("raw_dng_enabled")
        val HIGH_RES_PHOTO = booleanPreferencesKey("high_res_photo_enabled")
        val DRIVE_EMAIL = stringPreferencesKey("drive_account_email")
        val DRIVE_TOKEN_ENC = stringPreferencesKey("drive_access_token_enc")
        val DRIVE_TOKEN_LEGACY = stringPreferencesKey("drive_access_token")
        val DRIVE_ROOT_FOLDER = stringPreferencesKey("drive_root_folder_id")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        val decryptedToken = SecureTokenCipher.decrypt(prefs[Keys.DRIVE_TOKEN_ENC])
        StudioSettings(
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP] ?: true,
            wifiOnlyBackup = prefs[Keys.WIFI_ONLY] ?: true,
            gridOverlayEnabled = prefs[Keys.GRID_OVERLAY] ?: true,
            horizonLevelerEnabled = prefs[Keys.HORIZON_LEVELER] ?: true,
            rawDngEnabled = prefs[Keys.RAW_DNG] ?: true,
            highResPhotoEnabled = prefs[Keys.HIGH_RES_PHOTO] ?: false,
            driveAccountEmail = prefs[Keys.DRIVE_EMAIL],
            driveAccessToken = decryptedToken,
            driveRootFolderId = prefs[Keys.DRIVE_ROOT_FOLDER]
        )
    }

    suspend fun setAutoBackup(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.AUTO_BACKUP] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setGridOverlay(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.GRID_OVERLAY] = enabled }
    }

    suspend fun setHorizonLeveler(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.HORIZON_LEVELER] = enabled }
    }

    suspend fun setRawDng(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.RAW_DNG] = enabled }
    }

    suspend fun setHighResPhoto(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.HIGH_RES_PHOTO] = enabled }
    }

    suspend fun toggleHighResPhoto(): Boolean {
        var updated = false
        context.studioDataStore.edit { prefs ->
            updated = !(prefs[Keys.HIGH_RES_PHOTO] ?: false)
            prefs[Keys.HIGH_RES_PHOTO] = updated
        }
        return updated
    }

    suspend fun saveDriveAuth(email: String?, accessToken: String?) {
        val encrypted = accessToken?.takeIf { it.isNotBlank() }?.let { SecureTokenCipher.encrypt(it) }
        context.studioDataStore.edit { prefs ->
            prefs.remove(Keys.DRIVE_TOKEN_LEGACY)
            if (email != null) prefs[Keys.DRIVE_EMAIL] = email else prefs.remove(Keys.DRIVE_EMAIL)
            if (encrypted != null) prefs[Keys.DRIVE_TOKEN_ENC] = encrypted else prefs.remove(Keys.DRIVE_TOKEN_ENC)
        }
    }

    suspend fun saveDriveRootFolderId(folderId: String) {
        context.studioDataStore.edit { it[Keys.DRIVE_ROOT_FOLDER] = folderId }
    }

    suspend fun disconnectDrive() {
        context.studioDataStore.edit { prefs ->
            prefs.remove(Keys.DRIVE_EMAIL)
            prefs.remove(Keys.DRIVE_TOKEN_ENC)
            prefs.remove(Keys.DRIVE_TOKEN_LEGACY)
            prefs.remove(Keys.DRIVE_ROOT_FOLDER)
        }
    }
}

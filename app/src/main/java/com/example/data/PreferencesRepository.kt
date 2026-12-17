package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "modforge_prefs")

data class UserPreferences(
    val darkThemeEnabled: Boolean = true,
    val signerCommonName: String = "ModForge Studio",
    val signerOrganization: String = "ModForge Local Keystore"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SIGNER_CN = stringPreferencesKey("signer_cn")
        val SIGNER_ORG = stringPreferencesKey("signer_org")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            signerCommonName = prefs[Keys.SIGNER_CN] ?: "ModForge Studio",
            signerOrganization = prefs[Keys.SIGNER_ORG] ?: "ModForge Local Keystore"
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun updateSignerIdentity(commonName: String, organization: String) {
        context.dataStore.edit {
            it[Keys.SIGNER_CN] = commonName.ifBlank { "ModForge Studio" }
            it[Keys.SIGNER_ORG] = organization.ifBlank { "ModForge Local Keystore" }
        }
    }
}

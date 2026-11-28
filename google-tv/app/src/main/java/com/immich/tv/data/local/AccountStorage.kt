package com.immich.tv.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.immich.tv.domain.model.AccountProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AccountStorage(context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val prefs: SharedPreferences = createSecurePrefs(context)

    private val _accounts = MutableStateFlow(loadAccounts())
    val accounts: StateFlow<List<AccountProfile>> = _accounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow(prefs.getString(KEY_ACTIVE_ACCOUNT, null))
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    private val _defaultVideoLoop = MutableStateFlow(prefs.getBoolean(KEY_DEFAULT_VIDEO_LOOP, true))
    val defaultVideoLoop: StateFlow<Boolean> = _defaultVideoLoop.asStateFlow()

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback for Android TV devices with restricted keystore implementations
            context.getSharedPreferences(PREFS_FALLBACK_NAME, Context.MODE_PRIVATE)
        }
    }

    private fun loadAccounts(): List<AccountProfile> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AccountProfile>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAccount(account: AccountProfile) {
        val updated = _accounts.value.filterNot { it.id == account.id } + account
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(updated)).apply()
        _accounts.value = updated
        setActiveAccount(account.id)
    }

    fun updateAccount(account: AccountProfile) {
        val updated = _accounts.value.map { if (it.id == account.id) account else it }
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(updated)).apply()
        _accounts.value = updated
    }

    fun removeAccount(accountId: String) {
        val updated = _accounts.value.filterNot { it.id == accountId }
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(updated)).apply()
        _accounts.value = updated
        if (_activeAccountId.value == accountId) {
            setActiveAccount(updated.firstOrNull()?.id)
        }
    }

    fun setActiveAccount(accountId: String?) {
        prefs.edit().putString(KEY_ACTIVE_ACCOUNT, accountId).apply()
        _activeAccountId.value = accountId
    }

    fun setDefaultVideoLoop(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEFAULT_VIDEO_LOOP, enabled).apply()
        _defaultVideoLoop.value = enabled
    }

    companion object {
        private const val PREFS_NAME = "immich_tv_secure_accounts"
        private const val PREFS_FALLBACK_NAME = "immich_tv_accounts_fallback"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ACTIVE_ACCOUNT = "active_account_id"
        private const val KEY_DEFAULT_VIDEO_LOOP = "default_video_loop"
    }
}

package com.immich.tv.data.repository

import com.immich.tv.data.local.AccountStorage
import com.immich.tv.data.local.PinHasher
import com.immich.tv.data.remote.ImmichClientFactory
import com.immich.tv.data.remote.dto.LoginRequest
import com.immich.tv.domain.model.AccountProfile
import com.immich.tv.domain.model.AuthType
import com.immich.tv.domain.model.GridSizePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import java.util.UUID

class AccountRepository(
    private val storage: AccountStorage,
    private val clientFactory: ImmichClientFactory
) {
    val accounts: StateFlow<List<AccountProfile>> = storage.accounts
    val defaultVideoLoop: StateFlow<Boolean> = storage.defaultVideoLoop
    val defaultShuffle: StateFlow<Boolean> = storage.defaultShuffle
    val gridSizePreset: StateFlow<GridSizePreset> = storage.gridSizePreset
    val lightMode: StateFlow<Boolean> = storage.lightMode
    val autoLockEnabled: StateFlow<Boolean> = storage.autoLockEnabled

    val activeAccount: Flow<AccountProfile?> = combine(
        storage.accounts,
        storage.activeAccountId
    ) { list, activeId ->
        list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
    }

    fun getActiveAccountSnapshot(): AccountProfile? {
        val activeId = storage.activeAccountId.value
        return storage.accounts.value.firstOrNull { it.id == activeId }
            ?: storage.accounts.value.firstOrNull()
    }

    fun getKnownServerUrls(): List<String> {
        return storage.accounts.value
            .map { it.normalizedBaseUrl }
            .filter { it.isNotBlank() }
            .distinct()
    }

    suspend fun addAccountWithPassword(
        serverUrl: String,
        email: String,
        password: String,
        customLabel: String? = null,
        pin: String? = null,
        isHidden: Boolean = false
    ): Result<AccountProfile> = runCatching {
        val cleanPin = pin?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPin != null && !PinHasher.isValidPinFormat(cleanPin)) {
            error("El PIN debe ser de 4 dígitos numéricos.")
        }
        val normalizedUrl = normalizeServerUrl(serverUrl)
        val api = clientFactory.createApi(normalizedUrl)
        val response = api.login(LoginRequest(email = email.trim(), password = password))
        val salt = cleanPin?.let { PinHasher.generateSalt() }
        val hash = if (cleanPin != null && salt != null) PinHasher.hashPin(cleanPin, salt) else null

        val account = AccountProfile(
            id = UUID.randomUUID().toString(),
            displayName = customLabel?.takeIf { it.isNotBlank() }
                ?: response.name.takeIf { it.isNotBlank() }
                ?: email.substringBefore("@"),
            email = response.userEmail.ifBlank { email.trim() },
            serverUrl = normalizedUrl,
            authType = AuthType.ACCESS_TOKEN,
            credential = response.accessToken,
            accentColorHex = pickAccentColor(storage.accounts.value.size),
            pinHash = hash,
            pinSalt = salt,
            isHidden = isHidden,
            videoLoopEnabled = storage.defaultVideoLoop.value,
            shuffleEnabled = storage.defaultShuffle.value,
            gridSizeOrdinal = storage.gridSizePreset.value.ordinal,
            lightModeEnabled = storage.lightMode.value
        )
        storage.saveAccount(account)
        account
    }

    suspend fun addAccountWithApiKey(
        serverUrl: String,
        apiKey: String,
        customLabel: String? = null,
        pin: String? = null,
        isHidden: Boolean = false
    ): Result<AccountProfile> = runCatching {
        val cleanPin = pin?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPin != null && !PinHasher.isValidPinFormat(cleanPin)) {
            error("El PIN debe ser de 4 dígitos numéricos.")
        }
        val normalizedUrl = normalizeServerUrl(serverUrl)
        val api = clientFactory.createApi(normalizedUrl)
        val me = api.getMeWithApiKey(apiKey.trim())
        val salt = cleanPin?.let { PinHasher.generateSalt() }
        val hash = if (cleanPin != null && salt != null) PinHasher.hashPin(cleanPin, salt) else null

        val account = AccountProfile(
            id = UUID.randomUUID().toString(),
            displayName = customLabel?.takeIf { it.isNotBlank() }
                ?: me.name.takeIf { it.isNotBlank() }
                ?: me.email.substringBefore("@").ifBlank { "Usuario Immich" },
            email = me.email,
            serverUrl = normalizedUrl,
            authType = AuthType.API_KEY,
            credential = apiKey.trim(),
            accentColorHex = pickAccentColor(storage.accounts.value.size),
            pinHash = hash,
            pinSalt = salt,
            isHidden = isHidden,
            videoLoopEnabled = storage.defaultVideoLoop.value,
            shuffleEnabled = storage.defaultShuffle.value,
            gridSizeOrdinal = storage.gridSizePreset.value.ordinal,
            lightModeEnabled = storage.lightMode.value
        )
        storage.saveAccount(account)
        account
    }

    fun setAccountHidden(accountId: String, hidden: Boolean) {
        val existing = storage.accounts.value.firstOrNull { it.id == accountId } ?: return
        storage.updateAccount(existing.copy(isHidden = hidden))
    }

    fun setAccountPin(accountId: String, pin: String?) {
        val existing = storage.accounts.value.firstOrNull { it.id == accountId } ?: return
        val cleanPin = pin?.trim()?.takeIf { it.isNotEmpty() }
        val updated = if (cleanPin == null) {
            existing.copy(pinHash = null, pinSalt = null)
        } else {
            if (!PinHasher.isValidPinFormat(cleanPin)) return
            val salt = PinHasher.generateSalt()
            val hash = PinHasher.hashPin(cleanPin, salt)
            existing.copy(pinHash = hash, pinSalt = salt)
        }
        storage.updateAccount(updated)
    }

    fun verifyAccountPin(account: AccountProfile, pin: String): Boolean {
        if (!account.hasPin) return true
        return PinHasher.verifyPin(pin, account.pinSalt, account.pinHash)
    }

    fun switchAccount(accountId: String) {
        storage.setActiveAccount(accountId)
    }

    suspend fun logoutAndRemoveAccount(accountId: String) {
        val target = storage.accounts.value.firstOrNull { it.id == accountId }
        if (target != null && target.authType == AuthType.ACCESS_TOKEN) {
            runCatching {
                clientFactory.createApi(target.normalizedBaseUrl, target).logout()
            }
        }
        storage.removeAccount(accountId)
    }

    fun removeAccount(accountId: String) {
        storage.removeAccount(accountId)
    }

    fun setDefaultVideoLoop(enabled: Boolean) {
        storage.setDefaultVideoLoop(enabled)
    }

    fun setDefaultShuffle(enabled: Boolean) {
        storage.setDefaultShuffle(enabled)
    }

    fun cycleGridSizePreset() {
        storage.setGridSizePreset(storage.gridSizePreset.value.next())
    }

    fun setLightMode(enabled: Boolean) {
        storage.setLightMode(enabled)
    }

    fun setAutoLockEnabled(enabled: Boolean) {
        storage.setAutoLockEnabled(enabled)
    }

    private fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun pickAccentColor(index: Int): Long {
        val palette = listOf(
            0xFF4250AF,
            0xFF0EA5E9,
            0xFF10B981,
            0xFFF59E0B,
            0xFFE11D48,
            0xFF8B5CF6
        )
        return palette[index % palette.size]
    }
}

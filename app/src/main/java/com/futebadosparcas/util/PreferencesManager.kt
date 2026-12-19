package com.futebadosparcas.util

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Gerenciador de preferências do app com suporte a encriptação.
 * Dados sensíveis são armazenados em EncryptedSharedPreferences.
 * Dados não-sensíveis usam SharedPreferences padrão para performance.
 */
class PreferencesManager constructor(
    private val context: Context
) {
    // Master key para encriptação AES256
    private val masterKey: MasterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    // SharedPreferences encriptado para dados sensíveis
    private val encryptedPreferences: SharedPreferences by lazy {
        createEncryptedPreferences()
    }

    /**
     * Cria EncryptedSharedPreferences com recuperação automática de erros.
     * Se a chave estiver corrompida, tenta limpar e recriar.
     */
    private fun createEncryptedPreferences(): SharedPreferences {
        return try {
            EncryptedSharedPreferences.create(
                context,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            AppLogger.e("PreferencesManager", "Erro ao criar EncryptedSharedPreferences", e)
            
            // Tenta recuperar limpando as preferências corrompidas
            when {
                e is javax.crypto.AEADBadTagException || 
                e.cause is javax.crypto.AEADBadTagException -> {
                    AppLogger.w("PreferencesManager") { "Chave de criptografia corrompida, tentando recuperar..." }
                    recoverFromCorruptedEncryption()
                }
                else -> {
                    AppLogger.w("PreferencesManager") { "Fallback para SharedPreferences não-encriptado" }
                    context.getSharedPreferences(ENCRYPTED_PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }
    }

    /**
     * Recupera de erro de criptografia limpando dados corrompidos e recriando.
     */
    private fun recoverFromCorruptedEncryption(): SharedPreferences {
        try {
            // 1. Limpa o arquivo de preferências corrompido
            val prefsFile = context.getSharedPreferences(ENCRYPTED_PREFS_NAME, Context.MODE_PRIVATE)
            prefsFile.edit(commit = true) { clear() }
            
            // 2. Tenta recriar com nova chave
            return EncryptedSharedPreferences.create(
                context,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            ).also {
                AppLogger.i("PreferencesManager") { "EncryptedSharedPreferences recuperado com sucesso" }
            }
        } catch (e: Exception) {
            AppLogger.e("PreferencesManager", "Falha na recuperação, usando SharedPreferences padrão", e)
            return context.getSharedPreferences(ENCRYPTED_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    // SharedPreferences padrão para dados não-sensíveis (performance)
    private val sharedPreferences: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Cache do tema para evitar leituras repetidas de disco
    @Volatile
    private var cachedTheme: String? = null

    // Cache do formato de hora para evitar leituras repetidas de disco
    @Volatile
    private var cachedTimeFormat: String? = null

    fun setFirstLaunch(isFirst: Boolean) {
        sharedPreferences.edit { putBoolean(KEY_FIRST_LAUNCH, isFirst) }
    }

    fun isFirstLaunch(): Boolean {
        return sharedPreferences.getBoolean(KEY_FIRST_LAUNCH, true)
    }

    /**
     * Marca se o onboarding de permissões foi concluído
     */
    fun setPermissionOnboardingCompleted(completed: Boolean) {
        sharedPreferences.edit { putBoolean(KEY_PERMISSION_ONBOARDING_COMPLETED, completed) }
    }

    /**
     * Verifica se o onboarding de permissões foi concluído
     */
    fun isPermissionOnboardingCompleted(): Boolean {
        return sharedPreferences.getBoolean(KEY_PERMISSION_ONBOARDING_COMPLETED, false)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        sharedPreferences.edit { putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled) }
    }

    fun areNotificationsEnabled(): Boolean {
        return sharedPreferences.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
    }

    fun setPreferredFieldType(fieldType: String) {
        sharedPreferences.edit { putString(KEY_PREFERRED_FIELD_TYPE, fieldType) }
    }

    fun getPreferredFieldType(): String? {
        return sharedPreferences.getString(KEY_PREFERRED_FIELD_TYPE, null)
    }

    fun setThemePreference(theme: String) {
        cachedTheme = theme
        sharedPreferences.edit { putString(KEY_THEME_PREFERENCE, theme) }
    }

    /**
     * Retorna a preferência de tema com cache para evitar leituras de disco repetidas.
     * A primeira chamada lê do disco, as subsequentes usam cache.
     */
    fun getThemePreference(): String {
        return cachedTheme ?: run {
            val theme = sharedPreferences.getString(KEY_THEME_PREFERENCE, DEFAULT_THEME) ?: DEFAULT_THEME
            cachedTheme = theme
            theme
        }
    }

    /**
     * Define a preferencia de formato de hora.
     *
     * @param format Formato: "auto", "12h", ou "24h"
     */
    fun setTimeFormatPreference(format: String) {
        cachedTimeFormat = format
        sharedPreferences.edit { putString(KEY_TIME_FORMAT_PREFERENCE, format) }
    }

    /**
     * Retorna a preferencia de formato de hora com cache.
     *
     * @return "auto" (padrao), "12h", ou "24h"
     */
    fun getTimeFormatPreference(): String {
        return cachedTimeFormat ?: run {
            val format = sharedPreferences.getString(KEY_TIME_FORMAT_PREFERENCE, DEFAULT_TIME_FORMAT) ?: DEFAULT_TIME_FORMAT
            cachedTimeFormat = format
            format
        }
    }

    /**
     * Converte a preferencia de formato de hora para o enum do LocationTimeFormatter.
     */
    fun getTimeFormatPreferenceEnum(): LocationTimeFormatter.TimeFormatPreference {
        return when (getTimeFormatPreference()) {
            TIME_FORMAT_12H -> LocationTimeFormatter.TimeFormatPreference.FORMAT_12H
            TIME_FORMAT_24H -> LocationTimeFormatter.TimeFormatPreference.FORMAT_24H
            else -> LocationTimeFormatter.TimeFormatPreference.AUTO
        }
    }

    // Memory-only flags (reset on app restart) to ensure production data by default
    private var _isDevModeEnabled: Boolean = false
    private var _isMockModeEnabled: Boolean = false

    fun setMockModeEnabled(enabled: Boolean) {
        _isMockModeEnabled = enabled
    }

    /**
     * Verifica se o Modo Mock está ativado.
     * Resetado para false a cada reinicialização do app.
     */
    fun isMockModeEnabled(): Boolean {
        return _isMockModeEnabled
    }

    fun setDevModeEnabled(enabled: Boolean) {
        _isDevModeEnabled = enabled
    }

    fun isDevModeEnabled(): Boolean {
        return _isDevModeEnabled
    }
    
    /**
     * Salva o timestamp do último login bem-sucedido (encriptado)
     */
    fun setLastLoginTime(timestamp: Long = System.currentTimeMillis()) {
        encryptedPreferences.edit { putLong(KEY_LAST_LOGIN_TIME, timestamp) }
    }

    /**
     * Retorna o timestamp do último login
     * @return timestamp em milissegundos, ou 0 se nunca fez login
     */
    fun getLastLoginTime(): Long {
        return encryptedPreferences.getLong(KEY_LAST_LOGIN_TIME, 0L)
    }

    /**
     * Salva token FCM de forma segura (encriptado)
     */
    fun setFcmToken(token: String?) {
        if (token != null) {
            encryptedPreferences.edit { putString(KEY_FCM_TOKEN, token) }
        } else {
            encryptedPreferences.edit { remove(KEY_FCM_TOKEN) }
        }
    }

    /**
     * Retorna o token FCM salvo
     */
    fun getFcmToken(): String? {
        return encryptedPreferences.getString(KEY_FCM_TOKEN, null)
    }

    /**
     * Define se o bloqueio biométrico está habilitado para reentrada no app (armazenado de forma encriptada).
     */
    fun setBiometricLockEnabled(enabled: Boolean) {
        encryptedPreferences.edit { putBoolean(KEY_BIOMETRIC_LOCK_ENABLED, enabled) }
    }

    /**
     * Verifica se o bloqueio biométrico está habilitado pelo usuário.
     * Padrão `true` para preservar a proteção biométrica automática já existente no login.
     */
    fun isBiometricLockEnabled(): Boolean {
        return encryptedPreferences.getBoolean(KEY_BIOMETRIC_LOCK_ENABLED, true)
    }

    /**
     * Retorna acesso ao EncryptedSharedPreferences para uso interno.
     *
     * IMPORTANTE: Use com cuidado. Preferir metodos especificos desta classe
     * para operacoes comuns. Este metodo existe para permitir que outros
     * componentes (como LocationRateLimiter) armazenem dados de forma segura.
     *
     * @return SharedPreferences encriptado
     */
    fun getSecurePreferences(): SharedPreferences = encryptedPreferences

    fun clearAll() {
        cachedTheme = null
        cachedTimeFormat = null
        sharedPreferences.edit { clear() }
        encryptedPreferences.edit { clear() }
    }

    // ==================== LOCAIS FAVORITOS ====================

    /**
     * Salva os IDs dos locais favoritos do usuário.
     */
    fun setFavoriteLocations(locationIds: Set<String>) {
        sharedPreferences.edit { putStringSet(KEY_FAVORITE_LOCATIONS, locationIds) }
    }

    /**
     * Retorna os IDs dos locais favoritos do usuário.
     */
    fun getFavoriteLocations(): Set<String> {
        return sharedPreferences.getStringSet(KEY_FAVORITE_LOCATIONS, emptySet()) ?: emptySet()
    }

    // ==================== LOCAIS RECENTES ====================

    /**
     * Salva os IDs dos locais recentes (últimos selecionados).
     * Armazenados como string separada por vírgula para manter ordem.
     */
    fun setRecentLocationIds(locationIds: List<String>) {
        sharedPreferences.edit { putString(KEY_RECENT_LOCATIONS, locationIds.joinToString(",")) }
    }

    /**
     * Retorna os IDs dos locais recentes em ordem (mais recente primeiro).
     */
    fun getRecentLocationIds(): List<String> {
        val stored = sharedPreferences.getString(KEY_RECENT_LOCATIONS, null)
        return stored?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
    }

    // ==================== ULTIMA CIDADE DE QUADRAS ====================

    /**
     * Salva a ultima cidade escolhida no seletor de quadras (fallback quando nao ha
     * localizacao do aparelho nem cidade no perfil).
     */
    fun setLastVenueCity(city: String, state: String) {
        sharedPreferences.edit {
            putString(KEY_LAST_VENUE_CITY, city)
            putString(KEY_LAST_VENUE_STATE, state)
        }
    }

    /** Ultima cidade escolhida no seletor de quadras: (cidade, UF) ou null. */
    fun getLastVenueCity(): Pair<String, String>? {
        val city = sharedPreferences.getString(KEY_LAST_VENUE_CITY, null)?.takeIf { it.isNotBlank() } ?: return null
        val state = sharedPreferences.getString(KEY_LAST_VENUE_STATE, null).orEmpty()
        return city to state
    }

    companion object {
        private const val PREFS_NAME = "futeba_prefs"
        private const val ENCRYPTED_PREFS_NAME = "futeba_secure_prefs"
        private const val DEFAULT_THEME = "light"
        private const val DEFAULT_TIME_FORMAT = "auto"

        // Chaves para SharedPreferences padrão (dados não-sensíveis)
        private const val KEY_FIRST_LAUNCH = "first_launch"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_PREFERRED_FIELD_TYPE = "preferred_field_type"
        private const val KEY_THEME_PREFERENCE = "theme_preference"
        private const val KEY_TIME_FORMAT_PREFERENCE = "time_format_preference"
        private const val KEY_MOCK_MODE_ENABLED = "mock_mode_enabled"
        private const val KEY_DEV_MODE_ENABLED = "dev_mode_enabled"
        private const val KEY_PERMISSION_ONBOARDING_COMPLETED = "permission_onboarding_completed"
        private const val KEY_FAVORITE_LOCATIONS = "favorite_locations"
        private const val KEY_RECENT_LOCATIONS = "recent_locations"
        private const val KEY_LAST_VENUE_CITY = "last_venue_city"
        private const val KEY_LAST_VENUE_STATE = "last_venue_state"

        // Chaves para EncryptedSharedPreferences (dados sensíveis)
        private const val KEY_LAST_LOGIN_TIME = "last_login_time"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_BIOMETRIC_LOCK_ENABLED = "biometric_lock_enabled"

        // Valores validos para formato de hora
        const val TIME_FORMAT_AUTO = "auto"
        const val TIME_FORMAT_12H = "12h"
        const val TIME_FORMAT_24H = "24h"
    }
}

package com.pocketcode.app.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Non-secret settings. The API key lives in [SecureStore] only. */
class Prefs(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("pocketcode_settings", Context.MODE_PRIVATE)
    private val secure = SecureStore(context)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<ApiConfig> = _config

    private val _language = MutableStateFlow(
        runCatching { AppLanguage.valueOf(prefs.getString(K_LANG, AppLanguage.EN.code) ?: "en") }
            .getOrDefault(AppLanguage.EN)
    )
    val language: StateFlow<AppLanguage> = _language

    private val _theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString(K_THEME, ThemeMode.SYSTEM.name) ?: "SYSTEM") }
            .getOrDefault(ThemeMode.SYSTEM)
    )
    val theme: StateFlow<ThemeMode> = _theme

    private fun loadConfig(): ApiConfig {
        val mode = runCatching { ProviderMode.valueOf(prefs.getString(K_MODE, ProviderMode.ANTHROPIC.name) ?: "ANTHROPIC") }
            .getOrDefault(ProviderMode.ANTHROPIC)
        return ApiConfig(
            baseUrl = prefs.getString(K_BASE_URL, null) ?: if (mode == ProviderMode.OPENAI) ApiConfig.DEFAULT_OPENAI_URL else ApiConfig.DEFAULT_ANTHROPIC_URL,
            apiKey = secure.loadApiKey(),
            model = prefs.getString(K_MODEL, null) ?: ApiConfig.DEFAULT_MODEL,
            mode = mode,
        )
    }

    fun saveConfig(config: ApiConfig) {
        val normalized = config.copy(
            baseUrl = when (config.mode) {
                ProviderMode.ANTHROPIC -> ApiConfig.normalizeAnthropicBase(config.baseUrl)
                ProviderMode.OPENAI -> ApiConfig.normalizeOpenAiBase(config.baseUrl)
            },
            model = config.model.trim(),
        )
        secure.saveApiKey(normalized.apiKey.trim())
        prefs.edit()
            .putString(K_BASE_URL, normalized.baseUrl)
            .putString(K_MODEL, normalized.model)
            .putString(K_MODE, normalized.mode.name)
            .apply()
        _config.value = normalized
    }

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(K_LANG, lang.code).apply()
        _language.value = lang
    }

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString(K_THEME, mode.name).apply()
        _theme.value = mode
    }

    companion object {
        private const val K_BASE_URL = "base_url"
        private const val K_MODEL = "model"
        private const val K_MODE = "provider_mode"
        private const val K_LANG = "language"
        private const val K_THEME = "theme"
    }
}

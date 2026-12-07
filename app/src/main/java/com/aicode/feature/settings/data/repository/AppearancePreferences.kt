package com.aicode.feature.settings.data.repository

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.preferencesDataStoreFile
import com.aicode.core.datastore.preferencesCorruptionHandler
import com.aicode.core.theme.AccentColor
import com.aicode.core.theme.AppearanceOptions
import com.aicode.core.theme.PaletteStyle
import com.aicode.core.theme.UiStyle
import com.aicode.feature.terminal.data.repository.terminalDataStore
import kotlinx.coroutines.flow.first

internal val THEME_MODE_KEY = stringPreferencesKey("theme_mode")
internal val DARK_THEME_KEY = booleanPreferencesKey("dark_theme_enabled")
internal val THEME_PRESET_KEY = stringPreferencesKey("theme_preset_id")
internal val DYNAMIC_COLOR_KEY = booleanPreferencesKey("dynamic_color_enabled")
internal val BACKGROUND_IMAGE_KEY = stringPreferencesKey("background_image_path")
internal val PERSONAL_BACKGROUND_HIDDEN_KEY = booleanPreferencesKey("personal_background_hidden")
internal val BACKGROUND_ALPHA_KEY = floatPreferencesKey("background_alpha")
internal val TERMINAL_THEME_KEY = stringPreferencesKey("terminal_theme_id")
internal val THEME_PACK_SELECTION_KEY = stringPreferencesKey("theme_pack_selection")

/** 旧版「界面风格」键：只用于把 CLASSIC/MUSE 迁到新外观项，新代码不再写入。 */
internal val APP_STYLE_KEY = stringPreferencesKey("app_style")
internal val ACCENT_COLOR_KEY = stringPreferencesKey("appearance_accent_color")
internal val PALETTE_STYLE_KEY = stringPreferencesKey("appearance_palette_style")
internal val UI_STYLE_KEY = stringPreferencesKey("appearance_ui_style")
internal val PURE_BLACK_KEY = booleanPreferencesKey("appearance_pure_black")
internal val INTERFACE_SCALE_KEY = floatPreferencesKey("appearance_interface_scale")

private val APPEARANCE_MIGRATED_KEY = booleanPreferencesKey("appearance_migrated")

internal val Context.themeDataStore by preferencesDataStore(
    name = "theme_prefs",
    corruptionHandler = preferencesCorruptionHandler,
    produceMigrations = { listOf(AppearancePreferencesMigration(it)) }
)

internal val Context.legacyBackgroundDataStore by preferencesDataStore(
    name = "background_prefs",
    corruptionHandler = preferencesCorruptionHandler
)

private class AppearancePreferencesMigration(private val context: Context) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[APPEARANCE_MIGRATED_KEY] != true

    override suspend fun migrate(currentData: Preferences): Preferences {
        val background = if (context.preferencesDataStoreFile("background_prefs").isFile) {
            context.legacyBackgroundDataStore.data.first()
        } else emptyPreferences()
        val terminal = if (context.preferencesDataStoreFile("terminal_settings_prefs").isFile) {
            context.terminalDataStore.data.first()
        } else emptyPreferences()
        return currentData.toMutablePreferences().apply {
            (this[BACKGROUND_IMAGE_KEY] ?: background[BACKGROUND_IMAGE_KEY])?.let { this[BACKGROUND_IMAGE_KEY] = it }
            (this[BACKGROUND_ALPHA_KEY] ?: background[BACKGROUND_ALPHA_KEY])?.let { this[BACKGROUND_ALPHA_KEY] = it }
            (this[TERMINAL_THEME_KEY] ?: terminal[TERMINAL_THEME_KEY])?.let { this[TERMINAL_THEME_KEY] = it }
            this[APPEARANCE_MIGRATED_KEY] = true
        }
    }

    override suspend fun cleanUp() = Unit
}

internal fun MutablePreferences.resetAppearanceSourcePreferences() {
    remove(THEME_PACK_SELECTION_KEY)
    remove(THEME_PRESET_KEY)
    remove(DYNAMIC_COLOR_KEY)
    remove(TERMINAL_THEME_KEY)
    remove(BACKGROUND_ALPHA_KEY)
    this[PERSONAL_BACKGROUND_HIDDEN_KEY] = true
}

internal fun Preferences.appThemeMode(): AppThemeMode =
    AppThemeMode.fromPersisted(this[THEME_MODE_KEY])
        ?: this[DARK_THEME_KEY]?.let { if (it) AppThemeMode.DARK else AppThemeMode.LIGHT }
        ?: AppThemeMode.AUTO

internal fun Preferences.appAppearanceOptions() = AppearanceOptions(
    accent = AccentColor.fromId(this[ACCENT_COLOR_KEY]),
    paletteStyle = PaletteStyle.fromId(this[PALETTE_STYLE_KEY]),
    uiStyle = this[UI_STYLE_KEY]?.let(UiStyle::fromId)
        ?: if (this[APP_STYLE_KEY] == "MUSE") UiStyle.MIUIX else UiStyle.STANDARD,
    pureBlack = this[PURE_BLACK_KEY] == true,
    interfaceScale = AppearanceOptions.normalizeScale(this[INTERFACE_SCALE_KEY] ?: AppearanceOptions.DEFAULT_SCALE)
)

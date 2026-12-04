package com.aicode.feature.settings.data.repository

import com.aicode.R
import com.aicode.core.theme.ThemePackSlot
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aicode.core.datastore.preferencesCorruptionHandler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class AppThemeMode(val labelRes: Int) {
    AUTO(R.string.theme_auto),
    DARK(R.string.theme_dark),
    LIGHT(R.string.theme_light);

    companion object {
        fun fromPersisted(value: String?): AppThemeMode? = entries.firstOrNull { it.name == value }
    }
}

/** 持久化 App 外观主题。默认跟随系统，也兼容旧版深色开关。 */
@Singleton
class ThemeSettingsRepository @Inject constructor(
    private val themePacks: ThemePackRepository
) {
    val themeModeFlow: Flow<AppThemeMode> = themePacks.preferences.map { it.appThemeMode() }

    /** 配色主题 id，对应 `AppThemePreset.id`；未设置时为 null，由调用方回退默认。 */
    val themePresetIdFlow: Flow<String?> = themePacks.preferences.map { it[THEME_PRESET_KEY] }

    /** 是否启用系统莫奈取色。开启后配色主题的选择不再生效。 */
    val dynamicColorFlow: Flow<Boolean> =
        themePacks.preferences.map { it[DYNAMIC_COLOR_KEY] == true }

    suspend fun setThemeMode(mode: AppThemeMode) {
        themePacks.editAppearance { it[THEME_MODE_KEY] = mode.name }
    }

    suspend fun setThemePresetId(id: String) {
        themePacks.editAppearance {
            it[THEME_PRESET_KEY] = id
            it.remove(DYNAMIC_COLOR_KEY)
            themePacks.resetSelection(it, ThemePackSlot.APP)
        }
    }

    suspend fun setDynamicColorEnabled(enabled: Boolean) {
        themePacks.editAppearance { it[DYNAMIC_COLOR_KEY] = enabled }
    }

    /** 强调色（强色调）。 */
    val accentColorFlow: Flow<com.aicode.core.theme.AccentColor> =
        themePacks.preferences.map { com.aicode.core.theme.AccentColor.fromId(it[ACCENT_COLOR_KEY]) }

    /** 色彩风格。 */
    val paletteStyleFlow: Flow<com.aicode.core.theme.PaletteStyle> =
        themePacks.preferences.map { com.aicode.core.theme.PaletteStyle.fromId(it[PALETTE_STYLE_KEY]) }

    /**
     * 界面样式（标准 / Miuix）。
     * 旧版的 `app_style`（CLASSIC / MUSE）在这里做一次兼容映射，用户之前的选样不会丢。
     */
    val uiStyleFlow: Flow<com.aicode.core.theme.UiStyle> = themePacks.preferences.map { prefs ->
        prefs[UI_STYLE_KEY]?.let { com.aicode.core.theme.UiStyle.fromId(it) }
            ?: if (prefs[APP_STYLE_KEY] == "MUSE") com.aicode.core.theme.UiStyle.MIUIX
            else com.aicode.core.theme.UiStyle.STANDARD
    }

    /** 纯黑背景（仅深色模式生效）。 */
    val pureBlackFlow: Flow<Boolean> = themePacks.preferences.map { it[PURE_BLACK_KEY] == true }

    /** 界面缩放（0.85~1.15）。 */
    val interfaceScaleFlow: Flow<Float> = themePacks.preferences.map {
        com.aicode.core.theme.AppearanceOptions.normalizeScale(
            it[INTERFACE_SCALE_KEY] ?: com.aicode.core.theme.AppearanceOptions.DEFAULT_SCALE
        )
    }

    suspend fun setAccentColor(value: com.aicode.core.theme.AccentColor) {
        themePacks.editAppearance { it[ACCENT_COLOR_KEY] = value.id }
    }

    suspend fun setPaletteStyle(value: com.aicode.core.theme.PaletteStyle) {
        themePacks.editAppearance { it[PALETTE_STYLE_KEY] = value.id }
    }

    suspend fun setUiStyle(value: com.aicode.core.theme.UiStyle) {
        themePacks.editAppearance { it[UI_STYLE_KEY] = value.id }
    }

    suspend fun setPureBlack(enabled: Boolean) {
        themePacks.editAppearance { it[PURE_BLACK_KEY] = enabled }
    }

    suspend fun setInterfaceScale(value: Float) {
        themePacks.editAppearance {
            it[INTERFACE_SCALE_KEY] = com.aicode.core.theme.AppearanceOptions.normalizeScale(value)
        }
    }

    /** 备份快照：返回当前持久化的主题模式名（未设置时为 null，导入时回退默认）。 */
    suspend fun snapshot(): String? = themeModeFlow.first().name

    /** 从备份还原主题模式；null 时清除键回退默认。 */
    suspend fun restore(value: String?) {
        themePacks.editAppearance {
            if (value == null) it.remove(THEME_MODE_KEY) else it[THEME_MODE_KEY] = value
        }
    }

    /** 备份快照：当前配色主题 id。 */
    suspend fun presetSnapshot(): String? = themePresetIdFlow.first()

    /** 备份快照：莫奈取色开关。 */
    suspend fun dynamicColorSnapshot(): Boolean = dynamicColorFlow.first()

    /** 从备份还原配色主题与莫奈开关；id 为 null 时清除键回退默认。 */
    suspend fun restoreColors(presetId: String?, dynamicColor: Boolean) {
        themePacks.editAppearance {
            if (presetId == null) it.remove(THEME_PRESET_KEY) else it[THEME_PRESET_KEY] = presetId
            it[DYNAMIC_COLOR_KEY] = dynamicColor
            themePacks.resetSelection(it, ThemePackSlot.APP)
        }
    }

    /** 备份快照：外观（强调色、色彩风格、界面样式、纯黑、缩放）。 */
    suspend fun appearanceSnapshot(): com.aicode.feature.backup.domain.AppearanceSnapshot {
        val prefs = themePacks.preferences.first()
        return com.aicode.feature.backup.domain.AppearanceSnapshot(
            accent = com.aicode.core.theme.AccentColor.fromId(prefs[ACCENT_COLOR_KEY]).id,
            paletteStyle = com.aicode.core.theme.PaletteStyle.fromId(prefs[PALETTE_STYLE_KEY]).id,
            uiStyle = (prefs[UI_STYLE_KEY]?.let { com.aicode.core.theme.UiStyle.fromId(it) }
                ?: if (prefs[APP_STYLE_KEY] == "MUSE") com.aicode.core.theme.UiStyle.MIUIX
                else com.aicode.core.theme.UiStyle.STANDARD).id,
            pureBlack = prefs[PURE_BLACK_KEY] == true,
            interfaceScale = com.aicode.core.theme.AppearanceOptions.normalizeScale(
                prefs[INTERFACE_SCALE_KEY] ?: com.aicode.core.theme.AppearanceOptions.DEFAULT_SCALE
            )
        )
    }

    /** 从备份还原外观。 */
    suspend fun restoreAppearance(options: com.aicode.feature.backup.domain.AppearanceSnapshot) {
        themePacks.editAppearance {
            it[ACCENT_COLOR_KEY] = options.accent
            it[PALETTE_STYLE_KEY] = options.paletteStyle
            it[UI_STYLE_KEY] = options.uiStyle
            it[PURE_BLACK_KEY] = options.pureBlack
            it[INTERFACE_SCALE_KEY] = options.interfaceScale
        }
    }

    private companion object {
        /** 旧版「界面风格」键：只用于把 CLASSIC/MUSE 迁到新外观项，新代码不再写入。 */
        val APP_STYLE_KEY = stringPreferencesKey("app_style")
        val ACCENT_COLOR_KEY = stringPreferencesKey("appearance_accent_color")
        val PALETTE_STYLE_KEY = stringPreferencesKey("appearance_palette_style")
        val UI_STYLE_KEY = stringPreferencesKey("appearance_ui_style")
        val PURE_BLACK_KEY = booleanPreferencesKey("appearance_pure_black")
        val INTERFACE_SCALE_KEY = floatPreferencesKey("appearance_interface_scale")
    }
}

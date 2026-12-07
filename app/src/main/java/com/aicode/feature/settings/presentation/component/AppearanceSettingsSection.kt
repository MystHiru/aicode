package com.aicode.feature.settings.presentation.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.aicode.core.theme.AccentColor
import com.aicode.core.theme.PaletteStyle
import com.aicode.core.theme.UiStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aicode.R
import com.aicode.core.theme.AppThemePreset
import com.aicode.core.theme.Spacing
import com.aicode.core.theme.isDynamicColorSupported
import com.aicode.core.ui.AppSwitch
import com.aicode.core.ui.ContentWidth
import com.aicode.feature.settings.data.repository.AppThemeMode
import compose.icons.FeatherIcons
import compose.icons.feathericons.Check
import compose.icons.feathericons.Package

@Composable
internal fun AppearanceSettingsSection(
    themeMode: AppThemeMode,
    presetId: String?,
    appThemePackActive: Boolean,
    dynamicColorEnabled: Boolean,
    activePackCount: Int,
    onModeSelected: (AppThemeMode) -> Unit,
    onPresetSelected: (String) -> Unit,
    onDynamicColorChanged: (Boolean) -> Unit,
    onOpenThemePacks: () -> Unit,
    options: com.aicode.core.theme.AppearanceOptions,
    onAccentColorSelected: (com.aicode.core.theme.AccentColor) -> Unit,
    onPaletteStyleSelected: (com.aicode.core.theme.PaletteStyle) -> Unit,
    onUiStyleSelected: (com.aicode.core.theme.UiStyle) -> Unit,
    onPureBlackChanged: (Boolean) -> Unit,
    onInterfaceScaleChanged: (Float) -> Unit
) {
    val accentColor = options.accent
    val paletteStyle = options.paletteStyle
    val uiStyle = options.uiStyle
    val pureBlack = options.pureBlack
    val interfaceScale = options.interfaceScale
    val useDynamicColor = isDynamicColorSupported && dynamicColorEnabled
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val activePreset = AppThemePreset.findById(presetId)

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = ContentWidth.readable)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            SettingsGroupHeader(stringResource(R.string.theme_mode_section))
            SettingsGroup(modifier = Modifier.selectableGroup()) {
                AppThemeMode.entries.forEachIndexed { index, mode ->
                    if (index > 0) SettingsDivider()
                    val selected = mode == themeMode
                    SettingsRow(
                        title = stringResource(if (mode == AppThemeMode.AUTO) R.string.theme_follow_system else mode.labelRes),
                        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton) { onModeSelected(mode) },
                        trailing = { if (selected) SelectedAppearanceOption() }
                    )
                }
            }

            SettingsGroupHeader(stringResource(R.string.theme_preset_section))
            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.theme_dynamic_color),
                    subtitle = stringResource(
                        if (isDynamicColorSupported) R.string.theme_dynamic_color_desc
                        else R.string.theme_dynamic_color_unsupported
                    ),
                    trailing = {
                        AppSwitch(
                            checked = useDynamicColor,
                            onCheckedChange = onDynamicColorChanged,
                            enabled = isDynamicColorSupported
                        )
                    }
                )
            }
            SettingsGroup(modifier = Modifier.selectableGroup()) {
                AppThemePreset.ALL_PRESETS.forEachIndexed { index, preset ->
                    if (index > 0) SettingsDivider()
                    val (accent, background) = preset.previewColors(dark)
                    val selected = !useDynamicColor && !appThemePackActive && preset.id == activePreset.id
                    SettingsRow(
                        title = stringResource(preset.nameRes),
                        enabled = !useDynamicColor,
                        modifier = Modifier.selectable(
                            selected = selected,
                            enabled = !useDynamicColor,
                            role = Role.RadioButton
                        ) { onPresetSelected(preset.id) },
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .background(background, CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(Modifier.size(12.dp).background(accent, CircleShape))
                                }
                                Box(Modifier.size(20.dp)) {
                                    if (selected) SelectedAppearanceOption()
                                }
                            }
                        }
                    )
                }
            }

            SettingsGroupHeader(stringResource(R.string.appearance_customization_section))
            SettingsGroup {
                SettingsRow(
                    icon = FeatherIcons.Package,
                    title = stringResource(R.string.appearance_pack_title),
                    subtitle = if (activePackCount > 0) {
                        pluralStringResource(R.plurals.appearance_pack_active_count, activePackCount, activePackCount)
                    } else stringResource(R.string.appearance_pack_entry_desc),
                    onClick = onOpenThemePacks
                )
                SettingsDivider()
                Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                    OptionLabel(stringResource(R.string.appearance_palette_style))
                    ChipRow(
                        options = PaletteStyle.entries.map { style -> style to stringResource(style.labelRes) },
                        selected = paletteStyle,
                        onSelect = onPaletteStyleSelected
                    )
                }
                SettingsDivider()
                Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                    OptionLabel(stringResource(R.string.appearance_accent_color))
                    AccentRow(selected = accentColor, onSelect = onAccentColorSelected)
                }
                SettingsDivider()
                Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                    OptionLabel(stringResource(R.string.appearance_ui_style))
                    ChipRow(
                        options = UiStyle.entries.map { style -> style to stringResource(style.labelRes) },
                        selected = uiStyle,
                        onSelect = onUiStyleSelected
                    )
                }
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.appearance_pure_black),
                    subtitle = stringResource(R.string.appearance_pure_black_desc),
                    trailing = {
                        AppSwitch(checked = pureBlack, onCheckedChange = onPureBlackChanged)
                    }
                )
                SettingsDivider()
                Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.appearance_interface_scale),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${(interfaceScale * 100).toInt()}%",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Slider(
                        value = interfaceScale,
                        onValueChange = onInterfaceScaleChanged,
                        valueRange = 0.85f..1.15f,
                        steps = 5
                    )
                }
            }
        }
    }
}

/** 横向可滚动单选 chips，选项多时不会挤爆窄屏。 */
@Composable
private fun <T> ChipRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    enabled: Boolean = true
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(options) { (value, label) ->
            FilterChip(
                selected = value == selected,
                onClick = { if (enabled) onSelect(value) },
                enabled = enabled,
                label = { Text(label) },
                leadingIcon = if (value == selected) {
                    {
                        Icon(
                            imageVector = FeatherIcons.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else null
            )
        }
    }
}

/** 强调色色点：系统色用空心圆表示「跟随主题」。 */
@Composable
private fun AccentRow(
    selected: com.aicode.core.theme.AccentColor,
    onSelect: (com.aicode.core.theme.AccentColor) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        contentPadding = PaddingValues(vertical = 4.dp)
    ) {
        items(com.aicode.core.theme.AccentColor.entries) { accent ->
            val isSelected = accent == selected
            val swatch = accent.color ?: MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape
                    )
                    .clickable { onSelect(accent) },
                contentAlignment = Alignment.Center
            ) {
                if (accent.color == null) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onPrimary)
                    )
                }
                if (isSelected) {
                    Icon(
                        imageVector = FeatherIcons.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(bottom = Spacing.xs)
    )
}

@Composable
private fun SelectedAppearanceOption() {
    Icon(
        imageVector = FeatherIcons.Check,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp)
    )
}

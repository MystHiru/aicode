package com.aicode.feature.plugin.presentation

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.aicode.core.ui.AppSwitch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aicode.R
import com.aicode.feature.plugin.data.index.PluginIndexSource
import com.aicode.core.theme.Radius
import com.aicode.core.theme.Spacing
import com.aicode.core.theme.semanticColors
import com.aicode.core.ui.THUMBNAIL_MAX_EDGE
import com.aicode.core.ui.decodeSampledBitmap
import com.aicode.feature.plugin.data.PluginRecord
import com.aicode.feature.plugin.data.index.PluginIndexDefaults
import com.aicode.feature.plugin.data.index.PluginTags
import com.aicode.feature.settings.presentation.component.LazyGroupItem
import com.aicode.feature.settings.presentation.component.McpPill
import com.aicode.feature.settings.presentation.component.ModelSearchField
import com.aicode.feature.settings.presentation.component.SettingsDivider
import com.aicode.feature.settings.presentation.component.SettingsEmptyState
import com.aicode.feature.settings.presentation.component.SettingsGroup
import com.aicode.feature.settings.presentation.component.SettingsGroupHeader
import com.aicode.feature.settings.presentation.component.SettingsRow
import com.aicode.feature.settings.presentation.component.openUrl
import compose.icons.FeatherIcons
import compose.icons.feathericons.Book
import compose.icons.feathericons.ChevronRight
import compose.icons.feathericons.CloudOff
import compose.icons.feathericons.Code
import compose.icons.feathericons.Download
import compose.icons.feathericons.Github
import compose.icons.feathericons.Globe
import compose.icons.feathericons.Package
import compose.icons.feathericons.Server
import compose.icons.feathericons.Settings
import compose.icons.feathericons.ShoppingBag
import compose.icons.feathericons.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PluginStoreSection(
    onOpenDetail: (PluginStoreItem) -> Unit,
    viewModel: PluginStoreViewModel
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val languageTag = currentLanguageTag()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedSourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    val availableTags = remember(state.items) {
        val present = state.items.flatMap { it.plugin.tags }.toSet()
        PluginTags.ORDER.filter { it in present }
    }
    LaunchedEffect(availableTags, selectedTag) {
        selectedTag?.let { if (it !in availableTags) selectedTag = null }
    }

    LaunchedEffect(viewModel) {
        viewModel.refreshResult.collect { failed ->
            val message = if (failed > 0) {
                context.getString(R.string.plugins_store_refresh_done_failed, failed)
            } else {
                context.getString(R.string.plugins_store_refresh_done)
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    // 来源被删除或本轮无条目时自动退回「全部」，避免停在一个空列表上。
    val effectiveSourceId = remember(state.sources, selectedSourceId) {
        selectedSourceId?.takeIf { id -> state.sources.any { it.id == id } }
    }
    // 按索引来源分组：官方、Vanta、自定义来源各自成组，同一插件在不同来源分别出现。
    val sourceGroups = remember(state.items, state.sources, searchQuery, languageTag, effectiveSourceId, selectedTag) {
        val query = searchQuery.trim().lowercase()
        val base = state.items
        val filtered = if (query.isEmpty()) {
            base
        } else {
            base.filter { item ->
                item.plugin.name.resolve(languageTag).lowercase().contains(query) ||
                    item.plugin.id.lowercase().contains(query) ||
                    item.plugin.author.lowercase().contains(query) ||
                    item.source.name.lowercase().contains(query) ||
                    item.plugin.description.resolve(languageTag).lowercase().contains(query)
            }
        }.let { items -> selectedTag?.let { tag -> items.filter { tag in it.plugin.tags } } ?: items }
        val bySource = filtered.groupBy { it.source.id }
        state.sources.mapNotNull { source ->
            bySource[source.id]?.takeIf { it.isNotEmpty() }?.let { source to it }
        }.filter { effectiveSourceId == null || it.first.id == effectiveSourceId }
    }
    val indexError = state.error
    val failedSources = remember(state.sources, state.failedSourceIds) {
        state.sources.filter { it.id in state.failedSourceIds }.joinToString(" · ") { it.name }
    }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            when {
                state.loading && state.items.isEmpty() -> item(key = "loading", contentType = "loading") {
                    Box(
                        modifier = Modifier.fillParentMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                    }
                }
                indexError != null && state.items.isEmpty() -> item(key = "error", contentType = "empty") {
                    StoreErrorState(
                        error = indexError,
                        onRetry = viewModel::refresh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.xl, vertical = 48.dp)
                    )
                }
                state.items.isEmpty() -> item(key = "empty", contentType = "empty") {
                    SettingsEmptyState(
                        icon = FeatherIcons.ShoppingBag,
                        title = stringResource(R.string.plugins_store_empty_title),
                        hint = stringResource(R.string.plugins_store_empty_hint),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.xl, vertical = 48.dp)
                    )
                }
                else -> {
                    if (failedSources.isNotEmpty()) {
                        item(key = "cache-fallback", contentType = "notice") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = FeatherIcons.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(Spacing.xs))
                                Text(
                                    text = stringResource(R.string.plugins_store_cache_fallback, failedSources),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (state.items.size >= 3) {
                        item(key = "search", contentType = "search") {
                            ModelSearchField(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                placeholder = stringResource(R.string.plugins_search_placeholder),
                                modifier = Modifier.padding(bottom = Spacing.xs)
                            )
                        }
                    }
                    if (state.sources.size > 1) {
                        item(key = "source-filter", contentType = "source-filter") {
                            StoreSourceFilterRow(
                                sources = state.sources,
                                selectedId = effectiveSourceId,
                                onSelect = { selectedSourceId = it }
                            )
                        }
                    }
                    if (availableTags.isNotEmpty()) {
                        item(key = "tag-filter", contentType = "tag-filter") {
                            PluginTagFilterRow(
                                tags = availableTags,
                                selected = selectedTag,
                                onSelect = { selectedTag = it }
                            )
                        }
                    }
                    if (sourceGroups.isEmpty()) {
                        item(key = "search-empty", contentType = "empty") {
                            PluginSearchEmptyState()
                        }
                    } else {
                        sourceGroups.forEach { (source, groupItems) ->
                            item(key = "group-${source.id}", contentType = "group-header") {
                                StoreSourceHeader(source = source, count = groupItems.size)
                            }
                            itemsIndexed(
                                items = groupItems,
                                key = { _, item -> "${item.source.id}:${item.plugin.id}" },
                                contentType = { _, _ -> "store-row" }
                            ) { index, item ->
                                LazyGroupItem(index = index, lastIndex = groupItems.lastIndex) {
                                    StorePluginRow(
                                        item = item,
                                        languageTag = languageTag,
                                        viewModel = viewModel,
                                        refreshVersion = state.logoRefreshVersion,
                                        onClick = { onOpenDetail(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun pluginVersionText(version: String?): String =
    version?.let { "v$it" } ?: stringResource(R.string.plugins_store_version_latest)

/**
 * 一行合并多个索引时，把所有来源都标出来（实例：同一插件同时上架官方与 Vanta）。
 * 官方插件不重复标「官方」，避免每行都拖着尾巴；非官方来源逐个列。
 */
/**
 * 行内信任提示：来源已由分组头标明，行内只在「官方索引里挂了第三方仓库」时提示一次，
 * 避免每行都重复来源名。
 */
@Composable
private fun storeTrustBadges(item: PluginStoreItem): List<String> = buildList {
    if (item.source.official && !item.official) add(stringResource(R.string.plugins_store_badge_unofficial))
}

@Composable
private fun storeSourceBadges(item: PluginStoreItem, languageTag: String): List<String> = buildList {
    val sources = item.allSources
    val unofficial = sources.filterNot { it.official }
    if (item.official) {
        if (unofficial.isNotEmpty()) add(stringResource(R.string.plugins_store_badge_official))
    } else if (unofficial.isEmpty()) {
        add(stringResource(R.string.plugins_store_badge_unofficial))
    }
    unofficial.forEach { source ->
        add(if (source.id == PluginIndexDefaults.VANTA_ID) "Vanta" else source.name)
    }
}

/** 商店图标：优先读磁盘缓存即时显示，过期后后台刷新；无图或失败时回退到通用图标。 */
@Composable
private fun StorePluginLogo(
    url: String?,
    viewModel: PluginStoreViewModel,
    iconSize: Dp,
    shape: Shape,
    refreshVersion: Long
) {
    val bitmap = remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, refreshVersion) {
        val imageUrl = url?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: return@LaunchedEffect
        val cached = viewModel.readPluginLogoCache(imageUrl)
        val cachedBitmap = cached?.let { entry ->
            withContext(Dispatchers.IO) { decodeSampledBitmap(entry.file.absolutePath, THUMBNAIL_MAX_EDGE) }
        }
        bitmap.value = cachedBitmap
        if (cached?.isFresh == true) return@LaunchedEffect

        val refreshed = viewModel.refreshPluginLogo(imageUrl) ?: return@LaunchedEffect
        if (cachedBitmap == null || refreshed.lastModified != cached.lastModified) {
            bitmap.value = withContext(Dispatchers.IO) {
                decodeSampledBitmap(refreshed.file.absolutePath, THUMBNAIL_MAX_EDGE)
            }
        }
    }
    val loaded = bitmap.value
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(shape)
        )
    } else {
        Icon(
            imageVector = FeatherIcons.Package,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(iconSize)
        )
    }
}

/** 来源切换：默认「全部」按来源分段，「单个来源」只看一个索引。 */
@Composable
private fun StoreSourceFilterRow(
    sources: List<PluginIndexSource>,
    selectedId: String?,
    onSelect: (String?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        StoreSourceChip(
            label = stringResource(R.string.plugins_store_source_all),
            selected = selectedId == null,
            onClick = { onSelect(null) }
        )
        sources.forEach { source ->
            StoreSourceChip(
                label = if (source.id == PluginIndexDefaults.VANTA_ID) "Vanta" else source.name,
                selected = selectedId == source.id,
                onClick = { onSelect(source.id) }
            )
        }
    }
}

@Composable
private fun StoreSourceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.pill),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.semanticColors.cardSurface
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp)
        )
    }
}

/** 来源分组头：一个索引一段，避免不同来源的同名插件混在一起。 */
@Composable
private fun StoreSourceHeader(
    source: PluginIndexSource,
    count: Int
) {
    val label = if (source.id == PluginIndexDefaults.VANTA_ID) "Vanta" else source.name
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.xs, end = Spacing.xs, top = Spacing.md, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.width(6.dp))
        val official = source.official
        McpPill(
            text = stringResource(
                if (official) R.string.plugins_store_badge_official else R.string.plugins_store_source_third_party
            ),
            textColor = if (official) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.semanticColors.onWarningContainer
            },
            backgroundColor = if (official) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.semanticColors.warningContainer
            }
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.plugins_store_group_count, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 标签筛选：与来源筛选并列，全部 + 当前条目的标签集合。 */
@Composable
private fun PluginTagFilterRow(
    tags: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        item(key = "all") {
            PluginTagChip(
                text = stringResource(R.string.plugins_store_tag_all),
                selected = selected == null,
                onClick = { onSelect(null) }
            )
        }
        items(tags, key = { it }) { tag ->
            PluginTagChip(
                text = pluginTagLabel(tag),
                selected = selected == tag,
                onClick = { onSelect(if (selected == tag) null else tag) }
            )
        }
    }
}

@Composable
private fun PluginTagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(Radius.pill),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.semanticColors.capsuleSurface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun pluginTagLabel(tag: String): String = when (tag) {
    PluginTags.PROVIDER -> stringResource(R.string.plugins_store_tag_provider)
    PluginTags.TOOL -> stringResource(R.string.plugins_store_tag_tool)
    PluginTags.SKILL -> stringResource(R.string.plugins_store_tag_skill)
    PluginTags.AGENT -> stringResource(R.string.plugins_store_tag_agent)
    PluginTags.MCP -> stringResource(R.string.plugins_store_tag_mcp)
    PluginTags.UI -> stringResource(R.string.plugins_store_tag_ui)
    PluginTags.INTEGRATION -> stringResource(R.string.plugins_store_tag_integration)
    PluginTags.EDITOR -> stringResource(R.string.plugins_store_tag_editor)
    PluginTags.OTHER -> stringResource(R.string.plugins_store_tag_other)
    else -> tag
}

@Composable
private fun pluginTagText(tags: List<String>): String {
    val labels = mutableListOf<String>()
    for (tag in tags) labels += pluginTagLabel(tag)
    return labels.joinToString(" · ")
}

/** 商店列表与已安装列表同版式：图标 + 名称 + 描述；商店不需要开关，点击进入独立详情页。 */
@Composable
private fun StorePluginRow(
    item: PluginStoreItem,
    languageTag: String,
    viewModel: PluginStoreViewModel,
    refreshVersion: Long,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            StorePluginLogo(
                url = item.plugin.logo,
                viewModel = viewModel,
                iconSize = 22.dp,
                shape = RoundedCornerShape(8.dp),
                refreshVersion = refreshVersion
            )
        }

        Spacer(modifier = Modifier.width(Spacing.md))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.plugin.name.resolve(languageTag),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                val badges = storeTrustBadges(item)
                badges.forEach { badge ->
                    Spacer(modifier = Modifier.width(6.dp))
                    McpPill(
                        text = badge,
                        textColor = MaterialTheme.semanticColors.onWarningContainer,
                        backgroundColor = MaterialTheme.semanticColors.warningContainer
                    )
                }
                item.plugin.version?.let { version ->
                    Spacer(modifier = Modifier.width(6.dp))
                    McpPill(
                        text = "v$version",
                        textColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        backgroundColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = item.plugin.description.resolve(languageTag),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            if (item.updateAvailable) {
                Spacer(modifier = Modifier.height(Spacing.xs))
                McpPill(
                    text = stringResource(R.string.plugins_update_available),
                    textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    backgroundColor = MaterialTheme.colorScheme.primaryContainer
                )
            }
        }

        Spacer(modifier = Modifier.width(Spacing.sm))

        Icon(
            imageVector = FeatherIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.semanticColors.subtleText,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun PluginStoreDetailSection(
    item: PluginStoreItem,
    installed: PluginRecord?,
    onManageInstalled: () -> Unit,
    onInstall: (PluginStoreItem, () -> Boolean) -> Unit,
    /** 第三方仓库安装前是否要额外确认；由设置页开关控制，默认不拦。 */
    requireThirdPartyConfirm: Boolean = false,
    viewModel: PluginStoreViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val available = state.currentListing(item)
    val latest = available ?: item
    val context = LocalContext.current
    val languageTag = currentLanguageTag()
    val canUpdate = available?.canUpdate(installed) == true
    // 第三方来源后缀的纯文本（如「第三方」/「third-party」），来源显示名由它拼成。
    val thirdPartyLabel = stringResource(R.string.plugins_store_source_third_party)
    val sourceLabels = latest.allSources.map { source ->
        if (source.official) source.name
        else "${source.name} (${thirdPartyLabel})"
    }
    val sourceLabel = sourceLabels.firstOrNull() ?: latest.source.name
    // 只在开关开启且插件来自非官方仓库时才需要确认；官方仓库不受影响。
    var pendingThirdPartyInstall by remember(latest.plugin.id, latest.plugin.version) {
        mutableStateOf<PluginStoreItem?>(null)
    }
    var thirdPartyAcknowledged by remember(latest.plugin.id, latest.plugin.version) {
        mutableStateOf(false)
    }
    val startInstall: (PluginStoreItem) -> Unit = { selection ->
        if (requireThirdPartyConfirm && !selection.official) {
            // 每次都从「未勾选」开始，避免上次取消后残留勾选。
            thirdPartyAcknowledged = false
            pendingThirdPartyInstall = selection
        } else {
            onInstall(selection) { viewModel.isCurrent(selection) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg)
            .padding(top = Spacing.md, bottom = Spacing.xl)
    ) {
        StoreHeaderCard(
            item = latest,
            languageTag = languageTag,
            viewModel = viewModel,
            refreshVersion = state.logoRefreshVersion
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            if (installed == null || canUpdate) {
                Button(
                    onClick = { available?.let(startInstall) },
                    enabled = available?.compatible == true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (available?.compatible == true) {
                        Icon(FeatherIcons.Download, contentDescription = null, modifier = Modifier.size(Spacing.lg))
                        Spacer(Modifier.width(Spacing.sm))
                    }
                    Text(
                        when {
                            available == null -> stringResource(R.string.plugins_store_unavailable)
                            !available.compatible -> available.plugin.minAppVersion?.let { minimum ->
                                stringResource(R.string.plugins_store_requires_min_version, minimum)
                            } ?: stringResource(R.string.plugins_store_incompatible)
                            canUpdate -> stringResource(R.string.plugins_store_update)
                            else -> stringResource(R.string.plugins_store_install)
                        }
                    )
                }
            }
            if (installed != null) {
                if (canUpdate) {
                    OutlinedButton(onClick = onManageInstalled, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.plugins_manage_installed))
                    }
                } else {
                    Button(onClick = onManageInstalled, modifier = Modifier.fillMaxWidth()) {
                        Icon(FeatherIcons.Settings, contentDescription = null, modifier = Modifier.size(Spacing.lg))
                        Spacer(Modifier.width(Spacing.sm))
                        Text(stringResource(R.string.plugins_manage_installed))
                    }
                }
                if (available != null && !available.matchesInstalledSource(installed)) {
                    Text(
                        text = stringResource(R.string.plugins_store_update_other_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        SettingsGroupHeader(text = stringResource(R.string.plugins_section_info))
        SettingsGroup {
            SettingsRow(
                icon = FeatherIcons.Tag,
                title = stringResource(R.string.plugins_store_detail_version),
                trailing = { StoreInfoValue(pluginVersionText(latest.plugin.version)) }
            )
            if (latest.plugin.tags.isNotEmpty()) {
                SettingsDivider()
                SettingsRow(
                    icon = FeatherIcons.Package,
                    title = stringResource(R.string.plugins_store_detail_tags),
                    subtitle = latest.plugin.tags.map { storeTagLabel(it) }.joinToString(" · ")
                )
            }
            SettingsDivider()
            SettingsRow(
                icon = FeatherIcons.Server,
                title = stringResource(R.string.plugins_store_detail_index_source),
                // 合并多来源时列出全部来源；只有一条时不重复主值。
                subtitle = remember(latest.allSources) {
                    if (latest.alsoInSources.isEmpty()) {
                        null
                    } else {
                        latest.allSources.joinToString("\n") { source ->
                            if (source.official) source.name
                            else "${source.name} (${thirdPartyLabel})"
                        }
                    }
                },
                trailing = {
                    StoreInfoValue(sourceLabel)
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = FeatherIcons.Github,
                title = stringResource(R.string.plugins_store_detail_source),
                onClick = { openUrl(context, latest.plugin.repository) }
            )
            latest.plugin.license?.let { license ->
                SettingsDivider()
                SettingsRow(
                    icon = FeatherIcons.Book,
                    title = stringResource(R.string.plugins_store_detail_license),
                    trailing = { StoreInfoValue(license) }
                )
            }
            latest.plugin.homepage?.let { homepage ->
                SettingsDivider()
                SettingsRow(
                    icon = FeatherIcons.Globe,
                    title = stringResource(R.string.plugins_store_detail_homepage),
                    onClick = { openUrl(context, homepage) }
                )
            }
        }
    }

    pendingThirdPartyInstall?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingThirdPartyInstall = null },
            title = { Text(stringResource(R.string.plugins_third_party_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        text = stringResource(
                            R.string.plugins_third_party_confirm_repo,
                            target.plugin.repository
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.plugins_third_party_confirm_risk),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.plugins_third_party_confirm_ack),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        AppSwitch(
                            checked = thirdPartyAcknowledged,
                            onCheckedChange = { thirdPartyAcknowledged = it }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = thirdPartyAcknowledged,
                    onClick = {
                        pendingThirdPartyInstall = null
                        onInstall(target) { viewModel.isCurrent(target) }
                    }
                ) {
                    Text(stringResource(R.string.plugins_third_party_confirm_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingThirdPartyInstall = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun StoreHeaderCard(
    item: PluginStoreItem,
    languageTag: String,
    viewModel: PluginStoreViewModel,
    refreshVersion: Long
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.lg),
        color = MaterialTheme.semanticColors.cardSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(Radius.mdLarge)
                    ),
                contentAlignment = Alignment.Center
            ) {
                StorePluginLogo(
                    url = item.plugin.logo,
                    viewModel = viewModel,
                    iconSize = 26.dp,
                    shape = RoundedCornerShape(12.dp),
                    refreshVersion = refreshVersion
                )
            }
            Spacer(modifier = Modifier.width(Spacing.lg))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.plugin.name.resolve(languageTag),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    storeSourceBadges(item, languageTag).forEach { badge ->
                        Spacer(modifier = Modifier.width(Spacing.xs))
                        McpPill(
                            text = badge,
                            textColor = MaterialTheme.semanticColors.onWarningContainer,
                            backgroundColor = MaterialTheme.semanticColors.warningContainer
                        )
                    }
                }
                Text(
                    text = item.plugin.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val description = item.plugin.description.resolve(languageTag)
                if (description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(Spacing.xs))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun storeTagLabel(tag: String): String = stringResource(
    when (tag) {
        PluginTags.PROVIDER -> R.string.plugins_store_tag_provider
        PluginTags.TOOL -> R.string.common_tool
        PluginTags.SKILL -> R.string.settings_skills
        PluginTags.AGENT -> R.string.settings_subagents
        PluginTags.MCP -> R.string.settings_mcp
        PluginTags.UI -> R.string.plugins_store_tag_ui
        PluginTags.INTEGRATION -> R.string.plugins_store_tag_integration
        else -> R.string.common_other
    }
)

@Composable
private fun StoreInfoValue(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.semanticColors.subtleText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 190.dp)
    )
}

/** 索引读取失败时的整页占位，与商店空态用同一套版式。 */
@Composable
private fun StoreErrorState(
    error: PluginStoreError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsEmptyState(
        icon = FeatherIcons.CloudOff,
        title = storeErrorMessage(error),
        hint = error.detail?.takeIf { it.isNotBlank() },
        actions = {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.plugins_store_retry))
            }
        },
        modifier = modifier
    )
}

@Composable
internal fun storeErrorMessage(error: PluginStoreError): String = when (error.code) {
    PluginStoreErrorCode.NETWORK -> stringResource(R.string.plugins_store_error_network)
    PluginStoreErrorCode.INVALID_INDEX -> stringResource(R.string.plugins_store_error_invalid)
    PluginStoreErrorCode.NO_COMPATIBLE_RELEASE -> stringResource(R.string.plugins_store_error_no_release)
    PluginStoreErrorCode.DOWNLOAD_FAILED -> stringResource(R.string.plugins_store_error_download)
    PluginStoreErrorCode.PACKAGE_CHECK_FAILED -> stringResource(R.string.plugins_store_error_package_check)
    PluginStoreErrorCode.LISTING_CHANGED -> stringResource(R.string.plugins_store_error_listing_changed)
}

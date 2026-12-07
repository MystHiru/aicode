package com.aicode.feature.plugin.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aicode.core.util.FileLogger
import com.aicode.feature.plugin.data.PluginRecord
import com.aicode.feature.plugin.data.SOURCE_DEVELOPMENT
import com.aicode.feature.plugin.data.index.NoMatchingReleaseException
import com.aicode.feature.plugin.data.index.PluginIndexClient
import com.aicode.feature.plugin.data.index.PluginIndexException
import com.aicode.feature.plugin.data.index.PluginIndexPlugin
import com.aicode.feature.plugin.data.index.PluginLogoCacheEntry
import com.aicode.feature.plugin.data.index.PluginRepoStats
import com.aicode.feature.plugin.data.index.PluginIndexSource
import com.aicode.feature.plugin.data.index.PluginOfficialRepositories
import com.aicode.feature.plugin.data.index.PluginIndexSourceRepository
import com.aicode.feature.plugin.data.index.isPluginIndexCacheFresh
import com.aicode.feature.plugin.data.index.isPluginRepoStatsCacheFresh
import com.aicode.feature.plugin.domain.PluginError
import com.aicode.feature.plugin.domain.PluginInstallOrigin
import com.aicode.feature.plugin.domain.PluginManager
import com.aicode.feature.plugin.domain.PluginPreview
import com.aicode.feature.plugin.domain.PluginPreviewResult
import com.aicode.feature.plugin.domain.SemVer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PluginStoreItem(
    val plugin: PluginIndexPlugin,
    val source: PluginIndexSource,
    val installedVersion: String?,
    val updateAvailable: Boolean,
    val compatible: Boolean,
    /** 插件源码仓库是否归属 AiCode 官方账号。 */
    val official: Boolean
)

/** 商店内同一插件 ID 可能来自不同索引源，安装状态按「来源 + 插件」隔离。 */
internal fun PluginStoreItem.storeItemKey(): String = "${source.id}:${plugin.id}"

internal fun PluginStoreItem.repoStatsKey(): String =
    "${storeItemKey()}:${plugin.repository.lowercase()}"

data class PluginStorePreview(
    val preview: PluginPreview,
    val origin: PluginInstallOrigin,
    val expectedRepository: String?,
    val sourceLabel: String,
    val officialSource: Boolean,
    val installImmediately: Boolean
)

enum class PluginStoreErrorCode {
    NETWORK,
    INVALID_INDEX,
    NO_COMPATIBLE_RELEASE,
    DOWNLOAD_FAILED,
    PREVIEW_FAILED
}

data class PluginStoreError(
    val code: PluginStoreErrorCode,
    val detail: String? = null,
    val pluginError: PluginError? = null,
    /** 失败所属的商店条目（来源 + 插件）；索引错误为 null。 */
    val itemKey: String? = null
)

/** 商店详情页的 GitHub 仓库信息加载态；按来源 + 插件隔离。 */
data class PluginRepoStatsUiState(
    val loading: Boolean = false,
    val stats: PluginRepoStats? = null,
    /** 非 GitHub 仓库或网络失败且没有可用缓存。 */
    val failed: Boolean = false
)

data class PluginStoreUiState(
    /** 首次读取来源前就显示加载态，避免先闪一下空列表。 */
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val logoRefreshVersion: Long = 0,
    val sources: List<PluginIndexSource> = emptyList(),
    val items: List<PluginStoreItem> = emptyList(),
    /** 每个已安装插件可用的最高版本更新条目；供已安装页展示「可更新」。 */
    val updatesByPluginId: Map<String, PluginStoreItem> = emptyMap(),
    val error: PluginStoreError? = null,
    val installingItemKey: String? = null,
    val downloadProgress: Float? = null,
    val preview: PluginStorePreview? = null,
    /** 商店详情页的仓库指标；进入详情时按需拉取，避免列表预取耗尽 GitHub 匿名限额。 */
    val repoStatsByItemKey: Map<String, PluginRepoStatsUiState> = emptyMap()
)

@HiltViewModel
class PluginStoreViewModel @Inject constructor(
    private val client: PluginIndexClient,
    private val sourceRepository: PluginIndexSourceRepository,
    private val manager: PluginManager
) : ViewModel() {

    private val _state = MutableStateFlow(PluginStoreUiState())
    val state: StateFlow<PluginStoreUiState> = _state.asStateFlow()

    /** 一次加载结束后要提示的失败来源数；仅在用户下拉刷新或确实有来源失败时发送。 */
    private val _refreshResult = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val refreshResult: SharedFlow<Int> = _refreshResult.asSharedFlow()

    /** 来源地址列表变化时才重新拉取；markFetched 等只改时间戳的写入不会触发加载。 */
    private var loadedUrls: List<String>? = null
    private var loadToken = 0
    private var installJob: Job? = null

    init {
        viewModelScope.launch {
            sourceRepository.sources.collect { sources ->
                _state.update { it.copy(sources = sources) }
                val urls = sources.map { it.indexUrl }
                if (urls != loadedUrls) {
                    loadedUrls = urls
                    loadAll(force = false)
                }
            }
        }
        viewModelScope.launch {
            manager.plugins.collect { installed ->
                val records = installed.associate { it.id to it.record }
                _state.update { current ->
                    val updatedItems = current.items.map { item ->
                        val record = records[item.plugin.id]
                        item.copy(
                            installedVersion = record?.version,
                            updateAvailable = isUpdateFor(
                                item.compatible, item.plugin.version, item.plugin.repository, item.source, record
                            )
                        )
                    }
                    current.copy(
                        items = updatedItems,
                        updatesByPluginId = updatesOf(updatedItems)
                    )
                }
            }
        }
    }

    fun refresh() {
        _state.update { it.copy(logoRefreshVersion = it.logoRefreshVersion + 1) }
        loadAll(force = true)
    }

    fun openStore() {
        if (_state.value.loading) return
        val now = System.currentTimeMillis()
        if (_state.value.sources.any { !isPluginIndexCacheFresh(it.lastFetchedAt, now) }) {
            loadAll(force = false)
        }
    }

    suspend fun readPluginLogoCache(url: String): PluginLogoCacheEntry? =
        client.readPluginLogoCache(url)

    /**
     * 进入商店详情页时拉取仓库星标、插件下载量与更新日志。
     * 已有数据时默认复用；[forceRefresh] 用于「更新日志」加载失败后的重试。
     */
    fun loadRepoStats(item: PluginStoreItem, forceRefresh: Boolean = false) {
        val key = item.repoStatsKey()
        val current = _state.value.repoStatsByItemKey[key]
        val previousStats = current?.stats
        if (current?.loading == true) return
        val fresh = previousStats != null &&
            isPluginRepoStatsCacheFresh(previousStats.fetchedAt, System.currentTimeMillis())
        if (!forceRefresh && fresh) return
        _state.update { state ->
            state.copy(
                repoStatsByItemKey = state.repoStatsByItemKey + (
                    key to (current ?: PluginRepoStatsUiState()).copy(
                        loading = true,
                        failed = false
                    )
                )
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val stats = try {
                client.fetchRepoStats(item.plugin, forceRefresh)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            _state.update { state ->
                val resolvedStats = stats ?: previousStats
                state.copy(
                    repoStatsByItemKey = state.repoStatsByItemKey + (
                        key to PluginRepoStatsUiState(
                            loading = false,
                            stats = resolvedStats,
                            failed = resolvedStats == null
                        )
                    )
                )
            }
        }
    }

    suspend fun refreshPluginLogo(url: String): PluginLogoCacheEntry? =
        client.refreshPluginLogo(url)

    /** 按来源顺序先展示磁盘缓存，再拉取网络索引并叠加结果。 */
    private fun loadAll(force: Boolean) {
        val sources = _state.value.sources
        if (sources.isEmpty()) return
        val token = ++loadToken
        _state.update { it.copy(loading = true, refreshing = it.items.isNotEmpty(), error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val records = manager.plugins.value.associate { it.id to it.record }
            val previous = _state.value.items.groupBy { it.source.id }
            val cachedItems = mutableListOf<PluginStoreItem>()
            sources.forEach { source ->
                if (token != loadToken) return@launch
                val cached = runCatching { client.readCachedIndex(source) }.getOrNull()
                if (cached != null) {
                    cachedItems += storeItems(source, cached.index.plugins, records)
                } else {
                    cachedItems += previous[source.id].orEmpty()
                }
            }
            if (token != loadToken) return@launch
            _state.update {
                it.copy(
                    items = cachedItems,
                    updatesByPluginId = updatesOf(cachedItems),
                    refreshing = cachedItems.isNotEmpty()
                )
            }
            val cachedItemsBySource = cachedItems.groupBy { it.source.id }

            val items = mutableListOf<PluginStoreItem>()
            var firstError: PluginStoreError? = null
            var failureCount = 0
            sources.forEach { source ->
                val result = runCatching { client.fetchIndex(source, forceRefresh = force) }
                if (token != loadToken) return@launch
                result.onSuccess { snapshot ->
                    items += storeItems(source, snapshot.index.plugins, records)
                    if (!snapshot.stale) {
                        sourceRepository.markFetched(source.id, snapshot.fetchedAt)
                    }
                }.onFailure { e ->
                    FileLogger.w(TAG, "读取插件索引失败: ${source.id}", e)
                    failureCount++
                    if (firstError == null) {
                        firstError = PluginStoreError(
                            code = if (e is PluginIndexException) {
                                PluginStoreErrorCode.INVALID_INDEX
                            } else {
                                PluginStoreErrorCode.NETWORK
                            },
                            detail = e.message
                        )
                    }
                    items += cachedItemsBySource[source.id].orEmpty()
                }
            }
            _state.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    items = items,
                    updatesByPluginId = updatesOf(items),
                    error = firstError
                )
            }
            if (force || failureCount > 0) {
                _refreshResult.tryEmit(failureCount)
            }
        }
    }

    /**
     * 更新只认「已安装记录的原索引 + 原仓库」：同一插件在别的来源上出现新版本时，
     * 那是另一条安装渠道，不能当作本安装的更新，否则点一下就会把记录换到别的来源。
     * 本地 ZIP 与开发侧载同样不参与在线更新判定。
     */
    private fun isUpdateFor(
        compatible: Boolean,
        version: String?,
        repository: String,
        source: PluginIndexSource,
        record: PluginRecord?
    ): Boolean {
        if (!compatible || record == null) return false
        if (record.sourceKind == SOURCE_DEVELOPMENT) return false
        if (record.origin != PluginInstallOrigin.KIND_INDEX) return false
        if (record.indexUrl != source.indexUrl) return false
        if (record.repository != repository) return false
        return isNewer(version, record.version)
    }

    private fun storeItems(
        source: PluginIndexSource,
        plugins: List<PluginIndexPlugin>,
        records: Map<String, PluginRecord>
    ): List<PluginStoreItem> = plugins.map { plugin ->
        val record = records[plugin.id]
        val compatible = client.isCompatible(plugin)
        PluginStoreItem(
            plugin = plugin,
            source = source,
            installedVersion = record?.version,
            updateAvailable = isUpdateFor(compatible, plugin.version, plugin.repository, source, record),
            compatible = compatible,
            official = PluginOfficialRepositories.isOfficial(plugin.repository)
        )
    }

    fun install(item: PluginStoreItem, confirmedUnofficial: Boolean = false) {
        if (!item.compatible) return
        if (_state.value.installingItemKey != null) return
        _state.update {
            it.copy(installingItemKey = item.storeItemKey(), downloadProgress = null, error = null)
        }
        val job = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val currentJob = currentCoroutineContext()[Job]
            try {
                val asset = client.resolveRelease(item.plugin)
                val packageFile = client.download(asset) { downloadedBytes, totalBytes ->
                    val progress = (downloadedBytes.toFloat() / totalBytes.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    _state.update { current ->
                        if (current.installingItemKey == item.storeItemKey()) {
                            current.copy(downloadProgress = progress)
                        } else {
                            current
                        }
                    }
                }
                val result = packageFile.file.inputStream().use { manager.preview(it) }
                currentCoroutineContext().ensureActive()
                when (result) {
                    is PluginPreviewResult.Ready -> {
                        val preview = result.preview
                        val manifestVersion = preview.manifest.version.toString()
                        if (preview.manifest.id != item.plugin.id ||
                            preview.manifest.publisher != item.plugin.author ||
                            preview.manifest.repository != item.plugin.repository ||
                            asset.version != manifestVersion
                        ) {
                            manager.discard(preview.token)
                            _state.update {
                                it.copy(
                                    installingItemKey = null,
                                    downloadProgress = null,
                                    error = PluginStoreError(
                                        code = PluginStoreErrorCode.PREVIEW_FAILED,
                                        itemKey = item.storeItemKey()
                                    )
                                )
                            }
                            return@launch
                        }
                        val official = item.official
                        _state.update {
                            it.copy(
                                installingItemKey = null,
                                downloadProgress = null,
                                preview = PluginStorePreview(
                                    preview = preview,
                                    origin = PluginInstallOrigin(
                                        kind = PluginInstallOrigin.KIND_INDEX,
                                        sourceId = item.source.id,
                                        sourceName = item.source.name,
                                        indexUrl = item.source.indexUrl,
                                        repository = item.plugin.repository,
                                        official = official
                                    ),
                                    expectedRepository = if (official) null else item.plugin.repository,
                                    sourceLabel = item.source.name,
                                    officialSource = official,
                                    installImmediately = official || confirmedUnofficial
                                )
                            )
                        }
                    }
                    is PluginPreviewResult.Failed -> _state.update {
                        it.copy(
                            installingItemKey = null,
                            downloadProgress = null,
                            error = PluginStoreError(
                                code = PluginStoreErrorCode.PREVIEW_FAILED,
                                pluginError = result.errors.firstOrNull(),
                                itemKey = item.storeItemKey()
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoMatchingReleaseException) {
                FileLogger.w(TAG, "解析插件版本失败: ${item.plugin.id}", e)
                _state.update {
                    it.copy(
                        installingItemKey = null,
                        downloadProgress = null,
                        error = PluginStoreError(
                            code = PluginStoreErrorCode.NO_COMPATIBLE_RELEASE,
                            detail = e.message,
                            itemKey = item.storeItemKey()
                        )
                    )
                }
            } catch (e: Exception) {
                FileLogger.w(TAG, "下载插件失败: ${item.plugin.id}", e)
                _state.update {
                    it.copy(
                        installingItemKey = null,
                        downloadProgress = null,
                        error = PluginStoreError(
                            code = PluginStoreErrorCode.DOWNLOAD_FAILED,
                            detail = e.message,
                            itemKey = item.storeItemKey()
                        )
                    )
                }
            } finally {
                if (installJob === currentJob) installJob = null
            }
        }
        installJob = job
        job.start()
    }

    fun cancelInstall() {
        val itemKey = _state.value.installingItemKey ?: return
        val job = installJob ?: return
        installJob = null
        job.cancel()
        _state.update { current ->
            if (current.installingItemKey == itemKey) {
                current.copy(installingItemKey = null, downloadProgress = null, error = null)
            } else {
                current
            }
        }
    }

    fun consumePreview() {
        _state.update { it.copy(preview = null) }
    }

    private fun isNewer(candidate: String?, installed: String?): Boolean {
        if (candidate == null || installed == null) return false
        val left = SemVer.parse(candidate) ?: return false
        val right = SemVer.parse(installed) ?: return false
        return left > right
    }

    /** 每个插件最多一条更新提示；只有原渠道条目会亮起，因此这里不做跨来源挑选。 */
    private fun updatesOf(items: List<PluginStoreItem>): Map<String, PluginStoreItem> =
        items.filter { it.updateAvailable && it.compatible }.associateBy { it.plugin.id }

    private companion object {
        const val TAG = "PluginStoreViewModel"
    }
}

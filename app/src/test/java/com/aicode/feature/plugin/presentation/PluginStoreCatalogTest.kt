package com.aicode.feature.plugin.presentation

import com.aicode.feature.plugin.data.PluginRecord
import com.aicode.feature.plugin.data.SOURCE_DEVELOPMENT
import com.aicode.feature.plugin.data.index.PluginIndexDefaults
import com.aicode.feature.plugin.data.index.PluginIndexPlugin
import com.aicode.feature.plugin.data.index.PluginIndexSource
import com.aicode.feature.plugin.domain.LocalizedText
import com.aicode.feature.plugin.domain.PluginInstallOrigin
import com.aicode.feature.plugin.domain.PluginManifestParser
import com.aicode.feature.plugin.domain.ManifestParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginStoreCatalogTest {
    private val official = entry(PluginIndexDefaults.official, "2.0.0")
    private val thirdParty = entry(
        PluginIndexSource(id = "example.third", name = "Third", indexUrl = "https://third.example/index.json"),
        "3.0.0"
    )
    private val custom = entry(PluginIndexSource("custom", "Custom", "https://example.com/index.json"), "9.0.0")

    @Test
    fun eachSourceKeepsItsOwnRow() {
        val state = PluginStoreUiState().withCatalog(listOf(official, thirdParty, custom), emptyMap())
        // 不再跨来源合并：同一插件在三个索引上架就是三行，各自保留自己的版本与来源
        assertEquals(listOf("2.0.0", "3.0.0", "9.0.0"), state.items.map { it.plugin.version })
        assertEquals(
            listOf(official.source.id, thirdParty.source.id, custom.source.id),
            state.items.map { it.source.id }
        )
        assertTrue(state.updatesByPluginId.isEmpty())
    }

    @Test
    fun duplicatePluginAcrossSourcesIsNotMerged() {
        val state = PluginStoreUiState().withCatalog(listOf(official, thirdParty, custom), emptyMap())
        assertEquals(3, state.items.size)
        state.items.forEach { item ->
            assertTrue(item.alsoInSources.isEmpty())
            assertEquals(1, item.allSources.size)
            assertEquals(item.source.id, item.allSources.single().id)
        }
    }

    @Test
    fun onlyInstalledSourceRowOffersUpdate() {
        // 已从 Vanta 安装：Vanta 那行可更新，官方那行虽版本更高但不是原渠道，不提供更新
        val state = catalog(listOf(official, thirdParty), record(thirdParty))
        assertEquals(2, state.items.size)
        val thirdPartyRow = state.items.single { it.source.id == thirdParty.source.id }
        val officialRow = state.items.single { it.source.id == official.source.id }
        assertTrue(thirdPartyRow.updateAvailable)
        assertFalse(officialRow.updateAvailable)
        assertEquals(thirdPartyRow, state.updatesByPluginId.getValue(thirdPartyRow.plugin.id))
    }

    @Test
    fun installedSourceRowIsTheUpdateCandidate() {
        for (source in listOf(official, thirdParty, custom)) {
            val state = catalog(listOf(official, thirdParty, custom), record(source))
            assertEquals(3, state.items.size)
            val candidate = state.items.single { it.updateAvailable }
            assertEquals(source.source.id, candidate.source.id)
            assertEquals(candidate, state.updatesByPluginId.getValue(source.plugin.id))
            assertEquals(source.plugin.version, checkNotNull(state.currentListing(source)).plugin.version)
        }
    }

    @Test
    fun losingOriginalIndexCannotEnableCrossSourceUpdate() {
        val state = catalog(listOf(thirdParty, custom), record(official))
        assertEquals(2, state.items.size)
        state.items.forEach { item ->
            assertEquals("1.0.0", item.installedVersion)
            assertFalse(item.updateAvailable)
        }
        assertTrue(state.updatesByPluginId.isEmpty())
        assertNull(state.currentListing(official))
    }

    @Test
    fun updateRequiresOriginalRepository() {
        val sameSource = catalog(listOf(thirdParty), record(thirdParty))
        assertTrue(sameSource.items.single().updateAvailable)
        val changedRepository = record(thirdParty).copy(repository = "https://github.com/other/plug")
        assertFalse(catalog(listOf(thirdParty), changedRepository).items.single().updateAvailable)
    }

    @Test
    fun staleDetailDoesNotMatchAnotherRepositoryAtTheSameIndex() {
        val replacement = thirdParty.copy(plugin = thirdParty.plugin.copy(repository = "https://github.com/other/plug"))
        val state = catalog(listOf(replacement), record(thirdParty))
        assertNull(state.currentListing(thirdParty))
        assertTrue(state.updatesByPluginId.isEmpty())
    }

    @Test
    fun updateRequiresCompatibleNewerPackageAndAnIndexedInstallation() {
        val installed = record(thirdParty)
        assertFalse(thirdParty.canUpdate(installed.copy(version = "3.0.0")))
        assertFalse(thirdParty.canUpdate(installed.copy(version = "4.0.0")))
        assertFalse(thirdParty.copy(compatible = false).canUpdate(installed))
        assertFalse(thirdParty.canUpdate(installed.copy(origin = PluginInstallOrigin.KIND_LOCAL)))
        assertFalse(thirdParty.canUpdate(installed.copy(sourceKind = SOURCE_DEVELOPMENT)))
        assertTrue(thirdParty.canUpdate(installed.copy(enabled = false)))
    }

    @Test
    fun downloadedManifestMustMatchListingAndResolvedVersion() {
        val parsed = PluginManifestParser.parse(
            """{
                "manifestVersion":1,"id":"jieapi.sample","name":"Sample","version":"3.0.0",
                "publisher":"jieapi","repository":"https://github.com/jieapi/sample",
                "description":"Sample plugin","license":"MIT","engines":{"pluginApi":"^1.0.0"},
                "contributes":{"configPage":"pages/config.html"}
            }"""
        ) as ManifestParseResult.Success
        val manifest = parsed.manifest
        assertTrue(thirdParty.matchesPackage(manifest, "3.0.0"))
        assertFalse(thirdParty.matchesPackage(manifest, "2.0.0"))
        assertFalse(thirdParty.matchesPackage(manifest.copy(id = "jieapi.other"), "3.0.0"))
        assertFalse(thirdParty.matchesPackage(manifest.copy(publisher = "other"), "3.0.0"))
        // 社区商店索引与包内 repository 常不一致（索引写商店地址、包内写作者仓库），
        // 不参与校验，只要求 id / version 对得上。
        assertTrue(thirdParty.matchesPackage(manifest.copy(repository = "https://github.com/other/plug"), "3.0.0"))
    }

    @Test
    fun requiresThirdPartyConfirmationEvenWhenRepositoryClaimsOfficialOwnership() {
        assertTrue(official.official)
        assertFalse(thirdParty.official)
        assertFalse(custom.official)
        assertFalse(official.copy(plugin = official.plugin.copy(packageUrl = "https://example.com/package.zip")).official)
    }

    @Test
    fun changedDownloadMetadataInvalidatesAnOpenPreview() {
        val refreshed = thirdParty.copy(plugin = thirdParty.plugin.copy(packageUrl = "https://example.com/new.zip"))
        val before = catalog(listOf(thirdParty), record(thirdParty))
        val after = catalog(listOf(refreshed), record(thirdParty))
        assertTrue(before.isListingCurrent(thirdParty))
        assertFalse(after.isListingCurrent(thirdParty))
        assertTrue(after.isListingCurrent(refreshed))
    }

    @Test
    fun autoInstallRequiresFreshNetworkListings() {
        val stale = catalog(listOf(thirdParty), record(thirdParty))
        assertFalse(stale.isFreshListing(thirdParty))
        assertTrue(stale.freshUpdates().isEmpty())

        val fresh = stale.copy(freshSourceIds = setOf(thirdParty.source.id))
        assertTrue(fresh.isFreshListing(thirdParty))
        assertEquals(listOf(thirdParty.plugin.id), fresh.freshUpdates().map { it.plugin.id })

        val otherSource = fresh.copy(freshSourceIds = setOf(official.source.id))
        assertFalse(otherSource.isFreshListing(thirdParty))
    }

    @Test
    fun staleSourceDoesNotBlockFreshUpdatesFromAnotherSource() {
        val stale = thirdParty.copy(plugin = thirdParty.plugin.copy(id = "thirdParty.sample"))
        val records = listOf(record(official), record(stale)).associateBy { it.id }
        val state = PluginStoreUiState(
            freshSourceIds = setOf(official.source.id),
            failedSourceIds = setOf(stale.source.id)
        ).withCatalog(listOf(official, stale), records)

        assertEquals(2, state.updatesByPluginId.size)
        assertEquals(listOf(official.plugin.id), state.freshUpdates().map { it.plugin.id })
        assertFalse(state.isFreshListing(official.copy(plugin = official.plugin.copy(version = "2.1.0"))))
    }

    private fun catalog(items: List<PluginStoreItem>, installed: PluginRecord) =
        PluginStoreUiState().withCatalog(items, mapOf(installed.id to installed))

    private fun record(item: PluginStoreItem) = PluginRecord(
        id = item.plugin.id,
        version = "1.0.0",
        enabled = true,
        installedAt = 0,
        origin = PluginInstallOrigin.KIND_INDEX,
        archiveSha256 = "",
        manifestSha256 = "",
        sourceId = item.source.id,
        indexUrl = item.source.indexUrl,
        repository = item.plugin.repository
    )

    private fun entry(source: PluginIndexSource, version: String) = PluginStoreItem(
        plugin = PluginIndexPlugin(
            id = "jieapi.sample",
            name = LocalizedText.single("Sample"),
            description = LocalizedText.single("Sample plugin"),
            author = "jieapi",
            repository = "https://github.com/jieapi/sample",
            version = version
        ),
        source = source,
        compatible = true
    )
}

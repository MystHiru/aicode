package com.aicode.feature.plugin.data.index

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginDownloadProgressTest {

    @Test
    fun progressReportsReadBytesAgainstDeclaredSize() {
        val payload = ByteArray(300_000) { it.toByte() }
        val body = payload.toResponseBody("application/zip".toMediaType())
        val reports = mutableListOf<Pair<Long, Long>>()

        val bytes = readStoreBody(
            body,
            1_000_000L,
            payload.size.toLong(),
            onProgress = { read, total -> reports += read to total }
        )

        assertEquals(payload.size, bytes.size)
        assertTrue("应当至少上报一次进度", reports.isNotEmpty())
        // 每次上报的总量都等于声明大小，且读到的字节单调递增到末尾。
        assertTrue(reports.all { it.second == payload.size.toLong() })
        assertEquals(payload.size.toLong(), reports.last().first)
    }

    @Test
    fun progressIsSkippedWhenTotalSizeUnknown() {
        // 服务器未给 Content-Length 时 contentLength() 为 -1，此时没有可用于百分比的分母。
        val payload = ByteArray(1024) { 1 }
        val body = object : ResponseBody() {
            override fun contentType() = "application/zip".toMediaType()
            override fun contentLength(): Long = -1L
            override fun source() = Buffer().write(payload)
        }
        var called = false

        readStoreBody(body, 1_000_000L, null, onProgress = { _, _ -> called = true })

        assertTrue("总大小未知时不应上报进度", !called)
    }
}

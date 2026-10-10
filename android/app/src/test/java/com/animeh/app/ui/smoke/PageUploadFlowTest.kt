package com.animeh.app.ui.smoke

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.animeh.app.core.AppResult
import com.animeh.app.core.ClientLog
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.dto.PageUploadDto
import com.animeh.app.data.remote.dto.SkippedFileDto
import com.animeh.app.data.remote.dto.UploadLimitsDto
import com.animeh.app.data.repository.AdminRepository
import kotlinx.coroutines.runBlocking
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.File
import java.lang.reflect.Proxy

/**
 * A chapter sent to a server with tight PHP limits: in groups that fit, in
 * reading order, with every file that could not go named and reported.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PageUploadFlowTest {

    private data class Call(val names: List<String>, val fields: Map<String, String>)

    private val calls = mutableListOf<Call>()

    private fun text(body: RequestBody) = Buffer().also { body.writeTo(it) }.readUtf8()

    private val api: AdminApi = Proxy.newProxyInstance(AdminApi::class.java.classLoader, arrayOf(AdminApi::class.java)) { _, method, args ->
        when (method.name) {
            "uploadLimits" -> Response.success(
                UploadLimitsDto(maxFileUploads = 5, uploadMaxBytes = 1_000_000, postMaxBytes = 10_000_000, maxPageBytes = 1_000_000, uploadMaxFilesize = "1M")
            )
            "uploadPages" -> {
                @Suppress("UNCHECKED_CAST") val parts = args[1] as List<MultipartBody.Part>
                @Suppress("UNCHECKED_CAST") val fields = (args[2] as Map<String, RequestBody>).mapValues { text(it.value) }
                val names = parts.map { Regex("filename=\"([^\"]+)\"").find(it.headers!!["Content-Disposition"]!!)!!.groupValues[1] }
                calls += Call(names, fields)
                Response.success(PageUploadDto(written = names.size, pages = calls.sumOf { it.names.size }))
            }
            "toString" -> "fake"
            "hashCode" -> 0
            "equals" -> false
            else -> throw UnsupportedOperationException(method.name)
        }
    } as AdminApi

    @Test
    fun `twelve pages go in groups of four, in order, and the oversized one is reported`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val dir = File(context.cacheDir, "sayfalar").apply { mkdirs() }
        val uris = (12 downTo 1).map { n ->
            File(dir, "$n.jpg").apply { writeBytes(ByteArray(if (n == 7) 1_500_000 else 10_000) { 1 }) }
        }.map { Uri.fromFile(it) } + Uri.parse("file:///yok/olmayan.jpg")

        ClientLog.clear()
        val repository = AdminRepository(api, OkHttpClient(), context.contentResolver)
        val progress = mutableListOf<Pair<Int, Int>>()

        val result = repository.uploadPages(chapterId = 9, uris = uris, replace = true) { done, total -> progress += done to total }
        val data = (result as AppResult.Success).data

        // max_file_uploads = 5 → four files a request, 11 sendable pages.
        assertEquals(listOf(4, 4, 3), calls.map { it.names.size })
        assertEquals((1..12).filter { it != 7 }.map { "$it.jpg" }, calls.flatMap { it.names })
        // What went into each request is what it says it carries.
        calls.forEach { call -> assertEquals(call.names.joinToString(",") { "\"$it\"" }.let { "[$it]" }, call.fields["expected"]) }
        // Only the first request replaces the chapter's pages.
        assertEquals(listOf("true", "false", "false"), calls.map { it.fields["replace"] })
        // The two files that could not go are told to the server, once.
        assertTrue(calls[0].fields["client_skipped"].orEmpty().contains("7.jpg"))
        assertTrue(calls[0].fields["client_skipped"].orEmpty().contains("olmayan.jpg"))
        assertEquals(null, calls[1].fields["client_skipped"])

        assertEquals(11, data.written)
        val reasons = data.skipped.associate { it.name to it.reason }
        assertTrue(reasons.getValue("7.jpg"), reasons.getValue("7.jpg").contains("upload_max_filesize"))
        assertTrue(reasons.containsKey("olmayan.jpg"))
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        assertTrue(ClientLog.entries.value.any { it.label == "Sayfa yükleme raporu" && it.detail.contains("7.jpg") })
    }
}

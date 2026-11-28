package com.animeh.app.data.repository

import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.PublicApi
import com.animeh.app.data.remote.UserApi
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import java.io.IOException

/**
 * End-to-end HTTP wire & repository mapping tests for [ShortsLibraryRepository],
 * [ShortDownloadUrls], and [WatchEventSender] using [MockWebServer].
 */
class ShortsLibraryRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var publicApi: PublicApi
    private lateinit var userApi: UserApi
    private lateinit var adminApi: AdminApi
    private lateinit var changedFlow: MutableSharedFlow<Unit>
    private var changeCount = 0
    private lateinit var repo: ShortsLibraryRepository

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        publicApi = retrofit.create(PublicApi::class.java)
        userApi = retrofit.create(UserApi::class.java)
        adminApi = retrofit.create(AdminApi::class.java)
        changedFlow = MutableSharedFlow(extraBufferCapacity = 4)
        changeCount = 0
        repo = ShortsLibraryRepository(
            publicApi = publicApi,
            userApi = userApi,
            adminApi = adminApi,
            announceChange = {
                changeCount++
                changedFlow.tryEmit(Unit)
            },
            changed = changedFlow.asSharedFlow(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun pinTriggersChangeFlowAndMaps409PinLimit() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"pinned":true,"pinned_at":"2026-11-27 23:15:00","pinned_count":3}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .setBody("""{"code":"PIN_LIMIT","message":"En fazla 3 video sabitleyebilirsin.","data":{"status":409}}""")
        )

        val ok = repo.setPinned(shortId = 5L, pinned = true)
        assertTrue(ok is AppResult.Success)
        val data = (ok as AppResult.Success).data
        assertTrue(data.pinned)
        assertEquals(3, data.pinnedCount)
        assertEquals(1, changeCount)

        val req1 = server.takeRequest()
        assertEquals("POST", req1.method)
        assertEquals("/shorts/5/pin", req1.path)

        val limited = repo.setPinned(shortId = 6L, pinned = true)
        assertTrue(limited is AppResult.Failure)
        val err = (limited as AppResult.Failure).error
        assertTrue(err is AppError.Message)
        assertEquals("PIN_LIMIT", err.code)
        assertEquals(1, changeCount)
    }

    @Test
    fun collectionCrudSendsExpectedBodiesAndNotifiesChange() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody("""{"id":3,"user_id":7,"name":"Favoriler","is_public":true,"item_count":0,"created_at":"2026-11-27 23:16:00"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"collection_id":3,"short_id":5,"item_count":1}""")
        )

        val created = repo.createCollection("  Favoriler  ", isPublic = true)
        assertTrue(created is AppResult.Success)
        assertEquals("Favoriler", (created as AppResult.Success).data.name)
        assertEquals(1, changeCount)

        val createReq = server.takeRequest()
        assertEquals("POST", createReq.method)
        assertEquals("/me/shorts/collections", createReq.path)
        val createBody = createReq.body.readUtf8()
        assertTrue(createBody.contains(""""name":"Favoriler""""))
        assertTrue(createBody.contains(""""is_public":true"""))

        val added = repo.addCollectionItem(collectionId = 3L, shortId = 5L)
        assertTrue(added is AppResult.Success)
        assertEquals(1, (added as AppResult.Success).data.itemCount)
        assertEquals(2, changeCount)

        val addReq = server.takeRequest()
        assertEquals("POST", addReq.method)
        assertEquals("/me/shorts/collections/3/items/5", addReq.path)
    }

    @Test
    fun reportsSubmitAndResolveMapWireShapes() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody("""{"id":12,"target_kind":"short","target_id":5,"reason":"spam","note":"reklam","status":"open","created":true,"created_at":"2026-11-27 23:20:00"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"action":"remove","status":"removed","target_kind":"short","target_id":5,"closed_count":2}""")
        )

        val submitted = repo.reportShort(5L, "spam", "reklam")
        assertTrue(submitted is AppResult.Success)
        assertEquals(12L, (submitted as AppResult.Success).data.id)
        assertEquals(0, changeCount)

        val submitReq = server.takeRequest()
        assertEquals("POST", submitReq.method)
        assertEquals("/shorts/5/report", submitReq.path)

        val resolved = repo.resolveReport(12L, ShortsLibraryRepository.RESOLVE_REMOVE)
        assertTrue(resolved is AppResult.Success)
        assertEquals(2, (resolved as AppResult.Success).data.closedCount)
        assertEquals(1, changeCount)

        val resolveReq = server.takeRequest()
        assertEquals("POST", resolveReq.method)
        assertEquals("/admin/shorts/reports/12/resolve", resolveReq.path)
        assertTrue(resolveReq.body.readUtf8().contains(""""action":"remove""""))
    }

    @Test
    fun downloadUrlReturnsSignedAddressOrThrowsOnDownloadOff() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"url":"https://b2.test/signed.mp4?sig=1","expires_at":"2026-11-27 23:55:00"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"code":"DOWNLOAD_OFF","message":"İndirme kapalı.","data":{"status":403}}""")
        )

        val url = ShortsRepository.fetchDownloadUrl(publicApi, 9L)
        assertEquals("https://b2.test/signed.mp4?sig=1", url)
        assertEquals("/shorts/9/download", server.takeRequest().path)

        try {
            ShortsRepository.fetchDownloadUrl(publicApi, 10L)
            fail("403 DOWNLOAD_OFF istisna fırlatmalı")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }
    }

    @Test
    fun watchEventSenderPostsSnakeCaseBatchAndReturnsSuccessFlag() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"code":"ERR","message":"boom"}"""))

        val batch = listOf(WatchSample(shortId = 7L, watchedMs = 9500L, durationMs = 10000L, loops = 1))

        val sent = ShortsRepository.postWatchEvents(publicApi, batch)
        assertTrue(sent)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/shorts/events", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains(""""short_id":7"""))
        assertTrue(body.contains(""""watched_ms":9500"""))
        assertTrue(body.contains(""""duration_ms":10000"""))
        assertTrue(body.contains(""""loops":1"""))

        val failed = ShortsRepository.postWatchEvents(publicApi, batch)
        assertFalse(failed)
    }

    @Test
    fun myCollectionsPassesOptionalShortIdAndUserPlaylistsCallsPublicRoute() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"items":[{"id":1,"name":"A","contains":true},{"id":2,"name":"B","contains":false}]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"items":[{"id":1,"name":"A"}]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"items":[{"id":7,"name":"Seri","created_at":"2026-11-28 08:00:00"}]}""")
        )

        val withShort = repo.myCollections(shortId = 42L)
        assertTrue(withShort is AppResult.Success)
        val cols = (withShort as AppResult.Success).data
        assertEquals(2, cols.size)
        assertTrue(cols[0].contains)
        assertFalse(cols[1].contains)
        assertEquals("/me/shorts/collections?short_id=42", server.takeRequest().path)

        val plain = repo.myCollections()
        assertTrue(plain is AppResult.Success)
        assertEquals("/me/shorts/collections", server.takeRequest().path)

        val playlists = repo.userPlaylists(userId = 9L)
        assertTrue(playlists is AppResult.Success)
        val plItems = (playlists as AppResult.Success).data
        assertEquals(1, plItems.size)
        assertEquals(7L, plItems[0].id)
        assertEquals("Seri", plItems[0].name)
        assertEquals("/shorts/users/9/playlists", server.takeRequest().path)
    }
}

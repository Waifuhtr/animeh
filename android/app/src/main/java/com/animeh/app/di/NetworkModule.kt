package com.animeh.app.di

import android.content.Context
import android.webkit.WebSettings
import com.animeh.app.BuildConfig
import com.animeh.app.data.prefs.SessionStore
import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.AuthInterceptor
import com.animeh.app.data.local.LocalAccountData
import com.animeh.app.data.remote.PublicApi
import com.animeh.app.data.remote.ResilientDns
import com.animeh.app.data.remote.SlowOperationInterceptor
import com.animeh.app.data.remote.TokenAuthenticator
import com.animeh.app.data.remote.UserApi
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Provider
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun json(): Json = Json {
        // The backend gains fields; an app that rejects unknown ones breaks on
        // every deploy.
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        // Without this a field holding its default value is left out of the
        // body entirely, so uploading episode 1 omitted `episode` and the
        // server refused the request as a missing parameter. Optional fields
        // stay omitted regardless: they are nullable and hold null, which
        // `explicitNulls = false` drops.
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun sessionStore(@ApplicationContext context: Context): SessionStore = SessionStore(context)

    @Provides
    @Singleton
    fun settingsStore(@ApplicationContext context: Context): SettingsStore = SettingsStore(context)

    @Provides
    @Singleton
    @Named("http_cache")
    fun cache(@ApplicationContext context: Context): Cache =
        // 20 MB of catalog JSON and nothing else; images have their own cache
        // in Coil, and video is never cached here.
        Cache(context.cacheDir.resolve("http"), 20L * 1024 * 1024)

    /** The resolver every client shares; see [ResilientDns]. */
    @Provides
    @Singleton
    fun dns(): ResilientDns = ResilientDns.shared

    @Provides
    @Singleton
    @Named("base_client")
    fun baseClient(@Named("http_cache") cache: Cache, dns: ResilientDns): OkHttpClient =
        OkHttpClient.Builder()
            .cache(cache)
            .dns(dns)
            // Per address tried, not per request: with IPv4 listed first a
            // dead route costs this once before the next address is tried,
            // so it is shorter than it was. The read timeout stays generous:
            // a slow answer is still an answer.
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    /**
     * The client ad requests go out on.
     *
     * No cache at all, which is the point rather than an omission. An ad
     * request exists to get a *different* answer every time; a stored one
     * would show the same creative all evening and be counted once.
     *
     * And far less patience than the rest of the app. Everywhere else a slow
     * answer is still worth waiting for, because it is the thing the viewer
     * asked for. Here the viewer asked for an episode and is being held at an
     * interruption: an ad that takes eight seconds to arrive has cost more
     * than it earns, so the request is abandoned and the episode carries on.
     */
    @Provides
    @Singleton
    @Named("ad_client")
    fun adClient(
        @ApplicationContext context: Context,
        @Named("base_client") base: OkHttpClient,
    ): OkHttpClient {
        // The phone's own browser identity, not OkHttp's. The network tells
        // its users apart by address and User-Agent, and `okhttp/4.12.0` is
        // the same string on every install: behind a carrier's shared address
        // a whole city looked like one viewer and shared one frequency cap,
        // and a non-browser agent was answered with nothing at all. Read
        // lazily because the first call starts WebView, which is not free, and
        // never on the main thread — the interceptor runs on OkHttp's.
        val agent by lazy {
            runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
                ?: System.getProperty("http.agent")
                ?: ""
        }

        return base.newBuilder()
            .cache(null)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(
                    if (agent.isBlank()) request
                    else request.newBuilder().header("User-Agent", agent).build()
                )
            }
            .build()
    }

    /**
     * The client artwork is fetched with.
     *
     * Its own dispatcher and connection pool rather than the shared ones.
     * Posters, the catalog API and the video stream all went through a single
     * OkHttp instance, and OkHttp allows five concurrent connections per host:
     * a screenful of covers competed for that budget with the request that
     * draws the screen, and with the episode being streamed.
     *
     * No response cache either. Coil keeps its own 150MB disk cache of exactly
     * these bytes, so running them through the shared 20MB one stored every
     * poster twice and evicted the catalog JSON that cache exists for.
     */
    @Provides
    @Singleton
    @Named("image_client")
    fun imageClient(@Named("base_client") base: OkHttpClient): OkHttpClient =
        base.newBuilder()
            .cache(null)
            // newBuilder() carries the originals over, so both have to be
            // replaced by name for the separation to be real.
            .dispatcher(Dispatcher())
            .connectionPool(ConnectionPool())
            .build()

    /**
     * The client the refresh call uses: no authenticator, so a failing refresh
     * cannot recurse into refreshing itself.
     */
    @Provides
    @Singleton
    @Named("refresh_client")
    fun refreshClient(
        @Named("base_client") base: OkHttpClient,
        authInterceptor: AuthInterceptor,
    ): OkHttpClient = base.newBuilder()
        .addInterceptor(authInterceptor)
        .build()

    @Provides
    @Singleton
    @Named("api_client")
    fun apiClient(
        @Named("base_client") base: OkHttpClient,
        authInterceptor: AuthInterceptor,
        authenticator: TokenAuthenticator,
    ): OkHttpClient = base.newBuilder()
        .addInterceptor(authInterceptor)
        // A write that succeeded tells every open list it is out of date.
        .addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (response.isSuccessful) {
                com.animeh.app.core.DataChanges.kindFor(request.method, request.url.encodedPath)
                    ?.let(com.animeh.app.core.DataChanges::notify)
            }
            response
        }
        // Copying and importing answer once for a whole batch of downloads and
        // uploads; thirty seconds is the right patience for a catalogue page
        // and the wrong one for those.
        .addInterceptor(SlowOperationInterceptor())
        .authenticator(authenticator)
        .apply {
            if (BuildConfig.DEBUG) {
                // BASIC, not BODY: a body log would print the access token in
                // every login response into logcat.
                addInterceptor(
                    HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
                )
            }
        }
        .build()

    @Provides
    @Singleton
    fun authInterceptor(
        sessionStore: SessionStore,
        settingsStore: SettingsStore,
    ): AuthInterceptor = AuthInterceptor(sessionStore, settingsStore)

    @Provides
    @Singleton
    fun tokenAuthenticator(
        sessionStore: SessionStore,
        refreshApi: Provider<PublicApi>,
        localData: Provider<LocalAccountData>,
    ): TokenAuthenticator = TokenAuthenticator(sessionStore, refreshApi, localData)

    @Provides
    @Singleton
    @Named("api_retrofit")
    fun retrofit(@Named("api_client") client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            // A placeholder: AuthInterceptor rewrites every request onto the
            // address the user has configured, so the backend can move without
            // rebuilding the object graph.
            .baseUrl(AuthInterceptor.PLACEHOLDER_BASE)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun publicApi(@Named("refresh_client") client: OkHttpClient, json: Json): PublicApi =
        Retrofit.Builder()
            .baseUrl(AuthInterceptor.PLACEHOLDER_BASE)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(PublicApi::class.java)

    @Provides
    @Singleton
    fun userApi(@Named("api_retrofit") retrofit: Retrofit): UserApi =
        retrofit.create(UserApi::class.java)

    @Provides
    @Singleton
    fun adminApi(@Named("api_retrofit") retrofit: Retrofit): AdminApi =
        retrofit.create(AdminApi::class.java)
}

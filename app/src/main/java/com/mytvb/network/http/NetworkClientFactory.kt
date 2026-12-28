package com.mytvb.network.http

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.ExclusionStrategy
import com.google.gson.FieldAttributes
import com.mytvb.BuildConfig
import com.mytvb.model.adapter.FlexibleIntAdapter
import com.mytvb.model.adapter.FlexibleLongAdapter
import com.mytvb.network.interceptor.DeflateInterceptor
import com.mytvb.network.interceptor.TvLoginInterceptor
import com.mytvb.network.interceptor.HeaderInterceptor
import com.mytvb.network.cookie.CookieManager
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object NetworkClientFactory {

    private const val HTTP_CACHE_SIZE = 64L * 1024 * 1024

    fun createOkHttpClient(
        cookieManager: CookieManager,
        userAgentProvider: () -> String,
        acceptLanguageProvider: () -> String,
        cacheDir: File? = null,
        ipv4OnlyEnabled: () -> Boolean = { true },
        deviceBuvidProvider: () -> String = { "" }
    ): OkHttpClient {
        val builder = SharedHttpClientPool.newBuilder()
            .cookieJar(cookieManager)
            .dns(SharedHttpClientPool.ipv4OnlyDns(ipv4OnlyEnabled))
            .addInterceptor(com.mytvb.network.interceptor.NetworkDiagnosticsInterceptor())
            .addInterceptor(com.mytvb.network.interceptor.SessionScopeInterceptor())
            .addInterceptor(cookieManager.sessionGuard)
            .addNetworkInterceptor(com.mytvb.network.interceptor.SessionScopeResponseInterceptor())
            .addInterceptor(
                HeaderInterceptor(
                    userAgentProvider = userAgentProvider,
                    acceptLanguageProvider = acceptLanguageProvider
                )
            )
            .addInterceptor(TvLoginInterceptor(deviceBuvidProvider))
            .addInterceptor(DeflateInterceptor())
            .retryOnConnectionFailure(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)

        if (BuildConfig.DEBUG) {
            builder.eventListenerFactory(DebugNetworkEventListener.Factory())
        }

        if (cacheDir != null) {
            val httpCacheDir = File(cacheDir, "http_cache")
            builder.cache(Cache(httpCacheDir, HTTP_CACHE_SIZE))
        }

        return builder.build()
    }

    @Volatile
    private var cachedGson: Gson? = null

    fun createGson(): Gson {
        cachedGson?.let { return it }
        synchronized(this) {
            cachedGson?.let { return it }
            return GsonBuilder()
                .registerTypeAdapter(Long::class.javaPrimitiveType, FlexibleLongAdapter())
                .registerTypeAdapter(Long::class.javaObjectType, FlexibleLongAdapter())
                .registerTypeAdapter(Int::class.javaPrimitiveType, FlexibleIntAdapter())
                .registerTypeAdapter(Int::class.javaObjectType, FlexibleIntAdapter())
                .addSerializationExclusionStrategy(LazyExclusionStrategy)
                .addDeserializationExclusionStrategy(LazyExclusionStrategy)
                .create()
                .also { cachedGson = it }
        }
    }

    fun createRetrofit(
        baseUrl: String,
        client: OkHttpClient,
        gson: Gson
    ): Retrofit {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    private object LazyExclusionStrategy : ExclusionStrategy {
        override fun shouldSkipField(f: FieldAttributes): Boolean {
            return f.declaredType == Lazy::class.java
        }
        override fun shouldSkipClass(clazz: Class<*>): Boolean {
            return clazz == Lazy::class.java
        }
    }
}

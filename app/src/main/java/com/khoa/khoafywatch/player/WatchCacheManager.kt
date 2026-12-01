package com.khoa.khoafywatch.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.khoa.khoafywatch.data.WatchPrefsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
object WatchCacheManager {

    @Volatile
    private var simpleCache: SimpleCache? = null

    val sharedOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun getCache(context: Context): SimpleCache {
        return simpleCache ?: synchronized(this) {
            simpleCache ?: run {
                val appCtx = context.applicationContext
                val maxMb = runCatching { WatchPrefsStore(appCtx).loadSettings().cacheMaxMb }.getOrDefault(256)
                val cacheDir = File(appCtx.cacheDir, "khoafy_watch_audio_cache")
                val evictor = LeastRecentlyUsedCacheEvictor(maxMb.toLong() * 1024L * 1024L)
                val dbProvider = StandaloneDatabaseProvider(appCtx)
                SimpleCache(cacheDir, evictor, dbProvider).also { simpleCache = it }
            }
        }
    }

    fun buildCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        val upstream = OkHttpDataSource.Factory(sharedOkHttpClient)
            .setUserAgent("KhoaFyWatch/1.0 (Android)")
        return CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun cacheKey(songId: String, bitrateKbps: Int): String = "kw_v1_${songId}_${bitrateKbps}"

    fun getCacheSizeBytes(context: Context): Long =
        runCatching { getCache(context).cacheSpace }.getOrDefault(0L)

    fun clearCache(context: Context) {
        runCatching {
            val cache = getCache(context)
            cache.keys.toList().forEach { cache.removeResource(it) }
        }
    }

    suspend fun downloadFullTrack(context: Context, streamUrl: String, key: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val ds = buildCacheDataSourceFactory(context).createDataSourceForDownloading()
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(streamUrl))
                    .setKey(key)
                    .setPosition(0L)
                    .setLength(C.LENGTH_UNSET.toLong())
                    .build()
                CacheWriter(ds, spec, null, null).cache()
                true
            }.getOrDefault(false)
        }
}

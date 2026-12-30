package com.alti.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class ElevationResult(
    val elevationMeters: Double,
    val providerName: String,
    val fetchedAtMillis: Long
)

interface ElevationRepository {
    suspend fun fetchElevation(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false
    ): ElevationResult
}

/**
 * 公开 DEM 地形高程仓储：
 * - 主源：Open-Meteo Copernicus 90m DEM（免 Key、全球覆盖）
 * - 备用源：Open-Elevation 自动降级
 * - 内置 40m 空间缓存 + 10 分钟 TTL
 */
class RemoteElevationRepository(
    private val cacheRadiusMeters: Double = 40.0,
    private val cacheTtlMillis: Long = 10 * 60 * 1000L,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val httpGet: suspend (String) -> String = ::defaultHttpGet
) : ElevationRepository {

    private data class CacheEntry(
        val latitude: Double,
        val longitude: Double,
        val result: ElevationResult
    )

    private val mutex = Mutex()
    private val cache = ArrayDeque<CacheEntry>()

    override suspend fun fetchElevation(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean
    ): ElevationResult {
        val now = nowProvider()
        if (!forceRefresh) {
            findCached(latitude, longitude, now)?.let { return it }
        }

        val primaryError = try {
            val result = fetchOpenMeteo(latitude, longitude, now)
            putCache(latitude, longitude, result)
            return result
        } catch (e: Exception) {
            e
        }

        return try {
            val fallback = fetchOpenElevation(latitude, longitude, now)
            putCache(latitude, longitude, fallback)
            fallback
        } catch (fallbackError: Exception) {
            throw IOException(
                "无法获取地形高程：${primaryError.message ?: fallbackError.message ?: "网络异常"}",
                primaryError
            )
        }
    }

    private suspend fun fetchOpenMeteo(
        latitude: Double,
        longitude: Double,
        now: Long
    ): ElevationResult {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/elevation?latitude=%.6f&longitude=%.6f",
            latitude,
            longitude
        )
        val body = httpGet(url)
        val json = JSONObject(body)
        val array = json.optJSONArray("elevation")
            ?: throw IOException("Open-Meteo 未返回高程数组")
        if (array.length() == 0) throw IOException("Open-Meteo 高程结果为空")
        val meters = array.getDouble(0)
        if (!meters.isFinite()) throw IOException("高程数值无效")
        return ElevationResult(
            elevationMeters = meters,
            providerName = "Open-Meteo DEM",
            fetchedAtMillis = now
        )
    }

    private suspend fun fetchOpenElevation(
        latitude: Double,
        longitude: Double,
        now: Long
    ): ElevationResult {
        val url = String.format(
            Locale.US,
            "https://api.open-elevation.com/api/v1/lookup?locations=%.6f,%.6f",
            latitude,
            longitude
        )
        val body = httpGet(url)
        val json = JSONObject(body)
        val results = json.optJSONArray("results")
            ?: throw IOException("Open-Elevation 未返回结果")
        if (results.length() == 0) throw IOException("Open-Elevation 结果为空")
        val meters = results.getJSONObject(0).getDouble("elevation")
        if (!meters.isFinite()) throw IOException("高程数值无效")
        return ElevationResult(
            elevationMeters = meters,
            providerName = "Open-Elevation",
            fetchedAtMillis = now
        )
    }

    private suspend fun findCached(lat: Double, lon: Double, now: Long): ElevationResult? =
        mutex.withLock {
            cache.removeAll { now - it.result.fetchedAtMillis > cacheTtlMillis }
            cache.firstOrNull { entry ->
                AltitudeMath.distanceMeters(entry.latitude, entry.longitude, lat, lon) <= cacheRadiusMeters
            }?.result
        }

    private suspend fun putCache(lat: Double, lon: Double, result: ElevationResult) =
        mutex.withLock {
            cache.addFirst(CacheEntry(lat, lon, result))
            while (cache.size > 40) {
                cache.removeLast()
            }
        }

    companion object {
        private suspend fun defaultHttpGet(urlString: String): String = withContext(Dispatchers.IO) {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Alti-Android/1.0")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IOException("HTTP $code")
                }
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }
}

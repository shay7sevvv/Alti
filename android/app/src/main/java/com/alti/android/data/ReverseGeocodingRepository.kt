package com.alti.android.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

interface ReverseGeocodingRepository {
    suspend fun resolvePlaceName(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false
    ): String?
}

/**
 * 纯函数中文地名格式化器：
 * - 自动处理国内直辖市去重（如 上海市 + 上海市 -> 上海市；上海市 + 浦东新区 -> 上海市 · 浦东新区）
 * - 标准省市区组合为简洁 2 段式（如 杭州市 · 西湖区），绝不冗余溢出水印
 * - 完整支持 OpenStreetMap Nominatim JSON 与 Android Address 解析
 */
object PlaceNameFormatter {

    private val directMunicipalities = setOf(
        "北京市", "上海市", "天津市", "重庆市",
        "北京", "上海", "天津", "重庆",
        "香港特别行政区", "香港", "澳门特别行政区", "澳门"
    )

    fun formatChinese(
        state: String?,
        city: String?,
        district: String?,
        town: String? = null,
        country: String? = null,
        fallbackName: String? = null
    ): String? {
        val s = state?.trim()?.takeIf { it.isNotEmpty() }
        val c = city?.trim()?.takeIf { it.isNotEmpty() }
        val d = district?.trim()?.takeIf { it.isNotEmpty() }
        val t = town?.trim()?.takeIf { it.isNotEmpty() }
        val co = country?.trim()?.takeIf { it.isNotEmpty() }
        val fb = fallbackName?.trim()?.takeIf { it.isNotEmpty() }

        // 直辖市/特别行政区（如 Nominatim 会把 浦东新区 放在 city，把 上海市 放在 state）
        if (s != null && isDirectMunicipality(s)) {
            val sub = firstDistinct(s, d, c, t)
            return joinDistinct(s, sub)
        }
        if (c != null && isDirectMunicipality(c)) {
            val sub = firstDistinct(c, d, t)
            return joinDistinct(c, sub)
        }

        // 标准城市 + 区县
        if (c != null) {
            val sub = firstDistinct(c, d, t)
            return if (sub != null) {
                joinDistinct(c, sub)
            } else {
                joinDistinct(s, c) ?: joinDistinct(c, co)
            }
        }

        // 无市级时：省/州 + 区县/镇
        if (s != null) {
            val sub = firstDistinct(s, d, t, fb)
            return joinDistinct(s, sub)
        }

        // 兜底：区县 / 名称 + 国家
        return joinDistinct(d ?: t ?: fb, co)
    }

    fun parseNominatimJson(jsonBody: String): String? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val address = root.optJSONObject("address")
        val fallbackName = root.optString("name", "").takeIf { it.isNotBlank() }
        if (address == null) return fallbackName

        val state = address.optNonBlank("state", "province", "region")
        val city = address.optNonBlank("city", "municipality")
        val district = address.optNonBlank("city_district", "district", "county", "borough")
        val town = address.optNonBlank("suburb", "town", "village", "hamlet", "neighbourhood")
        val country = address.optNonBlank("country")

        return formatChinese(
            state = state,
            city = city,
            district = district,
            town = town,
            country = country,
            fallbackName = fallbackName
        )
    }

    private fun isDirectMunicipality(name: String): Boolean {
        return name in directMunicipalities
    }

    private fun firstDistinct(primary: String, vararg candidates: String?): String? {
        return candidates.firstOrNull { candidate ->
            !candidate.isNullOrBlank() && !isSamePlace(primary, candidate)
        }
    }

    private fun joinDistinct(first: String?, second: String?): String? {
        val a = first?.trim()?.takeIf { it.isNotEmpty() }
        val b = second?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            a != null && b != null && !isSamePlace(a, b) -> "$a · $b"
            a != null -> a
            b != null -> b
            else -> null
        }
    }

    private fun isSamePlace(a: String, b: String): Boolean {
        val normA = a.removeSuffix("市").removeSuffix("省")
        val normB = b.removeSuffix("市").removeSuffix("省")
        return a.equals(b, ignoreCase = true) || normA.equals(normB, ignoreCase = true)
    }

    private fun JSONObject.optNonBlank(vararg keys: String): String? {
        for (key in keys) {
            val value = optString(key, "").trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }
}

/**
 * 双通道省电逆地理编码仓储：
 * - 150 m / 30 分钟空间缓存，不重复联网、零后台轮询；
 * - 优先系统 Geocoder（限时 3.5 秒，避免无 GMS 机型阻塞），失败或返回空时自动切换 OpenStreetMap Nominatim 免 Key 兜底。
 */
class AndroidReverseGeocodingRepository(
    context: Context
) : ReverseGeocodingRepository {

    private val appContext = context.applicationContext

    @Volatile
    private var cachedLat: Double? = null

    @Volatile
    private var cachedLon: Double? = null

    @Volatile
    private var cachedName: String? = null

    @Volatile
    private var cachedAtMillis: Long = 0L

    override suspend fun resolvePlaceName(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean
    ): String? {
        val now = System.currentTimeMillis()
        val prevLat = cachedLat
        val prevLon = cachedLon
        val prevName = cachedName
        if (!forceRefresh && prevLat != null && prevLon != null && prevName != null &&
            (now - cachedAtMillis) < CACHE_TTL_MS &&
            AltitudeMath.distanceMeters(prevLat, prevLon, latitude, longitude) < CACHE_DISTANCE_METERS
        ) {
            return prevName
        }

        val resolved = withContext(Dispatchers.IO) {
            querySystemGeocoder(latitude, longitude)
                ?: queryNominatim(latitude, longitude)
        }

        if (!resolved.isNullOrBlank()) {
            cachedLat = latitude
            cachedLon = longitude
            cachedName = resolved
            cachedAtMillis = now
        }
        return resolved ?: prevName
    }

    private suspend fun querySystemGeocoder(latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(appContext, Locale.CHINA)
        val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(3_500L) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull())
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        })
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } else {
            runCatching {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
            }.getOrNull()
        }

        return address?.let {
            PlaceNameFormatter.formatChinese(
                state = it.adminArea,
                city = it.locality,
                district = it.subLocality ?: it.subAdminArea,
                town = it.thoroughfare,
                country = it.countryName,
                fallbackName = it.featureName
            )
        }
    }

    private fun queryNominatim(latitude: Double, longitude: Double): String? {
        return runCatching {
            val urlStr = String.format(
                Locale.US,
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.6f&lon=%.6f&accept-language=zh-CN&zoom=14",
                latitude,
                longitude
            )
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("User-Agent", "Alti/1.3.0 (Android Altimeter)")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                PlaceNameFormatter.parseNominatimJson(body)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    companion object {
        private const val CACHE_DISTANCE_METERS = 150.0
        private const val CACHE_TTL_MS = 30 * 60 * 1000L
    }
}

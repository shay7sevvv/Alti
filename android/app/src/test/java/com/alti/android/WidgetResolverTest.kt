package com.alti.android

import com.alti.android.data.ElevationRepository
import com.alti.android.data.ElevationResult
import com.alti.android.model.AltitudeSource
import com.alti.android.model.AltitudeUnit
import com.alti.android.widget.WidgetAltitudeResolver
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class WidgetResolverTest {
    @Test
    fun singleShotIndoorWeakGpsUsesTerrainDem() = runTest {
        val repo = object : ElevationRepository {
            override suspend fun fetchElevation(latitude: Double, longitude: Double, forceRefresh: Boolean) =
                ElevationResult(7.0, "Open-Meteo DEM", 2000L)
        }

        val cache = WidgetAltitudeResolver.resolveSingleShot(
            latitude = 31.1572,
            longitude = 121.4864,
            gpsAltitudeMeters = 14.5,
            gpsVerticalAccuracyMeters = 73.0,
            unit = AltitudeUnit.METERS,
            elevationRepository = repo,
            nowMillis = 2000L
        )

        assertEquals(7.0, cache.altitudeMeters!!, 0.01)
        assertEquals(AltitudeSource.TERRAIN_FALLBACK.title, cache.sourceTitle)
        assertEquals("7 m", cache.formattedAltitude())
        assertEquals("±10 m", cache.formattedAccuracy())
    }

    @Test
    fun singleShotOutdoorStrongGpsUsesSatelliteDirectlyWithoutNetwork() = runTest {
        var demCalled = false
        val repo = object : ElevationRepository {
            override suspend fun fetchElevation(latitude: Double, longitude: Double, forceRefresh: Boolean): ElevationResult {
                demCalled = true
                throw IOException("Should not be called")
            }
        }

        val cache = WidgetAltitudeResolver.resolveSingleShot(
            latitude = 39.9912,
            longitude = 116.1886,
            gpsAltitudeMeters = 557.4,
            gpsVerticalAccuracyMeters = 5.2,
            unit = AltitudeUnit.METERS,
            elevationRepository = repo,
            nowMillis = 3000L
        )

        assertEquals(false, demCalled)
        assertEquals(557.4, cache.altitudeMeters!!, 0.01)
        assertEquals(AltitudeSource.GPS_ONLY.title, cache.sourceTitle)
        assertEquals("557 m", cache.formattedAltitude())
        assertEquals("±5.2 m", cache.formattedAccuracy())
    }

    @Test
    fun singleShotOfflineWeakGpsFallsBackGracefully() = runTest {
        val repo = object : ElevationRepository {
            override suspend fun fetchElevation(latitude: Double, longitude: Double, forceRefresh: Boolean): ElevationResult {
                throw IOException("Offline")
            }
        }

        val cache = WidgetAltitudeResolver.resolveSingleShot(
            latitude = 31.1572,
            longitude = 121.4864,
            gpsAltitudeMeters = 18.0,
            gpsVerticalAccuracyMeters = 60.0,
            unit = AltitudeUnit.FEET,
            elevationRepository = repo,
            nowMillis = 4000L
        )

        assertEquals(18.0, cache.altitudeMeters!!, 0.01)
        assertEquals("59 ft", cache.formattedAltitude())
        assertEquals("59", cache.formattedNumber())
        assertEquals("卫星海拔", cache.widgetBadgeTitle())
        assertEquals("信号较弱", cache.statusNote)
    }

    @Test
    fun widgetBadgeAndCompactAccuracyFormatFriendlily() = runTest {
        val repo = object : ElevationRepository {
            override suspend fun fetchElevation(latitude: Double, longitude: Double, forceRefresh: Boolean) =
                ElevationResult(1248.0, "Open-Meteo DEM", 5000L)
        }
        val cache = WidgetAltitudeResolver.resolveSingleShot(
            latitude = 31.1572,
            longitude = 121.4864,
            gpsAltitudeMeters = null,
            gpsVerticalAccuracyMeters = null,
            unit = AltitudeUnit.METERS,
            elevationRepository = repo,
            nowMillis = 5000L
        )
        assertEquals("1,248", cache.formattedNumber())
        assertEquals("地形海拔", cache.widgetBadgeTitle())
        assertEquals("±10m", cache.formattedCompactAccuracy())
    }
}

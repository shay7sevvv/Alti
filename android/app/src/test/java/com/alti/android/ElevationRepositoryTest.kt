package com.alti.android

import com.alti.android.data.RemoteElevationRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class ElevationRepositoryTest {
    @Test
    fun openMeteoPrimarySuccessAndSpatialCacheHit() = runTest {
        var calls = 0
        val repo = RemoteElevationRepository(
            cacheRadiusMeters = 50.0,
            cacheTtlMillis = 600_000L,
            nowProvider = { 1_000_000L },
            httpGet = {
                calls++
                """{"elevation":[556.5]}"""
            }
        )

        val first = repo.fetchElevation(39.9912, 116.1886, forceRefresh = false)
        assertEquals(556.5, first.elevationMeters, 0.01)
        assertEquals("Open-Meteo DEM", first.providerName)

        // ~11m away -> should hit spatial cache
        val second = repo.fetchElevation(39.9913, 116.1886, forceRefresh = false)
        assertEquals(556.5, second.elevationMeters, 0.01)
        assertEquals(1, calls)
    }

    @Test
    fun fallsBackToOpenElevationOnPrimaryFailure() = runTest {
        val repo = RemoteElevationRepository(
            httpGet = { url ->
                if (url.contains("open-meteo.com")) {
                    throw IOException("HTTP 503")
                }
                """{"results":[{"latitude":39.9912,"longitude":116.1886,"elevation":558.2}]}"""
            }
        )

        val res = repo.fetchElevation(39.9912, 116.1886, forceRefresh = true)
        assertEquals(558.2, res.elevationMeters, 0.01)
        assertEquals("Open-Elevation", res.providerName)
    }
}

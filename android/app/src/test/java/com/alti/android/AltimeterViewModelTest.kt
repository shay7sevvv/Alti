package com.alti.android

import com.alti.android.data.AltitudeMath
import com.alti.android.data.AndroidLocationReading
import com.alti.android.data.ElevationRepository
import com.alti.android.data.ElevationResult
import com.alti.android.model.AltitudeSnapshot
import com.alti.android.model.AltitudeSource
import com.alti.android.ui.AltimeterViewModel
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AltimeterViewModelTest {
    @Test
    fun barometerFusionTracksClimbAfterManualCalibration() {
        val repo = object : ElevationRepository {
            override suspend fun fetchElevation(latitude: Double, longitude: Double, forceRefresh: Boolean) =
                ElevationResult(500.0, "Stub", 0L)
        }
        val vm = AltimeterViewModel(
            elevationRepository = repo,
            nowProvider = { 1000L },
            ioDispatcher = Dispatchers.Unconfined
        )

        vm.onPressureUpdate(955.0)
        vm.calibrateManually(520.0)
        assertEquals(520.0, vm.uiState.value.snapshot.displayAltitudeMeters!!, 0.05)
        assertEquals(AltitudeSource.FUSED_BAROMETER, vm.uiState.value.snapshot.source)

        val startStdAlt = AltitudeMath.barometricAltitudeMeters(955.0)!!
        val nextStdAlt = AltitudeMath.barometricAltitudeMeters(953.5)!!
        val expectedClimb = nextStdAlt - startStdAlt

        vm.onPressureUpdate(953.5)
        assertEquals(520.0 + expectedClimb, vm.uiState.value.snapshot.displayAltitudeMeters!!, 0.05)
        assertEquals(expectedClimb, vm.uiState.value.snapshot.barometricRelativeDeltaMeters!!, 0.05)
    }

    @Test
    fun indoorWeakGpsPrefersStableTerrainDemAndHidesBogusAgl() {
        val repo = object : ElevationRepository {
            override suspend fun fetchElevation(latitude: Double, longitude: Double, forceRefresh: Boolean) =
                ElevationResult(4.0, "Open-Meteo DEM", 1000L)
        }
        val vm = AltimeterViewModel(
            elevationRepository = repo,
            nowProvider = { 1000L },
            ioDispatcher = Dispatchers.Unconfined
        )

        // Simulate noisy indoor GPS (±101m) with no barometer
        vm.onLocationUpdate(
            AndroidLocationReading(
                latitude = 31.1572,
                longitude = 121.4864,
                altitudeMeters = 13.2,
                verticalAccuracyMeters = 101.0,
                horizontalAccuracyMeters = 25.0,
                timestampMillis = 1000L
            )
        )

        val snap = vm.uiState.value.snapshot
        assertEquals(AltitudeSource.TERRAIN_FALLBACK, snap.source)
        assertEquals(4.0, snap.displayAltitudeMeters!!, 0.01)
        assertTrue(snap.isIndoorTerrainFallback)
        assertNull(snap.heightAboveGroundMeters)
    }

    @Test
    fun heightAboveGroundOnlyShownWhenAccuracyIsTrustworthy() {
        val reliable = AltitudeSnapshot(
            displayAltitudeMeters = 152.0,
            source = AltitudeSource.FUSED_BAROMETER,
            verticalAccuracyMeters = 3.5,
            terrainElevationMeters = 100.0
        )
        assertEquals(52.0, reliable.heightAboveGroundMeters!!, 0.01)

        val noisy = AltitudeSnapshot(
            displayAltitudeMeters = 13.2,
            source = AltitudeSource.GPS_ONLY,
            verticalAccuracyMeters = 101.0,
            terrainElevationMeters = 4.0
        )
        assertNull(noisy.heightAboveGroundMeters)
    }
}

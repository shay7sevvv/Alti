package com.alti.android

import com.alti.android.data.AltitudeMath
import com.alti.android.data.ElevationRepository
import com.alti.android.data.ElevationResult
import com.alti.android.model.AltitudeSnapshot
import com.alti.android.model.AltitudeSource
import com.alti.android.ui.AltimeterViewModel
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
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

        // Start at 955.0 hPa, calibrate manually to 520.0 m
        vm.onPressureUpdate(955.0)
        vm.calibrateManually(520.0)
        assertEquals(520.0, vm.uiState.value.snapshot.displayAltitudeMeters!!, 0.05)
        assertEquals(AltitudeSource.FUSED_BAROMETER, vm.uiState.value.snapshot.source)

        // Pressure drops -> higher altitude; compute expected delta via AltitudeMath
        val startStdAlt = AltitudeMath.barometricAltitudeMeters(955.0)!!
        val nextStdAlt = AltitudeMath.barometricAltitudeMeters(953.5)!!
        val expectedClimb = nextStdAlt - startStdAlt

        vm.onPressureUpdate(953.5)
        assertEquals(520.0 + expectedClimb, vm.uiState.value.snapshot.displayAltitudeMeters!!, 0.05)
        assertEquals(expectedClimb, vm.uiState.value.snapshot.barometricRelativeDeltaMeters!!, 0.05)
    }

    @Test
    fun heightAboveGroundCalculation() {
        val snap = AltitudeSnapshot(
            displayAltitudeMeters = 152.0,
            terrainElevationMeters = 100.0
        )
        assertEquals(52.0, snap.heightAboveGroundMeters!!, 0.01)
    }
}

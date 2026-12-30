package com.alti.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alti.android.data.AltitudeMath
import com.alti.android.data.AndroidLocationReading
import com.alti.android.data.ElevationRepository
import com.alti.android.data.RemoteElevationRepository
import com.alti.android.model.AltitudeSnapshot
import com.alti.android.model.AltitudeSource
import com.alti.android.model.AltitudeUnit
import com.alti.android.model.CalibrationMethod
import com.alti.android.model.CalibrationState
import com.alti.android.model.CoordinateFormat
import com.alti.android.model.PinElevationQuery
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TerrainMapLayer(val label: String) {
    TOPO("地形"),
    SATELLITE("卫星"),
    DARK("暗色")
}

data class AltimeterUiState(
    val snapshot: AltitudeSnapshot = AltitudeSnapshot(),
    val calibration: CalibrationState? = null,
    val unit: AltitudeUnit = AltitudeUnit.METERS,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DMS,
    val hasLocationPermission: Boolean = false,
    val isFetchingTerrain: Boolean = false,
    val terrainError: String? = null,
    val inspectedPin: PinElevationQuery? = null,
    val isInspectingPin: Boolean = false,
    val pinError: String? = null,
    val mapLayer: TerrainMapLayer = TerrainMapLayer.TOPO
) {
    val effectiveSeaLevelPressureHPa: Double
        get() {
            calibration?.let { return it.seaLevelPressureHPa }
            val pressure = snapshot.pressureHPa
            val altitude = snapshot.displayAltitudeMeters
            if (pressure != null && altitude != null) {
                AltitudeMath.inferredSeaLevelPressureHPa(pressure, altitude)?.let { return it }
            }
            return CalibrationState.STANDARD_QNH_HPA
        }
}

class AltimeterViewModel(
    private val elevationRepository: ElevationRepository = RemoteElevationRepository(),
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(AltimeterUiState())
    val uiState: StateFlow<AltimeterUiState> = _uiState.asStateFlow()

    private var smoothedGpsAltitude: Double? = null
    private var sessionStartPressureAltitude: Double? = null
    private var latestStandardPressureAltitude: Double? = null
    private var lastTerrainQueryCoord: Pair<Double, Double>? = null
    private var hasManualCalibration = false

    private var terrainJob: Job? = null
    private var pinJob: Job? = null

    fun setLocationPermission(granted: Boolean) {
        _uiState.update { it.copy(hasLocationPermission = granted) }
    }

    fun setBarometerHardware(available: Boolean) {
        _uiState.update {
            it.copy(snapshot = it.snapshot.copy(hasBarometerHardware = available))
        }
    }

    fun setUnit(unit: AltitudeUnit) {
        _uiState.update { it.copy(unit = unit) }
    }

    fun toggleCoordinateFormat() {
        _uiState.update {
            val next = if (it.coordinateFormat == CoordinateFormat.DMS) {
                CoordinateFormat.DECIMAL
            } else {
                CoordinateFormat.DMS
            }
            it.copy(coordinateFormat = next)
        }
    }

    fun setMapLayer(layer: TerrainMapLayer) {
        _uiState.update { it.copy(mapLayer = layer) }
    }

    fun onHeadingUpdate(degrees: Double) {
        _uiState.update {
            it.copy(snapshot = it.snapshot.copy(headingDegrees = degrees))
        }
    }

    fun onLocationUpdate(reading: AndroidLocationReading) {
        val currentState = _uiState.value
        val validVertical = reading.altitudeMeters != null &&
            (reading.verticalAccuracyMeters ?: -1.0) >= 0.0

        val filteredGps = if (validVertical) {
            val alpha = AltitudeMath.adaptiveGpsAlpha(reading.verticalAccuracyMeters)
            val smoothed = AltitudeMath.lowPassFilter(smoothedGpsAltitude, reading.altitudeMeters!!, alpha)
            val stabilized = AltitudeMath.stabilizeWithDeadband(smoothedGpsAltitude, smoothed, deadbandMeters = 0.6)
            smoothedGpsAltitude = stabilized
            stabilized
        } else {
            currentState.snapshot.gpsAltitudeMeters
        }

        _uiState.update {
            it.copy(
                snapshot = it.snapshot.copy(
                    latitude = reading.latitude,
                    longitude = reading.longitude,
                    horizontalAccuracyMeters = reading.horizontalAccuracyMeters,
                    gpsAltitudeMeters = filteredGps,
                    gpsVerticalAccuracyMeters = reading.verticalAccuracyMeters
                )
            )
        }

        // 高精度 GPS 到位且气压计在线时，自动锚定融合基准
        if (!hasManualCalibration &&
            _uiState.value.calibration == null &&
            validVertical &&
            (reading.verticalAccuracyMeters ?: 99.0) <= 10.0 &&
            latestStandardPressureAltitude != null &&
            filteredGps != null
        ) {
            applyCalibration(filteredGps, CalibrationMethod.GPS_LOCK, isManual = false)
        } else {
            recomputeDisplayAltitude()
        }

        maybeRefreshTerrain(reading.latitude, reading.longitude)
    }

    fun onPressureUpdate(pressureHPa: Double) {
        val stdPressureAlt = AltitudeMath.barometricAltitudeMeters(pressureHPa) ?: return
        if (sessionStartPressureAltitude == null) {
            sessionStartPressureAltitude = stdPressureAlt
        }
        latestStandardPressureAltitude = stdPressureAlt

        val anchorRef = _uiState.value.calibration?.anchorPressureAltitudeMeters
            ?: sessionStartPressureAltitude
            ?: stdPressureAlt

        _uiState.update {
            it.copy(
                snapshot = it.snapshot.copy(
                    pressureHPa = pressureHPa,
                    hasBarometerHardware = true,
                    barometricRelativeDeltaMeters = stdPressureAlt - anchorRef
                )
            )
        }

        // 气压计刚上线时尝试自动锚定到已有高精度 GPS 或地形高程
        if (!hasManualCalibration && _uiState.value.calibration == null) {
            val snap = _uiState.value.snapshot
            val gps = snap.gpsAltitudeMeters
            val vAcc = snap.gpsVerticalAccuracyMeters
            if (gps != null && vAcc != null && vAcc in 0.0..12.0) {
                applyCalibration(gps, CalibrationMethod.GPS_LOCK, isManual = false)
                return
            } else if (snap.terrainElevationMeters != null) {
                applyCalibration(snap.terrainElevationMeters, CalibrationMethod.TERRAIN_DEM, isManual = false)
                return
            }
        }

        recomputeDisplayAltitude()
    }

    fun calibrateToTerrain(): Boolean {
        val terrain = _uiState.value.snapshot.terrainElevationMeters ?: return false
        applyCalibration(terrain, CalibrationMethod.TERRAIN_DEM, isManual = true)
        return true
    }

    fun calibrateToGps(): Boolean {
        val snap = _uiState.value.snapshot
        val gps = snap.gpsAltitudeMeters ?: return false
        val vAcc = snap.gpsVerticalAccuracyMeters ?: return false
        if (vAcc < 0.0) return false
        applyCalibration(gps, CalibrationMethod.GPS_LOCK, isManual = true)
        return true
    }

    fun calibrateManually(altitudeMeters: Double) {
        applyCalibration(altitudeMeters, CalibrationMethod.MANUAL_ALTITUDE, isManual = true)
    }

    fun calibrateWithQnh(seaLevelPressureHPa: Double): Boolean {
        val pressure = _uiState.value.snapshot.pressureHPa ?: return false
        val computedAlt = AltitudeMath.barometricAltitudeMeters(pressure, seaLevelPressureHPa)
            ?: return false
        val anchorAlt = latestStandardPressureAltitude
            ?: AltitudeMath.barometricAltitudeMeters(pressure)
            ?: 0.0
        val newCal = CalibrationState(
            referenceAltitudeMeters = computedAlt,
            anchorPressureAltitudeMeters = anchorAlt,
            anchorPressureHPa = pressure,
            seaLevelPressureHPa = seaLevelPressureHPa,
            method = CalibrationMethod.MANUAL_QNH,
            timestampMillis = nowProvider()
        )
        hasManualCalibration = true
        _uiState.update {
            it.copy(
                calibration = newCal,
                snapshot = it.snapshot.copy(barometricRelativeDeltaMeters = 0.0)
            )
        }
        recomputeDisplayAltitude()
        return true
    }

    fun calibrateToPin(pin: PinElevationQuery) {
        applyCalibration(pin.elevationMeters, CalibrationMethod.TERRAIN_DEM, isManual = true)
    }

    fun resetCalibration() {
        hasManualCalibration = false
        _uiState.update { it.copy(calibration = null) }
        recomputeDisplayAltitude()
    }

    fun refreshTerrainElevation(force: Boolean = true) {
        val snap = _uiState.value.snapshot
        val lat = snap.latitude ?: return
        val lon = snap.longitude ?: return
        fetchTerrain(lat, lon, force)
    }

    fun inspectMapCoordinate(latitude: Double, longitude: Double) {
        pinJob?.cancel()
        _uiState.update { it.copy(isInspectingPin = true, pinError = null) }
        pinJob = viewModelScope.launch {
            delay(260)
            try {
                val res = elevationRepository.fetchElevation(latitude, longitude, forceRefresh = false)
                _uiState.update {
                    it.copy(
                        inspectedPin = PinElevationQuery(
                            latitude = latitude,
                            longitude = longitude,
                            elevationMeters = res.elevationMeters,
                            providerName = res.providerName,
                            fetchedAtMillis = res.fetchedAtMillis
                        ),
                        isInspectingPin = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInspectingPin = false,
                        pinError = e.message ?: "无法查询该点高程"
                    )
                }
            }
        }
    }

    private fun applyCalibration(
        referenceAltitudeMeters: Double,
        method: CalibrationMethod,
        isManual: Boolean
    ) {
        val pressure = _uiState.value.snapshot.pressureHPa
        val anchorPressureAlt = latestStandardPressureAltitude ?: 0.0
        val inferredQnh = pressure?.let {
            AltitudeMath.inferredSeaLevelPressureHPa(it, referenceAltitudeMeters)
        } ?: CalibrationState.STANDARD_QNH_HPA

        val cal = CalibrationState(
            referenceAltitudeMeters = referenceAltitudeMeters,
            anchorPressureAltitudeMeters = anchorPressureAlt,
            anchorPressureHPa = pressure,
            seaLevelPressureHPa = inferredQnh,
            method = method,
            timestampMillis = nowProvider()
        )
        if (isManual) hasManualCalibration = true
        _uiState.update {
            it.copy(
                calibration = cal,
                snapshot = it.snapshot.copy(
                    barometricRelativeDeltaMeters = if (latestStandardPressureAltitude != null) 0.0 else it.snapshot.barometricRelativeDeltaMeters
                )
            )
        }
        recomputeDisplayAltitude()
    }

    private fun recomputeDisplayAltitude() {
        val state = _uiState.value
        val snap = state.snapshot
        val cal = state.calibration
        val stdBaroAlt = latestStandardPressureAltitude
        val gpsAcc = snap.gpsVerticalAccuracyMeters
        val hasReliableGps = snap.gpsAltitudeMeters != null && gpsAcc != null && gpsAcc in 0.0..35.0
        val hasAnyGps = snap.gpsAltitudeMeters != null && gpsAcc != null && gpsAcc >= 0.0

        val (displayAlt, source, vAcc) = when {
            // 1. 优先：已校准气压融合（室外/室内爬楼最平滑）
            cal != null && stdBaroAlt != null -> {
                val fused = AltitudeMath.fusedAltitudeMeters(cal, stdBaroAlt)
                val acc = when (cal.method) {
                    CalibrationMethod.MANUAL_ALTITUDE -> 1.5
                    CalibrationMethod.MANUAL_QNH -> 3.0
                    CalibrationMethod.TERRAIN_DEM -> 3.5
                    CalibrationMethod.GPS_LOCK -> minOf(gpsAcc ?: 6.0, 6.0)
                }
                Triple(fused, AltitudeSource.FUSED_BAROMETER, acc)
            }

            // 2. 次选：可信室外 GPS 卫星垂直高度（精度 ≤ 35m）
            hasReliableGps -> {
                Triple(snap.gpsAltitudeMeters, AltitudeSource.GPS_ONLY, gpsAcc)
            }

            // 3. 室内/高楼 GPS 精度差于 ±35m 或无卫星高度时，自动采用稳定的地形 DEM 高程避免乱跳
            snap.terrainElevationMeters != null -> {
                Triple(snap.terrainElevationMeters, AltitudeSource.TERRAIN_FALLBACK, 10.0)
            }

            // 4. 离线且尚无地形数据时，退回强阻尼弱 GPS
            hasAnyGps -> {
                Triple(snap.gpsAltitudeMeters, AltitudeSource.GPS_ONLY, gpsAcc)
            }

            else -> Triple(null, AltitudeSource.ACQUIRING, null)
        }

        _uiState.update {
            it.copy(
                snapshot = it.snapshot.copy(
                    displayAltitudeMeters = displayAlt,
                    source = source,
                    verticalAccuracyMeters = vAcc
                )
            )
        }
    }

    private fun maybeRefreshTerrain(latitude: Double, longitude: Double) {
        val last = lastTerrainQueryCoord
        if (last != null) {
            val moved = AltitudeMath.distanceMeters(last.first, last.second, latitude, longitude)
            if (moved < 50.0) return
        }
        fetchTerrain(latitude, longitude, forceRefresh = false)
    }

    private fun fetchTerrain(latitude: Double, longitude: Double, forceRefresh: Boolean) {
        terrainJob?.cancel()
        lastTerrainQueryCoord = latitude to longitude
        _uiState.update { it.copy(isFetchingTerrain = true, terrainError = null) }

        terrainJob = viewModelScope.launch(ioDispatcher) {
            try {
                val res = elevationRepository.fetchElevation(latitude, longitude, forceRefresh)
                _uiState.update {
                    it.copy(
                        snapshot = it.snapshot.copy(
                            terrainElevationMeters = res.elevationMeters,
                            terrainProviderName = res.providerName,
                            terrainUpdatedAtMillis = res.fetchedAtMillis
                        ),
                        isFetchingTerrain = false
                    )
                }

                val snap = _uiState.value.snapshot
                val gpsWeak = (snap.gpsVerticalAccuracyMeters ?: -1.0) < 0.0 ||
                    (snap.gpsVerticalAccuracyMeters ?: 999.0) > 20.0
                if (!hasManualCalibration &&
                    _uiState.value.calibration == null &&
                    gpsWeak &&
                    latestStandardPressureAltitude != null
                ) {
                    applyCalibration(res.elevationMeters, CalibrationMethod.TERRAIN_DEM, isManual = false)
                } else {
                    recomputeDisplayAltitude()
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isFetchingTerrain = false,
                        terrainError = e.message ?: "无法获取地形高程"
                    )
                }
            }
        }
    }
}

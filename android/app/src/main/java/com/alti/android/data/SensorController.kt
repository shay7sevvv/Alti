package com.alti.android.data

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper

data class AndroidLocationReading(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val verticalAccuracyMeters: Double?,
    val horizontalAccuracyMeters: Double?,
    val timestampMillis: Long
)

interface SensorCallbacks {
    fun onLocation(reading: AndroidLocationReading)
    fun onPressureHPa(pressureHPa: Double)
    fun onHeadingDegrees(degrees: Double)
    fun onHardwareInfo(hasBarometer: Boolean)
}

/**
 * 原生 Android 传感器控制器：
 * - LocationManager (GPS + Network 兜底，Android 14+ 优先读取 MSL 均海平面海拔)
 * - SensorManager TYPE_PRESSURE 实时气压计 (hPa)
 * - SensorManager TYPE_ROTATION_VECTOR 指南针航向角
 */
class AndroidSensorController(
    context: Context,
    private val callbacks: SensorCallbacks
) : SensorEventListener, LocationListener {

    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val pressureSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var started = false

    val hasBarometer: Boolean
        get() = pressureSensor != null

    @SuppressLint("MissingPermission")
    fun start(hasLocationPermission: Boolean) {
        if (started) return
        started = true
        callbacks.onHardwareInfo(hasBarometer = pressureSensor != null)

        pressureSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }

        if (hasLocationPermission) {
            startLocationProviders()
        }
    }

    @SuppressLint("MissingPermission")
    fun startLocationProviders() {
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in providers) {
            try {
                if (locationManager.isProviderEnabled(provider)) {
                    locationManager.getLastKnownLocation(provider)?.let(::dispatchLocation)
                    locationManager.requestLocationUpdates(
                        provider,
                        1500L,
                        0f,
                        this,
                        Looper.getMainLooper()
                    )
                }
            } catch (_: SecurityException) {
                // Permission revoked mid-flight; UI will prompt user
            } catch (_: IllegalArgumentException) {
                // Provider unavailable on this device
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        sensorManager.unregisterListener(this)
        try {
            locationManager.removeUpdates(this)
        } catch (_: SecurityException) {
        }
    }

    override fun onLocationChanged(location: Location) {
        dispatchLocation(location)
    }

    @Deprecated("Deprecated in Android API")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun dispatchLocation(location: Location) {
        val altMeters: Double? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                location.hasMslAltitude() -> location.mslAltitudeMeters
            location.hasAltitude() -> location.altitude
            else -> null
        }

        val verticalAcc: Double? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                location.hasMslAltitudeAccuracy() -> location.mslAltitudeAccuracyMeters.toDouble()
            location.hasVerticalAccuracy() -> location.verticalAccuracyMeters.toDouble()
            altMeters != null -> 15.0
            else -> null
        }

        callbacks.onLocation(
            AndroidLocationReading(
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMeters = altMeters,
                verticalAccuracyMeters = verticalAcc,
                horizontalAccuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else null,
                timestampMillis = location.time.takeIf { it > 0 } ?: System.currentTimeMillis()
            )
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_PRESSURE -> {
                val hPa = event.values.firstOrNull()?.toDouble() ?: return
                if (hPa > 100.0) {
                    callbacks.onPressureHPa(hPa)
                }
            }

            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                val azimuthRad = orientationAngles[0].toDouble()
                val degrees = ((Math.toDegrees(azimuthRad) % 360.0) + 360.0) % 360.0
                callbacks.onHeadingDegrees(degrees)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

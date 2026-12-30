package com.alti.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.alti.android.data.AndroidLocationReading
import com.alti.android.data.AndroidSensorController
import com.alti.android.data.SensorCallbacks
import com.alti.android.ui.AltimeterViewModel
import com.alti.android.ui.screens.AltiAppRoot
import com.alti.android.ui.theme.AltiTheme
import com.alti.android.widget.AltiWidgetProvider
import com.alti.android.widget.WidgetSnapshotStore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: AltimeterViewModel by viewModels()
    private lateinit var sensorController: AndroidSensorController

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.setLocationPermission(granted)
        if (granted) {
            sensorController.startLocationProviders()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sensorController = AndroidSensorController(
            context = this,
            callbacks = object : SensorCallbacks {
                override fun onLocation(reading: AndroidLocationReading) {
                    viewModel.onLocationUpdate(reading)
                }

                override fun onPressureHPa(pressureHPa: Double) {
                    viewModel.onPressureUpdate(pressureHPa)
                }

                override fun onHeadingDegrees(degrees: Double) {
                    viewModel.onHeadingUpdate(degrees)
                }

                override fun onHardwareInfo(hasBarometer: Boolean) {
                    viewModel.setBarometerHardware(hasBarometer)
                }
            }
        )

        val initiallyGranted = hasLocationPermission()
        viewModel.setLocationPermission(initiallyGranted)
        if (!initiallyGranted) {
            requestLocationPermissions()
        }

        // 仅在主读数整数、数据源或单位变化时同步写入桌面小组件缓存（无多余刷新开销）
        lifecycleScope.launch {
            var lastKey: String? = null
            viewModel.uiState.collect { state ->
                val alt = state.snapshot.displayAltitudeMeters ?: return@collect
                val key = "${state.unit.formatInteger(alt)}|${state.unit.name}|${state.snapshot.source.name}"
                if (key != lastKey) {
                    lastKey = key
                    WidgetSnapshotStore.save(
                        this@MainActivity,
                        WidgetSnapshotStore.fromAppSnapshot(state.snapshot, state.unit)
                    )
                    AltiWidgetProvider.refreshAllWidgets(this@MainActivity)
                }
            }
        }

        setContent {
            AltiTheme {
                AltiAppRoot(
                    viewModel = viewModel,
                    onRequestLocationPermission = ::requestLocationPermissions
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val granted = hasLocationPermission()
        viewModel.setLocationPermission(granted)
        sensorController.start(hasLocationPermission = granted)
    }

    override fun onStop() {
        super.onStop()
        sensorController.stop()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun requestLocationPermissions() {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }
}

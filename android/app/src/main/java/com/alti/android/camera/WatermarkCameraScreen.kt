package com.alti.android.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alti.android.data.AndroidReverseGeocodingRepository
import com.alti.android.ui.AltimeterUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

private val AccentRed = Color(0xFFFF453A)
private val FocusGold = Color(0xFFFFD60A)
private val CompactPlatformStyle = PlatformTextStyle(includeFontPadding = false)

/**
 * 全屏沉浸式前后置海拔 & GPS 水印相机（CameraX + Material 3 极简产品级交互）：
 * - 顶栏严格克制：仅保留「关闭 ×」「闪光灯（后置）」「水印设置」；
 * - 取景器支持双指平滑变焦 + 动态硬件焦段快捷键 + 点按对焦与上下滑动调节曝光（EV）；
 * - 「画廊底栏」优先分配自身完整高度 + 紧凑行高，彻底解决文字裁切问题；
 * - 所有水印细项（中文地名开关/刷新、自定义备注、时间、航向、前置镜像）收纳至 Material 3 ModalBottomSheet 并自动持久化；
 * - 退出相机即刻 unbindAll 释放硬件，严格零后台耗电。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatermarkCameraScreen(
    uiState: AltimeterUiState,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // 暗色相机全屏下保持状态栏/导航栏为浅色图标，退出自动还原
    DisposableEffect(view) {
        val window = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>()
            .firstOrNull()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val writeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!writeGranted) {
                legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    // 持久化水印偏好
    var prefs by remember { mutableStateOf(CameraPreferencesStore.load(context)) }
    fun updatePrefs(transform: (CameraWatermarkPrefs) -> CameraWatermarkPrefs) {
        val updated = transform(prefs)
        prefs = updated
        CameraPreferencesStore.save(context, updated)
    }

    var showWatermarkSheet by remember { mutableStateOf(false) }
    var isFrontCamera by remember { mutableStateOf(false) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }

    // 变焦与曝光状态（均跟随真实硬件能力）
    var minZoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(1f) }
    var currentZoomRatio by remember { mutableFloatStateOf(1f) }

    var exposureSupported by remember { mutableStateOf(false) }
    var exposureMinIndex by remember { mutableIntStateOf(0) }
    var exposureMaxIndex by remember { mutableIntStateOf(0) }
    var exposureStepEv by remember { mutableFloatStateOf(0.33f) }
    var exposureIndex by remember { mutableIntStateOf(0) }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusInteractionTick by remember { mutableIntStateOf(0) }

    // 中文地名按需逆地理编码（150 m 缓存，不后台轮询）
    val geocoderRepo = remember(context) { AndroidReverseGeocodingRepository(context) }
    var resolvedPlaceName by remember { mutableStateOf<String?>(null) }
    var isResolvingPlace by remember { mutableStateOf(false) }
    var placeRefreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(
        uiState.snapshot.latitude,
        uiState.snapshot.longitude,
        prefs.showPlaceName,
        placeRefreshTick
    ) {
        if (!prefs.showPlaceName) return@LaunchedEffect
        val lat = uiState.snapshot.latitude ?: return@LaunchedEffect
        val lon = uiState.snapshot.longitude ?: return@LaunchedEffect
        isResolvingPlace = true
        val name = geocoderRepo.resolvePlaceName(
            latitude = lat,
            longitude = lon,
            forceRefresh = placeRefreshTick > 0
        )
        if (!name.isNullOrBlank()) {
            resolvedPlaceName = name
        }
        isResolvingPlace = false
    }

    var isCapturing by remember { mutableStateOf(false) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var lastSavedPhoto by remember { mutableStateOf<SavedWatermarkPhoto?>(null) }
    var viewingPhoto by remember { mutableStateOf<SavedWatermarkPhoto?>(null) }
    var flipTurns by remember { mutableFloatStateOf(0f) }

    var hasFrontCamera by remember { mutableStateOf(true) }
    var hasBackCamera by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    // 实时时间显示（每 15 秒更新一次分钟）
    var liveClockMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            liveClockMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2_200L)
            toastMessage = null
        }
    }

    // 对焦环与 EV 曝光滑条 2.5 秒无操作自动消隐
    LaunchedEffect(focusInteractionTick) {
        if (focusPoint != null) {
            delay(2_500L)
            focusPoint = null
        }
    }

    // 返回键优先级：全屏预览 -> 水印设置 Sheet -> 退出相机
    BackHandler {
        when {
            viewingPhoto != null -> viewingPhoto = null
            showWatermarkSheet -> showWatermarkSheet = false
            else -> onClose()
        }
    }

    DisposableEffect(hasCameraPermission) {
        if (hasCameraPermission) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    runCatching {
                        val provider = future.get()
                        cameraProvider = provider
                        hasBackCamera = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                        hasFrontCamera = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                        if (!hasBackCamera && hasFrontCamera) {
                            isFrontCamera = true
                        }
                    }.onFailure { err ->
                        cameraError = "无法初始化相机：${err.localizedMessage ?: "未知错误"}"
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }
        onDispose {
            runCatching { cameraProvider?.unbindAll() }
            boundCamera = null
            imageCapture = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            captureExecutor.shutdown()
        }
    }

    // 绑定前后置相机用例（画质优先）并重置当前镜头的变焦/曝光范围
    LaunchedEffect(cameraProvider, lifecycleOwner, isFrontCamera, hasCameraPermission) {
        val provider = cameraProvider ?: return@LaunchedEffect
        if (!hasCameraPermission) return@LaunchedEffect

        val selector = if (isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
        }
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(if (isFrontCamera) ImageCapture.FLASH_MODE_OFF else flashMode)
            .build()

        runCatching {
            provider.unbindAll()
            val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            boundCamera = cam
            imageCapture = capture
            cameraError = null
            focusPoint = null

            val expState = cam.cameraInfo.exposureState
            exposureSupported = expState.isExposureCompensationSupported
            if (exposureSupported) {
                val range = expState.exposureCompensationRange
                exposureStepEv = expState.exposureCompensationStep.toFloat().takeIf { it > 0f } ?: 0.33f
                val maxStepsForTwoEv = (2.0f / exposureStepEv).roundToInt().coerceAtLeast(1)
                exposureMinIndex = range.lower.coerceAtLeast(-maxStepsForTwoEv)
                exposureMaxIndex = range.upper.coerceAtMost(maxStepsForTwoEv)
                exposureIndex = 0
                cam.cameraControl.setExposureCompensationIndex(0)
            } else {
                exposureMinIndex = 0
                exposureMaxIndex = 0
                exposureIndex = 0
            }
        }.onFailure { err ->
            cameraError = "切换摄像头失败：${err.localizedMessage ?: "请稍后重试"}"
        }
    }

    // 监听当前绑定镜头的真实变焦状态（自动适配超广角 / 广角 / 长焦）
    DisposableEffect(boundCamera, lifecycleOwner) {
        val cam = boundCamera
        val observer = Observer<ZoomState> { zs ->
            minZoomRatio = zs.minZoomRatio
            maxZoomRatio = zs.maxZoomRatio
            currentZoomRatio = zs.zoomRatio
        }
        cam?.cameraInfo?.zoomState?.observe(lifecycleOwner, observer)
        onDispose {
            cam?.cameraInfo?.zoomState?.removeObserver(observer)
        }
    }

    LaunchedEffect(flashMode, isFrontCamera, imageCapture) {
        imageCapture?.flashMode = if (isFrontCamera) ImageCapture.FLASH_MODE_OFF else flashMode
    }

    val zoomPresets = remember(minZoomRatio, maxZoomRatio) {
        CameraZoomPolicy.presets(minZoomRatio, maxZoomRatio)
    }

    val livePayload = WatermarkPayload.fromSnapshot(
        snapshot = uiState.snapshot,
        unit = uiState.unit,
        coordinateFormat = uiState.coordinateFormat,
        showTimestamp = prefs.showTimestamp,
        showHeading = prefs.showHeading,
        placeName = resolvedPlaceName,
        showPlaceName = prefs.showPlaceName,
        customNote = prefs.customNote,
        capturedAtMillis = liveClockMillis
    )

    fun setZoomClamped(target: Float) {
        val cam = boundCamera ?: return
        val clamped = target.coerceIn(minZoomRatio, maxZoomRatio)
        cam.cameraControl.setZoomRatio(clamped)
    }

    fun capturePhoto() {
        val capture = imageCapture ?: return
        if (isCapturing) return
        isCapturing = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        val snapshotAtShutter = WatermarkPayload.fromSnapshot(
            snapshot = uiState.snapshot,
            unit = uiState.unit,
            coordinateFormat = uiState.coordinateFormat,
            showTimestamp = prefs.showTimestamp,
            showHeading = prefs.showHeading,
            placeName = resolvedPlaceName,
            showPlaceName = prefs.showPlaceName,
            customNote = prefs.customNote,
            capturedAtMillis = System.currentTimeMillis()
        )
        val styleAtShutter = prefs.style
        val mirrorAtShutter = isFrontCamera && prefs.mirrorFrontPhoto

        scope.launch {
            showShutterFlash = true
            delay(110L)
            showShutterFlash = false
        }

        capture.takePicture(
            captureExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val rotation = image.imageInfo.rotationDegrees
                    val bytes = runCatching { imageProxyToJpegBytes(image) }.getOrNull()
                    image.close()

                    if (bytes == null) {
                        scope.launch {
                            isCapturing = false
                            toastMessage = "读取照片数据失败，请重试"
                        }
                        return
                    }

                    scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            runCatching {
                                val normalized = WatermarkBitmapRenderer.decodeAndNormalize(
                                    jpegBytes = bytes,
                                    rotationDegrees = rotation,
                                    mirrorHorizontally = mirrorAtShutter
                                )
                                val watermarked = WatermarkBitmapRenderer.renderWatermark(
                                    source = normalized,
                                    payload = snapshotAtShutter,
                                    style = styleAtShutter
                                )
                                if (watermarked !== normalized) {
                                    normalized.recycle()
                                }
                                try {
                                    WatermarkPhotoSaver.saveToGallery(
                                        context = context,
                                        bitmap = watermarked,
                                        payload = snapshotAtShutter
                                    )
                                } finally {
                                    watermarked.recycle()
                                }
                            }
                        }

                        isCapturing = false
                        result.onSuccess { saved ->
                            lastSavedPhoto = saved
                            toastMessage = "已保存水印照片到相册"
                        }.onFailure { err ->
                            toastMessage = "保存失败：${err.localizedMessage ?: "请检查相册权限"}"
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    scope.launch {
                        isCapturing = false
                        toastMessage = "拍摄失败：${exception.localizedMessage ?: "请重试"}"
                    }
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!hasCameraPermission) {
            CameraPermissionPrompt(
                onRequestPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    runCatching { context.startActivity(intent) }
                },
                onClose = onClose
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // 极简顶栏：仅保留「关闭 ×」+「闪光灯（后置）」+「水印设置」
                CameraTopBar(
                    isFrontCamera = isFrontCamera,
                    flashMode = flashMode,
                    hasActiveNote = prefs.customNote.isNotBlank(),
                    onClose = onClose,
                    onCycleFlash = {
                        flashMode = when (flashMode) {
                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                            else -> ImageCapture.FLASH_MODE_AUTO
                        }
                    },
                    onOpenSettings = { showWatermarkSheet = true }
                )

                // 中央圆角卡片：画廊底栏优先获得完整自身高度，预览区域 weight(1f) 填满上方，杜绝任何裁切
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0xFF0E1117))
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            val containerWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
                            val containerHeightPx = with(LocalDensity.current) { maxHeight.toPx() }

                            // 统一处理：双指捏合变焦 + 点按对焦 + 上下滑动调曝光 EV
                            val touchState = remember { ViewfinderTouchState() }
                            val scaleDetector = remember(context) {
                                ScaleGestureDetector(
                                    context,
                                    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                                        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                                            touchState.isScaling = true
                                            return true
                                        }

                                        override fun onScale(detector: ScaleGestureDetector): Boolean {
                                            val cam = boundCamera ?: return false
                                            val current = cam.cameraInfo.zoomState.value?.zoomRatio ?: currentZoomRatio
                                            val next = (current * detector.scaleFactor)
                                                .coerceIn(minZoomRatio, maxZoomRatio)
                                            cam.cameraControl.setZoomRatio(next)
                                            return true
                                        }
                                    }
                                )
                            }

                            @SuppressLint("ClickableViewAccessibility")
                            AndroidView(
                                factory = { previewView },
                                modifier = Modifier.fillMaxSize(),
                                update = { view ->
                                    view.setOnTouchListener { v, event ->
                                        scaleDetector.onTouchEvent(event)
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_DOWN -> {
                                                touchState.downX = event.x
                                                touchState.downY = event.y
                                                touchState.startExposureIndex = exposureIndex
                                                touchState.isScaling = false
                                                touchState.isDraggingExposure = false
                                            }

                                            MotionEvent.ACTION_POINTER_DOWN -> {
                                                touchState.isScaling = true
                                            }

                                            MotionEvent.ACTION_MOVE -> {
                                                if (!touchState.isScaling &&
                                                    event.pointerCount == 1 &&
                                                    focusPoint != null &&
                                                    exposureSupported &&
                                                    exposureMaxIndex > exposureMinIndex
                                                ) {
                                                    val dy = touchState.downY - event.y
                                                    if (!touchState.isDraggingExposure && abs(dy) > 18f) {
                                                        touchState.isDraggingExposure = true
                                                    }
                                                    if (touchState.isDraggingExposure) {
                                                        val rangeSpan = (exposureMaxIndex - exposureMinIndex).toFloat()
                                                        val dragRangePx = (containerHeightPx * 0.42f).coerceAtLeast(220f)
                                                        val deltaIdx = ((dy / dragRangePx) * rangeSpan).roundToInt()
                                                        val nextIdx = (touchState.startExposureIndex + deltaIdx)
                                                            .coerceIn(exposureMinIndex, exposureMaxIndex)
                                                        if (nextIdx != exposureIndex) {
                                                            exposureIndex = nextIdx
                                                            boundCamera?.cameraControl?.setExposureCompensationIndex(nextIdx)
                                                        }
                                                        focusInteractionTick += 1
                                                    }
                                                }
                                            }

                                            MotionEvent.ACTION_UP -> {
                                                if (!touchState.isScaling && !touchState.isDraggingExposure) {
                                                    val dx = abs(event.x - touchState.downX)
                                                    val dy = abs(event.y - touchState.downY)
                                                    if (dx < 24f && dy < 24f) {
                                                        val point = view.meteringPointFactory.createPoint(event.x, event.y)
                                                        val action = FocusMeteringAction.Builder(point)
                                                            .setAutoCancelDuration(4, TimeUnit.SECONDS)
                                                            .build()
                                                        boundCamera?.cameraControl?.startFocusAndMetering(action)
                                                        if (exposureSupported && exposureIndex != 0) {
                                                            exposureIndex = 0
                                                            boundCamera?.cameraControl?.setExposureCompensationIndex(0)
                                                        }
                                                        focusPoint = Offset(event.x, event.y)
                                                        focusInteractionTick += 1
                                                        v.performClick()
                                                    }
                                                }
                                                touchState.isDraggingExposure = false
                                            }
                                        }
                                        true
                                    }
                                }
                            )

                            // 实时水印叠加预览（轻点水印可直接打开水印设置 Sheet）
                            if (prefs.style != WatermarkStyle.GALLERY_FRAME) {
                                LiveWatermarkOverlayPreview(
                                    payload = livePayload,
                                    style = prefs.style,
                                    onTapWatermark = { showWatermarkSheet = true },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // 点按对焦环 + 贴边垂直曝光滑条（仅对焦时出现，2.5 秒自动淡出）
                            focusPoint?.let { pt ->
                                FocusAndExposureHud(
                                    focusPoint = pt,
                                    containerWidthPx = containerWidthPx,
                                    containerHeightPx = containerHeightPx,
                                    exposureSupported = exposureSupported && exposureMaxIndex > exposureMinIndex,
                                    exposureIndex = exposureIndex,
                                    exposureMinIndex = exposureMinIndex,
                                    exposureMaxIndex = exposureMaxIndex,
                                    exposureStepEv = exposureStepEv
                                )
                            }

                            // 快门白闪瞬间反馈
                            androidx.compose.animation.AnimatedVisibility(
                                visible = showShutterFlash,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.White.copy(alpha = 0.72f))
                                )
                            }

                            cameraError?.let { msg ->
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(20.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.Black.copy(alpha = 0.78f)
                                ) {
                                    Text(
                                        text = msg,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        }

                        // 画廊底栏样式：优先获得 100% 完整高度，紧凑行高绝不裁切，轻点可直达水印设置
                        if (prefs.style == WatermarkStyle.GALLERY_FRAME) {
                            LiveGalleryFramePreview(
                                payload = livePayload,
                                onTap = { showWatermarkSheet = true }
                            )
                        }
                    }

                    // 顶部悬浮轻量保存提示
                    androidx.compose.animation.AnimatedVisibility(
                        visible = toastMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xE0181C24),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Text(
                                text = toastMessage.orEmpty(),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // 动态焦段快捷胶囊（置于取景卡片与模式条之间，三套样式下位置恒定、绝不遮挡实时水印）
                if (zoomPresets.isNotEmpty()) {
                    ZoomPresetBar(
                        presets = zoomPresets,
                        currentZoom = currentZoomRatio,
                        onSelectZoom = { preset ->
                            setZoomClamped(preset)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // 原生相机风格轻盈文字模式条（选中态纯白 + 朱红微点，告别杂乱边框）
                CameraModeStrip(
                    selectedStyle = prefs.style,
                    onSelectStyle = { style ->
                        updatePrefs { it.copy(style = style) }
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 6.dp)
                )

                // 底部快门与前后置切换区
                val flipRotation by animateFloatAsState(
                    targetValue = flipTurns * 180f,
                    label = "camera_flip_rotation"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左：最近成片缩略图
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(
                                width = 1.5.dp,
                                color = Color.White.copy(alpha = if (lastSavedPhoto != null) 0.55f else 0.18f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable(enabled = lastSavedPhoto != null) {
                                viewingPhoto = lastSavedPhoto
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val thumb = lastSavedPhoto?.thumbnail
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = "查看最近拍摄的水印照片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // 中：双环触感快门按钮
                    Box(
                        modifier = Modifier
                            .size(74.dp)
                            .clip(CircleShape)
                            .border(3.5.dp, Color.White, CircleShape)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(if (isCapturing) AccentRed else Color.White)
                            .clickable(enabled = !isCapturing && imageCapture != null) {
                                capturePhoto()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isCapturing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = Color.White,
                                strokeWidth = 2.5.dp
                            )
                        }
                    }

                    // 右：前后置镜头切换
                    val canSwitch = hasFrontCamera && hasBackCamera
                    Surface(
                        onClick = {
                            if (canSwitch && !isCapturing) {
                                isFrontCamera = !isFrontCamera
                                flipTurns += 1f
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        enabled = canSwitch && !isCapturing,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = if (isFrontCamera) "切换到后置摄像头" else "切换到前置摄像头",
                                tint = if (canSwitch) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier
                                    .size(25.dp)
                                    .rotate(flipRotation)
                            )
                        }
                    }
                }
            }
        }

        // Material 3 原生水印设置 Sheet
        if (showWatermarkSheet) {
            WatermarkSettingsBottomSheet(
                prefs = prefs,
                resolvedPlaceName = resolvedPlaceName,
                isResolvingPlace = isResolvingPlace,
                hasCoordinates = uiState.snapshot.latitude != null && uiState.snapshot.longitude != null,
                onDismiss = { showWatermarkSheet = false },
                onRefreshPlace = { placeRefreshTick += 1 },
                onUpdatePrefs = ::updatePrefs
            )
        }

        // 成片大图查看 + 系统分享浮层
        viewingPhoto?.let { saved ->
            CapturedPhotoPreviewOverlay(
                photo = saved,
                onDismiss = { viewingPhoto = null },
                onShare = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, saved.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "分享海拔水印照片"))
                    }
                },
                onOpenInGallery = {
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(saved.uri, "image/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(viewIntent) }
                }
            )
        }
    }
}

private class ViewfinderTouchState {
    var downX: Float = 0f
    var downY: Float = 0f
    var startExposureIndex: Int = 0
    var isScaling: Boolean = false
    var isDraggingExposure: Boolean = false
}

// -----------------------------------------------------------------------------
// Top Bar (Minimal: Close | Flash + Watermark Settings)
// -----------------------------------------------------------------------------

@Composable
private fun CameraTopBar(
    isFrontCamera: Boolean,
    flashMode: Int,
    hasActiveNote: Boolean,
    onClose: () -> Unit,
    onCycleFlash: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            onClick = onClose,
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.14f),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭水印相机",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isFrontCamera) {
                val (flashIcon, flashDesc) = when (flashMode) {
                    ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn to "闪光灯开启"
                    ImageCapture.FLASH_MODE_OFF -> Icons.Rounded.FlashOff to "闪光灯关闭"
                    else -> Icons.Rounded.FlashAuto to "闪光灯自动"
                }
                Surface(
                    onClick = onCycleFlash,
                    shape = CircleShape,
                    color = if (flashMode == ImageCapture.FLASH_MODE_ON) {
                        FocusGold.copy(alpha = 0.22f)
                    } else {
                        Color.White.copy(alpha = 0.14f)
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = flashIcon,
                            contentDescription = flashDesc,
                            tint = if (flashMode == ImageCapture.FLASH_MODE_ON) FocusGold else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Surface(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "水印",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    if (hasActiveNote) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(AccentRed)
                        )
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Focus Reticle + Vertical EV Exposure Slider (Transient HUD)
// -----------------------------------------------------------------------------

@Composable
private fun FocusAndExposureHud(
    focusPoint: Offset,
    containerWidthPx: Float,
    containerHeightPx: Float,
    exposureSupported: Boolean,
    exposureIndex: Int,
    exposureMinIndex: Int,
    exposureMaxIndex: Int,
    exposureStepEv: Float
) {
    val density = LocalDensity.current
    val reticleSizePx = with(density) { 64.dp.toPx() }
    val sliderWidthPx = with(density) { 30.dp.toPx() }
    val sliderHeightPx = with(density) { 108.dp.toPx() }
    val gapPx = with(density) { 10.dp.toPx() }

    val placeSliderOnLeft = focusPoint.x + reticleSizePx / 2f + gapPx + sliderWidthPx > containerWidthPx - 12f
    val sliderX = if (placeSliderOnLeft) {
        (focusPoint.x - reticleSizePx / 2f - gapPx - sliderWidthPx).coerceAtLeast(8f)
    } else {
        (focusPoint.x + reticleSizePx / 2f + gapPx).coerceAtMost(containerWidthPx - sliderWidthPx - 8f)
    }
    val sliderY = (focusPoint.y - sliderHeightPx / 2f)
        .coerceIn(12f, (containerHeightPx - sliderHeightPx - 12f).coerceAtLeast(12f))

    // 对焦环
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (focusPoint.x - reticleSizePx / 2f).roundToInt(),
                    (focusPoint.y - reticleSizePx / 2f).roundToInt()
                )
            }
            .size(64.dp)
            .border(1.5.dp, FocusGold, CircleShape)
    )

    // 贴边曝光滑轨（上下滑动屏幕即可无级调节）
    if (exposureSupported) {
        val fraction = ((exposureIndex - exposureMinIndex).toFloat() /
            (exposureMaxIndex - exposureMinIndex).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        val evValue = exposureIndex * exposureStepEv

        Column(
            modifier = Modifier
                .offset { IntOffset(sliderX.roundToInt(), sliderY.roundToInt()) }
                .width(30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(24.dp)
                    .height(92.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .height(84.dp)
                        .background(FocusGold.copy(alpha = 0.55f), RoundedCornerShape(1.dp))
                )
                val thumbOffsetDp = (1f - fraction) * 66f - 33f
                Box(
                    modifier = Modifier
                        .offset(y = thumbOffsetDp.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WbSunny,
                        contentDescription = null,
                        tint = FocusGold,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (exposureIndex != 0) {
                Text(
                    text = String.format(Locale.US, "%+.1f", evValue),
                    color = FocusGold,
                    style = TextStyle(
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        platformStyle = CompactPlatformStyle
                    )
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Dynamic Zoom Preset Capsule & Native Camera Mode Strip
// -----------------------------------------------------------------------------

@Composable
private fun ZoomPresetBar(
    presets: List<Float>,
    currentZoom: Float,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val matchesPreset = presets.any { CameraZoomPolicy.isPresetActive(currentZoom, it) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.White.copy(alpha = 0.11f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                presets.forEach { preset ->
                    val active = CameraZoomPolicy.isPresetActive(currentZoom, preset)
                    val label = CameraZoomPolicy.formatZoomLabel(preset)
                    Surface(
                        onClick = { onSelectZoom(preset) },
                        shape = CircleShape,
                        color = if (active) Color.White else Color.Transparent,
                        modifier = Modifier.height(28.dp)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color(0xFF12151C) else Color.White.copy(alpha = 0.85f),
                                style = TextStyle(
                                    fontSize = 11.5.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                        }
                    }
                }

                // 捏合到中间倍率（如 1.4×）时实时显示当前精确倍率
                if (!matchesPreset) {
                    Surface(
                        shape = CircleShape,
                        color = FocusGold,
                        modifier = Modifier.height(28.dp)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = CameraZoomPolicy.formatZoomLabel(currentZoom),
                                color = Color(0xFF12151C),
                                style = TextStyle(
                                    fontSize = 11.5.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraModeStrip(
    selectedStyle: WatermarkStyle,
    onSelectStyle: (WatermarkStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WatermarkStyle.entries.forEach { style ->
            val selected = style == selectedStyle
            Column(
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelectStyle(style) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = style.label,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.52f),
                    style = TextStyle(
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        platformStyle = CompactPlatformStyle
                    )
                )
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(if (selected) AccentRed else Color.Transparent)
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Live WYSIWYG Watermark Previews (Fixed Compact LineHeight + Zero Clipping)
// -----------------------------------------------------------------------------

@Composable
private fun LiveWatermarkOverlayPreview(
    payload: WatermarkPayload,
    style: WatermarkStyle,
    onTapWatermark: () -> Unit,
    modifier: Modifier = Modifier
) {
    val placeName = WatermarkFormatter.displayPlaceName(payload)

    Box(modifier = modifier) {
        when (style) {
            WatermarkStyle.MINIMAL_OVERLAY -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (placeName != null) 168.dp else 148.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.28f),
                                    Color.Black.copy(alpha = 0.74f)
                                )
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTapWatermark
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AccentRed)
                            )
                            Text(
                                text = WatermarkFormatter.topBadgeLine(payload),
                                color = Color.White.copy(alpha = 0.92f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    fontSize = 10.5.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = WatermarkFormatter.altitudeNumber(payload),
                                color = Color.White,
                                maxLines = 1,
                                style = TextStyle(
                                    fontSize = 31.sp,
                                    lineHeight = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.8).sp,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                            val sym = WatermarkFormatter.altitudeUnitSymbol(payload)
                            if (sym.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = sym,
                                    color = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(bottom = 3.dp),
                                    style = TextStyle(
                                        fontSize = 14.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                        platformStyle = CompactPlatformStyle
                                    )
                                )
                            }
                        }
                        if (placeName != null) {
                            Text(
                                text = placeName,
                                color = Color.White.copy(alpha = 0.96f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                        }
                        Text(
                            text = WatermarkFormatter.coordinateText(payload),
                            color = Color.White.copy(alpha = 0.90f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                fontFamily = FontFamily.Monospace,
                                platformStyle = CompactPlatformStyle
                            )
                        )
                        Text(
                            text = WatermarkFormatter.metaLine(payload),
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                platformStyle = CompactPlatformStyle
                            )
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        AltiMiniPeakIcon(isDark = false, sizeDp = 12)
                        Text(
                            text = "Alti 海拔",
                            color = Color.White.copy(alpha = 0.72f),
                            style = TextStyle(
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                platformStyle = CompactPlatformStyle
                            )
                        )
                    }
                }
            }

            WatermarkStyle.TRAIL_BADGE -> {
                Surface(
                    onClick = onTapWatermark,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xCC141822),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AccentRed)
                            )
                            Text(
                                text = WatermarkFormatter.topBadgeLine(payload),
                                color = Color(0xFFD6DEEE),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "ALTI",
                                color = Color.White.copy(alpha = 0.50f),
                                style = TextStyle(
                                    fontSize = 9.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                        }

                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = WatermarkFormatter.altitudeNumber(payload),
                                color = Color.White,
                                maxLines = 1,
                                style = TextStyle(
                                    fontSize = 27.sp,
                                    lineHeight = 30.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                            val sym = WatermarkFormatter.altitudeUnitSymbol(payload)
                            if (sym.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = sym,
                                    color = Color(0xFFA4AEC2),
                                    modifier = Modifier.padding(bottom = 2.dp),
                                    style = TextStyle(
                                        fontSize = 12.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        platformStyle = CompactPlatformStyle
                                    )
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.65f)
                                .height(0.8.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )

                        if (placeName != null) {
                            Text(
                                text = placeName,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    platformStyle = CompactPlatformStyle
                                )
                            )
                        }
                        Text(
                            text = WatermarkFormatter.coordinateText(payload),
                            color = Color.White.copy(alpha = 0.90f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                platformStyle = CompactPlatformStyle
                            )
                        )
                        Text(
                            text = WatermarkFormatter.metaLine(payload),
                            color = Color(0xFFAAB4C8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontSize = 9.5.sp,
                                lineHeight = 13.sp,
                                platformStyle = CompactPlatformStyle
                            )
                        )
                    }
                }
            }

            WatermarkStyle.GALLERY_FRAME -> Unit
        }
    }
}

@Composable
private fun LiveGalleryFramePreview(
    payload: WatermarkPayload,
    onTap: () -> Unit
) {
    val placeName = WatermarkFormatter.displayPlaceName(payload)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFFAFAFC))
            .clickable(onClick = onTap)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            AltiMiniPeakIcon(isDark = true, sizeDp = 22)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = WatermarkFormatter.altitudeNumber(payload),
                        color = Color(0xFF141820),
                        maxLines = 1,
                        style = TextStyle(
                            fontSize = 20.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            platformStyle = CompactPlatformStyle
                        )
                    )
                    val sym = WatermarkFormatter.altitudeUnitSymbol(payload)
                    if (sym.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = sym,
                            color = Color(0xFF5A6374),
                            modifier = Modifier.padding(bottom = 1.dp),
                            style = TextStyle(
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Medium,
                                platformStyle = CompactPlatformStyle
                            )
                        )
                    }
                }
                Text(
                    text = WatermarkFormatter.galleryLeftSubtitle(payload),
                    color = Color(0xFF6B7384),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        platformStyle = CompactPlatformStyle
                    )
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (placeName != null) {
                Text(
                    text = placeName,
                    color = Color(0xFF141820),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    style = TextStyle(
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        platformStyle = CompactPlatformStyle
                    )
                )
            }
            Text(
                text = WatermarkFormatter.coordinateText(payload),
                color = if (placeName != null) Color(0xFF3E4656) else Color(0xFF1E2430),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                style = TextStyle(
                    fontSize = if (placeName != null) 9.5.sp else 10.sp,
                    lineHeight = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    platformStyle = CompactPlatformStyle
                )
            )
            Text(
                text = WatermarkFormatter.galleryRightMetaLine(payload),
                color = Color(0xFF6B7384),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                style = TextStyle(
                    fontSize = 9.5.sp,
                    lineHeight = 13.sp,
                    platformStyle = CompactPlatformStyle
                )
            )
        }
    }
}

// -----------------------------------------------------------------------------
// Material 3 Watermark Settings ModalBottomSheet
// -----------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatermarkSettingsBottomSheet(
    prefs: CameraWatermarkPrefs,
    resolvedPlaceName: String?,
    isResolvingPlace: Boolean,
    hasCoordinates: Boolean,
    onDismiss: () -> Unit,
    onRefreshPlace: () -> Unit,
    onUpdatePrefs: ((CameraWatermarkPrefs) -> CameraWatermarkPrefs) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "水印设置",
                style = MaterialTheme.typography.titleLarge
            )

            // 1. 地点名称卡片（支持开关 + 一键重新获取）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "显示中文地点",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = when {
                                        !prefs.showPlaceName -> "已隐藏地点名称"
                                        isResolvingPlace -> "正在获取所在地点…"
                                        !resolvedPlaceName.isNullOrBlank() -> resolvedPlaceName
                                        !hasCoordinates -> "等待 GPS 定位后自动填充"
                                        else -> "暂未获取到地名，可点下方重试"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = prefs.showPlaceName,
                            onCheckedChange = { checked ->
                                onUpdatePrefs { it.copy(showPlaceName = checked) }
                            }
                        )
                    }

                    if (prefs.showPlaceName && hasCoordinates) {
                        FilledTonalButton(
                            onClick = onRefreshPlace,
                            enabled = !isResolvingPlace,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isResolvingPlace) "正在刷新地点…" else "刷新当前地点")
                        }
                    }
                }
            }

            // 2. 自定义短备注输入（≤ 20 字，留空自动不占位）
            OutlinedTextField(
                value = prefs.customNote,
                onValueChange = { input ->
                    val clean = input.replace("\n", "").take(WatermarkFormatter.MAX_NOTE_LENGTH)
                    onUpdatePrefs { it.copy(customNote = clean) }
                },
                label = { Text("自定义备注（选填）") },
                placeholder = { Text("例如：四姑娘山大峰、外滩江边") },
                singleLine = true,
                supportingText = {
                    Text("${prefs.customNote.length}/${WatermarkFormatter.MAX_NOTE_LENGTH} · 留空时不显示")
                },
                trailingIcon = {
                    if (prefs.customNote.isNotEmpty()) {
                        IconButton(onClick = { onUpdatePrefs { it.copy(customNote = "") } }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空备注")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            // 3. 显示字段与镜头偏好开关组
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    SettingsSwitchRow(
                        title = "显示拍摄时间",
                        subtitle = "在水印中附带拍摄日期与时间",
                        checked = prefs.showTimestamp,
                        onCheckedChange = { checked ->
                            onUpdatePrefs { it.copy(showTimestamp = checked) }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    SettingsSwitchRow(
                        title = "显示指南针航向",
                        subtitle = "记录拍摄朝向（例如 142° 东南）",
                        checked = prefs.showHeading,
                        onCheckedChange = { checked ->
                            onUpdatePrefs { it.copy(showHeading = checked) }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    SettingsSwitchRow(
                        title = "前置自拍保持镜像",
                        subtitle = "人像与取景预览一致，水印文字始终正向",
                        checked = prefs.mirrorFrontPhoto,
                        onCheckedChange = { checked ->
                            onUpdatePrefs { it.copy(mirrorFrontPhoto = checked) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AltiMiniPeakIcon(isDark: Boolean, sizeDp: Int) {
    Canvas(modifier = Modifier.size(sizeDp.dp)) {
        val w = size.width
        val h = size.height
        val horizonY = h * 0.86f
        val peakPath = Path().apply {
            moveTo(w * 0.08f, horizonY)
            lineTo(w * 0.50f, h * 0.18f)
            lineTo(w * 0.92f, horizonY)
            close()
        }
        drawPath(peakPath, color = if (isDark) Color(0xFF1A202C) else Color.White.copy(alpha = 0.92f))
        drawLine(
            color = if (isDark) Color(0x441A202C) else Color.White.copy(alpha = 0.45f),
            start = Offset(0f, horizonY),
            end = Offset(w, horizonY),
            strokeWidth = maxOf(1.2f, w * 0.05f),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = AccentRed,
            radius = w * 0.11f,
            center = Offset(w * 0.50f, h * 0.14f)
        )
    }
}

@Composable
private fun CameraPermissionPrompt(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "返回",
                tint = Color.White
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = AccentRed.copy(alpha = 0.16f),
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = null,
                        tint = AccentRed,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = "开启相机权限",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
            Text(
                text = "拍摄带有实时海拔与 GPS 经纬度水印的照片需要使用您的相机。退出拍摄页面后相机立即关闭，不消耗后台电量。",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.72f)
            )
            Button(
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("允许使用相机")
            }
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("前往系统设置", color = Color.White)
            }
        }
    }
}

@Composable
private fun CapturedPhotoPreviewOverlay(
    photo: SavedWatermarkPhoto,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onOpenInGallery: () -> Unit
) {
    val context = LocalContext.current
    var fullBitmap by remember(photo.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photo.uri) {
        fullBitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(photo.uri)?.use { stream ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
        }
    }

    DisposableEffect(fullBitmap) {
        val current = fullBitmap
        onDispose {
            if (current != null && current !== photo.thumbnail && !current.isRecycled) {
                current.recycle()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val display = fullBitmap ?: photo.thumbnail
        Image(
            bitmap = display.asImageBitmap(),
            contentDescription = "水印成片预览",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 56.dp, bottom = 84.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭预览",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Text(
                text = "已存入相册 Pictures/Alti",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(modifier = Modifier.width(40.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalButton(
                onClick = onOpenInGallery,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("在相册查看")
            }
            Button(
                onClick = onShare,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("分享照片")
            }
        }
    }
}

private fun imageProxyToJpegBytes(image: ImageProxy): ByteArray {
    val buffer = image.planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    return bytes
}

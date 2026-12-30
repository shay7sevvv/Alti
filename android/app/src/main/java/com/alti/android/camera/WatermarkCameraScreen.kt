package com.alti.android.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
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
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alti.android.ui.AltimeterUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private val AccentRed = Color(0xFFFF453A)

/**
 * 全屏沉浸式前后置海拔 & GPS 水印相机（CameraX + Material 3）：
 * - 仅在进入页面时绑定相机硬件，退出即刻 unbindAll 释放（零后台耗电）；
 * - 支持前后置镜头无缝切换、后置闪光灯循环、点击画面对焦测光；
 * - 实时 WYSIWYG 叠加三种高质感水印模板（极简悬浮 / 画廊底栏 / 户外胶囊）；
 * - 按下快门即自动合成水印 + 注入 EXIF 经纬度/海拔 + 保存至系统相册 Pictures/Alti。
 */
@Composable
fun WatermarkCameraScreen(
    uiState: AltimeterUiState,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    DisposableEffect(view) {
        val window = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>()
            .firstOrNull()?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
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

    var isFrontCamera by remember { mutableStateOf(false) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var watermarkStyle by remember { mutableStateOf(WatermarkStyle.MINIMAL_OVERLAY) }
    var showTimestamp by remember { mutableStateOf(true) }
    var showHeading by remember { mutableStateOf(true) }

    var isCapturing by remember { mutableStateOf(false) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var lastSavedPhoto by remember { mutableStateOf<SavedWatermarkPhoto?>(null) }
    var viewingPhoto by remember { mutableStateOf<SavedWatermarkPhoto?>(null) }
    var flipTurns by remember { mutableFloatStateOf(0f) }

    var hasFrontCamera by remember { mutableStateOf(true) }
    var hasBackCamera by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }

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

    // 实时时间显示（每 15 秒刷新一次分钟即可，极低开销）
    var liveClockMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            liveClockMillis = System.currentTimeMillis()
        }
    }

    // 自动消隐顶部保存提示气泡
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2_200L)
            toastMessage = null
        }
    }

    // 自动消隐对焦框
    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(900L)
            focusPoint = null
        }
    }

    // 系统返回键优先关闭全屏回看弹窗，否则退出相机
    BackHandler {
        if (viewingPhoto != null) {
            viewingPhoto = null
        } else {
            onClose()
        }
    }

    // 获取 CameraProvider 并在退出时彻底释放相机与线程池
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

    // 绑定前后置相机用例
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
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setFlashMode(if (isFrontCamera) ImageCapture.FLASH_MODE_OFF else flashMode)
            .build()

        runCatching {
            provider.unbindAll()
            boundCamera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            imageCapture = capture
            cameraError = null
        }.onFailure { err ->
            cameraError = "切换摄像头失败：${err.localizedMessage ?: "请稍后重试"}"
        }
    }

    // 闪光灯变更实时生效
    LaunchedEffect(flashMode, isFrontCamera, imageCapture) {
        imageCapture?.flashMode = if (isFrontCamera) ImageCapture.FLASH_MODE_OFF else flashMode
    }

    val livePayload = WatermarkPayload.fromSnapshot(
        snapshot = uiState.snapshot,
        unit = uiState.unit,
        coordinateFormat = uiState.coordinateFormat,
        showTimestamp = showTimestamp,
        showHeading = showHeading,
        capturedAtMillis = liveClockMillis
    )

    fun capturePhoto() {
        val capture = imageCapture ?: return
        if (isCapturing) return
        isCapturing = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        val snapshotAtShutter = WatermarkPayload.fromSnapshot(
            snapshot = uiState.snapshot,
            unit = uiState.unit,
            coordinateFormat = uiState.coordinateFormat,
            showTimestamp = showTimestamp,
            showHeading = showHeading,
            capturedAtMillis = System.currentTimeMillis()
        )
        val styleAtShutter = watermarkStyle
        val frontAtShutter = isFrontCamera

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
                                    mirrorHorizontally = frontAtShutter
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
                // 顶部控制栏：关闭、镜头提示、闪光灯、时间/航向开关
                CameraTopBar(
                    isFrontCamera = isFrontCamera,
                    flashMode = flashMode,
                    showTimestamp = showTimestamp,
                    showHeading = showHeading,
                    onClose = onClose,
                    onCycleFlash = {
                        flashMode = when (flashMode) {
                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                            else -> ImageCapture.FLASH_MODE_AUTO
                        }
                    },
                    onToggleTimestamp = { showTimestamp = !showTimestamp },
                    onToggleHeading = { showHeading = !showHeading }
                )

                // 中央 3:4 取景器 + 实时 WYSIWYG 水印预览
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0xFF0E1117))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(3f / 4f)
                        ) {
                            @SuppressLint("ClickableViewAccessibility")
                            AndroidView(
                                factory = { previewView },
                                modifier = Modifier.fillMaxSize(),
                                update = { view ->
                                    view.setOnTouchListener { v, event ->
                                        if (event.action == MotionEvent.ACTION_UP) {
                                            val point = view.meteringPointFactory.createPoint(event.x, event.y)
                                            val action = FocusMeteringAction.Builder(point)
                                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                                .build()
                                            boundCamera?.cameraControl?.startFocusAndMetering(action)
                                            focusPoint = Offset(event.x, event.y)
                                            v.performClick()
                                        }
                                        true
                                    }
                                }
                            )

                            // 实时水印叠加预览（画廊底栏样式显示在取景框下方留白栏，不遮挡画面）
                            if (watermarkStyle != WatermarkStyle.GALLERY_FRAME) {
                                LiveWatermarkOverlayPreview(
                                    payload = livePayload,
                                    style = watermarkStyle,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // 点击对焦环反馈
                            focusPoint?.let { pt ->
                                val sizePx = with(LocalDensity.current) { 64.dp.toPx() }
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (pt.x - sizePx / 2f).roundToInt(),
                                                (pt.y - sizePx / 2f).roundToInt()
                                            )
                                        }
                                        .size(64.dp)
                                        .border(1.5.dp, Color(0xFFFFD60A), CircleShape)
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

                            // 相机异常提示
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

                        // 画廊底栏样式：直接把洁净白底画廊条衔接到取景框底部，完全所见即所得
                        if (watermarkStyle == WatermarkStyle.GALLERY_FRAME) {
                            LiveGalleryFramePreview(payload = livePayload)
                        }
                    }

                    // 顶部悬浮状态气泡（如“已保存水印照片到相册”）
                    androidx.compose.animation.AnimatedVisibility(
                        visible = toastMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp)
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

                // 样式切换胶囊条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(12.dp))
                    WatermarkStyle.entries.forEach { style ->
                        val selected = style == watermarkStyle
                        Surface(
                            onClick = { watermarkStyle = style },
                            shape = RoundedCornerShape(50),
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                            border = if (selected) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                        ) {
                            Text(
                                text = style.label,
                                color = if (selected) Color(0xFF141820) else Color.White.copy(alpha = 0.88f),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                }

                // 底部快门与前后置切换区
                val flipRotation by animateFloatAsState(
                    targetValue = flipTurns * 180f,
                    label = "camera_flip_rotation"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左：最近成片缩略图（点开全屏预览 & 分享）
                    Box(
                        modifier = Modifier
                            .size(54.dp)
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
                            .size(76.dp)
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

                    // 右：前后置摄像头一键切换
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
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = if (isFrontCamera) "切换到后置摄像头" else "切换到前置摄像头",
                                tint = if (canSwitch) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier
                                    .size(26.dp)
                                    .rotate(flipRotation)
                            )
                        }
                    }
                }
            }
        }

        // 成片大图查看 + 系统一键分享浮层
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

@Composable
private fun CameraTopBar(
    isFrontCamera: Boolean,
    flashMode: Int,
    showTimestamp: Boolean,
    showHeading: Boolean,
    onClose: () -> Unit,
    onCycleFlash: () -> Unit,
    onToggleTimestamp: () -> Unit,
    onToggleHeading: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            onClick = onClose,
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.14f),
            modifier = Modifier.size(40.dp)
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
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.10f)
            ) {
                Text(
                    text = if (isFrontCamera) "前置镜头" else "后置镜头",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // 时间戳开关
            ToggleIconChip(
                active = showTimestamp,
                icon = Icons.Rounded.Schedule,
                contentDescription = "切换水印时间显示",
                onClick = onToggleTimestamp
            )

            // 航向开关
            ToggleIconChip(
                active = showHeading,
                icon = Icons.Rounded.Explore,
                contentDescription = "切换水印航向显示",
                onClick = onToggleHeading
            )

            // 后置闪光灯切换
            if (!isFrontCamera) {
                val (flashIcon, flashDesc) = when (flashMode) {
                    ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn to "闪光灯开启"
                    ImageCapture.FLASH_MODE_OFF -> Icons.Rounded.FlashOff to "闪光灯关闭"
                    else -> Icons.Rounded.FlashAuto to "闪光灯自动"
                }
                ToggleIconChip(
                    active = flashMode == ImageCapture.FLASH_MODE_ON,
                    icon = flashIcon,
                    contentDescription = flashDesc,
                    onClick = onCycleFlash
                )
            }
        }
    }
}

@Composable
private fun ToggleIconChip(
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
        border = if (active) BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)) else null,
        modifier = Modifier.size(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) Color.White else Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun LiveWatermarkOverlayPreview(
    payload: WatermarkPayload,
    style: WatermarkStyle,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        when (style) {
            WatermarkStyle.MINIMAL_OVERLAY -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.28f),
                                    Color.Black.copy(alpha = 0.72f)
                                )
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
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
                                text = WatermarkFormatter.sourceLabel(payload.source),
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = WatermarkFormatter.altitudeNumber(payload),
                                color = Color.White,
                                fontSize = 31.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.8).sp,
                                maxLines = 1
                            )
                            val sym = WatermarkFormatter.altitudeUnitSymbol(payload)
                            if (sym.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = sym,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = WatermarkFormatter.coordinateText(payload),
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = WatermarkFormatter.metaLine(payload),
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            WatermarkStyle.TRAIL_BADGE -> {
                Surface(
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
                                text = WatermarkFormatter.sourceLabel(payload.source),
                                color = Color(0xFFD0D8E8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "ALTI",
                                color = Color.White.copy(alpha = 0.50f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = WatermarkFormatter.altitudeNumber(payload),
                                color = Color.White,
                                fontSize = 27.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            val sym = WatermarkFormatter.altitudeUnitSymbol(payload)
                            if (sym.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = sym,
                                    color = Color(0xFFA4AEC2),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(bottom = 3.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.65f)
                                .height(0.8.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )

                        Text(
                            text = WatermarkFormatter.coordinateText(payload),
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = WatermarkFormatter.metaLine(payload),
                            color = Color(0xFFAAB4C8),
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            WatermarkStyle.GALLERY_FRAME -> Unit
        }
    }
}

@Composable
private fun LiveGalleryFramePreview(payload: WatermarkPayload) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFFAFAFC))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            AltiMiniPeakIcon(isDark = true, sizeDp = 22)
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = WatermarkFormatter.altitudeNumber(payload),
                        color = Color(0xFF141820),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val sym = WatermarkFormatter.altitudeUnitSymbol(payload)
                    if (sym.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = sym,
                            color = Color(0xFF5A6374),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                }
                val acc = WatermarkFormatter.compactAccuracy(payload)
                val leftSub = if (acc != null && payload.altitudeMeters != null) {
                    "${WatermarkFormatter.sourceLabel(payload.source)} · $acc"
                } else {
                    WatermarkFormatter.sourceLabel(payload.source)
                }
                Text(
                    text = leftSub,
                    color = Color(0xFF6B7384),
                    fontSize = 9.5.sp,
                    maxLines = 1
                )
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = WatermarkFormatter.coordinateText(payload),
                color = Color(0xFF1E2430),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val rightMeta = listOfNotNull(
                WatermarkFormatter.timestampText(payload),
                WatermarkFormatter.headingText(payload)
            ).ifEmpty { listOf("Alti 海拔") }.joinToString(" · ")
            Text(
                text = rightMeta,
                color = Color(0xFF6B7384),
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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

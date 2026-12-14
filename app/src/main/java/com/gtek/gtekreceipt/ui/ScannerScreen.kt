package com.gtek.gtekreceipt.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.gtek.gtekreceipt.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import androidx.annotation.OptIn as AndroidOptIn

@Composable
fun ScannerScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!granted) askPermission.launch(Manifest.permission.CAMERA) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.scanImage(uri)
    }

    var torchOn by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            CameraPreview(
                onCamera = { camera = it },
                onQr = { text ->
                    if (vm.screen is Screen.Scanner) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.replace(Screen.Reading(text))
                    }
                },
            )
            ScanOverlay()
        } else if (asked) {
            NoCameraPanel(onAsk = { askPermission.launch(Manifest.permission.CAMERA) })
        }

        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { vm.back() },
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White),
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Spacer(Modifier.weight(1f))
            if (granted && camera?.cameraInfo?.hasFlashUnit() == true) {
                IconButton(
                    onClick = {
                        torchOn = !torchOn
                        camera?.cameraControl?.enableTorch(torchOn)
                    },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (torchOn) Brand.Yellow else Color(0x66000000),
                        contentColor = if (torchOn) Color.Black else Color.White,
                    ),
                ) {
                    Icon(
                        if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        stringResource(R.string.action_torch),
                    )
                }
            }
        }

        // Bottom: hint + gallery
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (granted) {
                Text(
                    stringResource(R.string.scan_hint), color = Color.White, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.background(Color(0x88000000), CircleShape).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            FilledTonalButton(onClick = {
                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Icon(Icons.Rounded.PhotoLibrary, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_pick_from_gallery))
            }
        }
    }
}

@Composable
private fun NoCameraPanel(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CameraAlt, null, tint = Color.White, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.camera_permission_body), color = Color.White,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAsk) { Text(stringResource(R.string.action_allow_camera)) }
    }
}

/** Dark frame with a clear square, the yellow corners and a moving scan line. */
@Composable
private fun ScanOverlay() {
    val t = rememberInfiniteTransition(label = "scan")
    val line by t.animateFloat(
        initialValue = 0.08f, targetValue = 0.92f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "line",
    )
    Canvas(Modifier.fillMaxSize()) {
        val side = minOf(size.width, size.height) * 0.72f
        val left = (size.width - side) / 2
        val top = (size.height - side) / 2 - size.height * 0.05f
        val window = Rect(left, top, left + side, top + side)
        val radius = 28.dp.toPx()

        val dim = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, 0f, size.width, size.height))
            addRoundRect(RoundRect(window, CornerRadius(radius)))
        }
        drawPath(dim, Color(0x99000000))

        val s = 6.dp.toPx()
        val a = 44.dp.toPx()
        fun l(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(Brand.Yellow, Offset(x1, y1), Offset(x2, y2), strokeWidth = s, cap = StrokeCap.Round)
        val (x0, y0, x1, y1) = listOf(window.left, window.top, window.right, window.bottom)
        l(x0, y0 + a, x0, y0 + radius / 2); l(x0 + radius / 2, y0, x0 + a, y0)
        l(x1, y0 + a, x1, y0 + radius / 2); l(x1 - radius / 2, y0, x1 - a, y0)
        l(x0, y1 - a, x0, y1 - radius / 2); l(x0 + radius / 2, y1, x0 + a, y1)
        l(x1, y1 - a, x1, y1 - radius / 2); l(x1 - radius / 2, y1, x1 - a, y1)
        // little rounded joins at each corner
        val arcSize = androidx.compose.ui.geometry.Size(radius, radius)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = s, cap = StrokeCap.Round)
        drawArc(Brand.Yellow, 180f, 90f, false, Offset(x0, y0), arcSize, style = stroke)
        drawArc(Brand.Yellow, 270f, 90f, false, Offset(x1 - radius, y0), arcSize, style = stroke)
        drawArc(Brand.Yellow, 90f, 90f, false, Offset(x0, y1 - radius), arcSize, style = stroke)
        drawArc(Brand.Yellow, 0f, 90f, false, Offset(x1 - radius, y1 - radius), arcSize, style = stroke)

        val y = window.top + window.height * line
        drawLine(
            Brand.Yellow.copy(alpha = 0.7f), Offset(window.left + 20.dp.toPx(), y), Offset(window.right - 20.dp.toPx(), y),
            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun CameraPreview(onCamera: (Camera) -> Unit, onQr: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val handled = remember { AtomicBoolean(false) }

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        )
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false

        future.addListener({
            if (disposed) return@addListener
            val p = try { future.get() } catch (_: Exception) { return@addListener }
            provider = p
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(
                    ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    ).build()
                )
                .build()
            analysis.setAnalyzer(executor) { proxy -> analyze(proxy, scanner, handled, onQr) }
            try {
                p.unbindAll()
                onCamera(p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
            } catch (_: Exception) {
                // No back camera or it's busy; the gallery button still works.
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            provider?.unbindAll()
            executor.shutdown()
            scanner.close()
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

@AndroidOptIn(ExperimentalGetImage::class)
private fun analyze(
    proxy: ImageProxy,
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    handled: AtomicBoolean,
    onQr: (String) -> Unit,
) {
    val media = proxy.image
    if (media == null || handled.get()) {
        proxy.close()
        return
    }
    val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
    scanner.process(input)
        .addOnSuccessListener { codes ->
            // Callbacks run on the main thread.
            val text = codes.firstOrNull { !it.rawValue.isNullOrEmpty() }?.rawValue
            if (text != null && handled.compareAndSet(false, true)) onQr(text)
        }
        .addOnCompleteListener { proxy.close() }
}

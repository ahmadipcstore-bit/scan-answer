package ir.scananswer.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val CameraTeal = Color(0xFF0AA6A6)
private val CameraInk = Color(0xFF102A43)

/**
 * Step 1: take a photo with the in-app camera (CameraX).
 * The crop step happens afterwards, on the captured photo.
 */
@Composable
fun CameraScreen(
    onCaptured: (Uri) -> Unit,
    onCancel: () -> Unit,
    hasPreviousAnswer: Boolean = false,
    onViewPrevious: () -> Unit = {},
    allowGallery: Boolean = false
) {
    val context = LocalContext.current
    val theme = LocalAppTheme.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onCaptured(uri)
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var cameraControl by remember { mutableStateOf<androidx.camera.core.CameraControl?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.cropBackground)
    ) {
        if (hasPermission) {
            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val capture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                            .build()
                        imageCapture = capture
                        try {
                            provider.unbindAll()
                            val camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture
                            )
                            cameraControl = camera.cameraControl
                        } catch (e: Exception) {
                            errorText = "دوربین باز نشد: ${e.message ?: "خطای نامشخص"}"
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "برای عکس گرفتن از سند، اجازهٔ دوربین لازم است.",
                    color = theme.cropText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.primary,
                        contentColor = theme.onPrimary
                    )
                ) {
                    Text("دادن اجازهٔ دوربین")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = "بستن", tint = theme.cropText)
            }
            Text(
                "از سؤال عکس بگیرید",
                color = theme.cropText,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold
            )
            IconButton(onClick = {
                torchOn = !torchOn
                cameraControl?.enableTorch(torchOn)
            }) {
                Icon(
                    if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                    contentDescription = "فلاش",
                    tint = theme.cropText
                )
            }
        }

        if (errorText != null) {
            Text(
                errorText ?: "",
                color = Color(0xFFFFCDD2),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            )
        }

        if (hasPreviousAnswer) {
            OutlinedButton(
                onClick = onViewPrevious,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp),
                shape = RoundedCornerShape(theme.buttonCorner),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = theme.card.copy(alpha = 0.94f),
                    contentColor = theme.ink
                )
            ) {
                Icon(
                    Icons.Filled.History,
                    contentDescription = null,
                    tint = theme.ink,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    "مشاهده جواب قبلی",
                    color = theme.ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }

        // Gallery access is kept for the admin only; normal users scan with the camera.
        if (allowGallery) {
            Button(
                onClick = { galleryLauncher.launch("image/*") },
                enabled = !capturing,
                shape = RoundedCornerShape(theme.buttonCorner),
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.card,
                    contentColor = theme.ink
                ),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, bottom = 48.dp)
            ) {
                Icon(
                    Icons.Filled.PhotoLibrary,
                    contentDescription = null,
                    tint = theme.ink,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.size(6.dp))
                Text("گالری", color = theme.ink, fontWeight = FontWeight.Bold)
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp),
            contentAlignment = Alignment.Center
        ) {
            Button(
                onClick = {
                    val capture = imageCapture ?: return@Button
                    if (capturing) return@Button
                    capturing = true
                    val file = File(context.cacheDir, "photo_${System.currentTimeMillis()}.jpg")
                    val options = ImageCapture.OutputFileOptions.Builder(file).build()
                    capture.takePicture(
                        options,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                capturing = false
                                onCaptured(Uri.fromFile(file))
                            }

                            override fun onError(exception: ImageCaptureException) {
                                capturing = false
                                errorText = "عکس گرفته نشد: ${exception.message ?: "خطای نامشخص"}"
                            }
                        }
                    )
                },
                enabled = hasPermission && !capturing,
                shape = if (theme.style == AppDesign.Minimal) RoundedCornerShape(18.dp) else CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.primary,
                    contentColor = theme.onPrimary
                ),
                modifier = Modifier.size(84.dp)
            ) {
                Icon(
                    Icons.Filled.CameraAlt,
                    contentDescription = "عکس بگیر",
                    tint = theme.onPrimary,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
    }
}

/**
 * Step 2: crop the captured photo. Document edges are detected automatically
 * (with perspective correction). Drag the corners (or the whole frame) to
 * fine-tune, then confirm.
 */
@Composable
fun CropScreen(
    uri: Uri,
    onCropped: (Uri) -> Unit,
    onRetake: () -> Unit,
    onCancel: () -> Unit,
    useTextBoundsFallback: Boolean = true
) {
    val theme = LocalAppTheme.current
    val cropAccent = if (theme.style == AppDesign.Minimal) theme.accent else theme.primary
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rotation by remember(uri) { mutableFloatStateOf(0f) }
    val sourceBitmap = remember(uri) {
        decodeOrientedBitmap(context, uri, maxDimension = 2600)
    }
    val bitmap = remember(sourceBitmap, rotation) {
        sourceBitmap?.let { if (rotation == 0f) it else rotateBitmap(it, rotation) }
    }

    // Quad corners as image fractions: TL, TR, BR, BL.
    var quad by remember(uri, rotation) {
        mutableStateOf(
            floatArrayOf(
                0.06f, 0.06f,
                0.94f, 0.06f,
                0.94f, 0.94f,
                0.06f, 0.94f
            )
        )
    }
    var autoPlaced by remember(uri, rotation) { mutableStateOf(false) }
    var statusNote by remember(uri, rotation) {
        mutableStateOf("در حال تشخیص لبه‌های سند…")
    }
    var confirming by remember(uri, rotation) { mutableStateOf(false) }
    var autoRotationTried by remember(uri) { mutableStateOf(false) }

    // Auto-detect the question region inside a photographed exam screen first;
    // otherwise fall back to the document/page edges (or OCR text bounds).
    LaunchedEffect(bitmap, useTextBoundsFallback) {
        val current = bitmap ?: return@LaunchedEffect
        if (autoPlaced) return@LaunchedEffect
        val questionQuad = withContext(Dispatchers.Default) {
            try {
                DocumentScan.detectQuestionQuad(current)
            } catch (e: Exception) {
                null
            }
        }
        if (questionQuad != null) {
            quad = questionQuad
            statusNote = "محدودهٔ سؤال خودکار تشخیص داده شد؛ در صورت نیاز گوشه‌ها را بکشید."
            autoPlaced = true
            return@LaunchedEffect
        }
        // Sideways photos: try to find the question anchors after rotating a
        // small copy, then let the normal pass run on the upright bitmap.
        if (!autoRotationTried) {
            autoRotationTried = true
            val rotationFix = withContext(Dispatchers.Default) {
                try {
                    DocumentScan.detectQuestionRotation(current)
                } catch (e: Exception) {
                    null
                }
            }
            if (rotationFix != null) {
                rotation = (rotation + rotationFix) % 360f
                return@LaunchedEffect
            }
        }
        val detected = withContext(Dispatchers.Default) {
            try {
                DocumentScan.detect(current)
            } catch (e: Exception) {
                null
            }
        }
        if (detected != null) {
            quad = detected
            statusNote = "لبه‌های سند خودکار تشخیص داده شد؛ در صورت نیاز گوشه‌ها را بکشید."
            autoPlaced = true
            return@LaunchedEffect
        }
        if (!useTextBoundsFallback) {
            statusNote = "لبه‌های سند پیدا نشد؛ کادر را دستی دور سؤال و گزینه‌ها بکشید."
            autoPlaced = true
            return@LaunchedEffect
        }
        val bounds = withContext(Dispatchers.Default) {
            try {
                KetabOcr.ensureModels(context)
                KetabOcr(context).textBounds(current)
            } catch (e: Exception) {
                null
            }
        }
        if (bounds != null && bounds[2] - bounds[0] > 0.1f && bounds[3] - bounds[1] > 0.05f) {
            quad = floatArrayOf(
                bounds[0], bounds[1],
                bounds[2], bounds[1],
                bounds[2], bounds[3],
                bounds[0], bounds[3]
            )
            statusNote = "کادر دور متن سند تنظیم شد؛ در صورت نیاز گوشه‌ها را بکشید."
        } else {
            statusNote = "لبه‌های سند پیدا نشد؛ کادر را دستی دور سؤال و گزینه‌ها بکشید."
        }
        autoPlaced = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.cropBackground)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = "بستن", tint = theme.cropText)
            }
            Text(
                "برش سؤال و گزینه‌ها",
                color = theme.cropText,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )
            IconButton(onClick = { rotation = (rotation + 90f) % 360f }) {
                Icon(
                    Icons.Filled.RotateRight,
                    contentDescription = "چرخش",
                    tint = theme.cropText
                )
            }
        }
        Text(
            statusNote,
            color = theme.cropMuted,
            fontSize = 14.sp,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val currentBitmap = bitmap
            if (currentBitmap == null) {
                Text("عکس خوانده نشد.", color = theme.cropText)
            } else {
                val density = LocalDensity.current
                val maxWidthPx = with(density) { maxWidth.toPx() }
                val maxHeightPx = with(density) { maxHeight.toPx() }
                val scale = min(
                    maxWidthPx / currentBitmap.width,
                    maxHeightPx / currentBitmap.height
                )
                val displayWidthPx = currentBitmap.width * scale
                val displayHeightPx = currentBitmap.height * scale
                val displayWidthDp = with(density) { displayWidthPx.toDp() }
                val displayHeightDp = with(density) { displayHeightPx.toDp() }

                Box(
                    modifier = Modifier
                        .size(displayWidthDp, displayHeightDp)
                        .pointerInput(currentBitmap, displayWidthPx, displayHeightPx) {
                            var dragMode = -1 // 0..3 corners (TL,TR,BR,BL), 4 whole quad
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val threshold = 72.dp.toPx()
                                    var nearest = -1
                                    var bestDist = threshold * threshold
                                    for (i in 0..3) {
                                        val px = quad[i * 2] * displayWidthPx
                                        val py = quad[i * 2 + 1] * displayHeightPx
                                        val dx = px - offset.x
                                        val dy = py - offset.y
                                        val d = dx * dx + dy * dy
                                        if (d <= bestDist) {
                                            bestDist = d
                                            nearest = i
                                        }
                                    }
                                    dragMode = if (nearest >= 0) nearest else 4
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val dxFrac = dragAmount.x / displayWidthPx
                                    val dyFrac = dragAmount.y / displayHeightPx
                                    val q = quad.copyOf()
                                    if (dragMode in 0..3) {
                                        q[dragMode * 2] = (q[dragMode * 2] + dxFrac)
                                            .coerceIn(0f, 1f)
                                        q[dragMode * 2 + 1] = (q[dragMode * 2 + 1] + dyFrac)
                                            .coerceIn(0f, 1f)
                                    } else {
                                        var minX = 1f
                                        var maxX = 0f
                                        var minY = 1f
                                        var maxY = 0f
                                        for (i in 0..3) {
                                            minX = min(minX, q[i * 2])
                                            maxX = max(maxX, q[i * 2])
                                            minY = min(minY, q[i * 2 + 1])
                                            maxY = max(maxY, q[i * 2 + 1])
                                        }
                                        val cdx = dxFrac.coerceIn(-minX, 1f - maxX)
                                        val cdy = dyFrac.coerceIn(-minY, 1f - maxY)
                                        for (i in 0..3) {
                                            q[i * 2] += cdx
                                            q[i * 2 + 1] += cdy
                                        }
                                    }
                                    quad = q
                                }
                            )
                        }
                ) {
                    Image(
                        bitmap = currentBitmap.asImageBitmap(),
                        contentDescription = "عکس گرفته‌شده",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val path = Path().apply {
                            moveTo(quad[0] * w, quad[1] * h)
                            lineTo(quad[2] * w, quad[3] * h)
                            lineTo(quad[4] * w, quad[5] * h)
                            lineTo(quad[6] * w, quad[7] * h)
                            close()
                        }
                        val dim = Color.Black.copy(alpha = 0.55f)
                        clipPath(path, ClipOp.Difference) {
                            drawRect(dim, Offset.Zero, Size(w, h))
                        }
                        drawPath(
                            path = path,
                            color = cropAccent,
                            style = Stroke(width = 3.dp.toPx())
                        )
                        val handleRadius = 11.dp.toPx()
                        for (i in 0..3) {
                            val corner = Offset(quad[i * 2] * w, quad[i * 2 + 1] * h)
                            drawCircle(theme.cropText, handleRadius, corner)
                            drawCircle(cropAccent, handleRadius * 0.62f, corner)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onRetake,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(theme.buttonCorner),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.cropText)
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, tint = theme.cropText)
            Spacer(Modifier.size(8.dp))
            Text("عکس دوباره", color = theme.cropText)
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val currentBitmap = bitmap ?: return@Button
                if (confirming) return@Button
                confirming = true
                scope.launch {
                    try {
                        val selected = quad.copyOf()
                        val cropped = withContext(Dispatchers.Default) {
                            DocumentScan.warp(currentBitmap, selected)
                        }
                        val file = File(
                            context.cacheDir,
                            "crop_${System.currentTimeMillis()}.jpg"
                        )
                        withContext(Dispatchers.IO) {
                            FileOutputStream(file).use { output ->
                                cropped.compress(Bitmap.CompressFormat.JPEG, 95, output)
                            }
                        }
                        confirming = false
                        onCropped(Uri.fromFile(file))
                    } catch (e: Exception) {
                        confirming = false
                        statusNote = "برش ناموفق بود: ${e.message ?: "خطای نامشخص"}"
                    }
                }
            },
            enabled = bitmap != null && !confirming,
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp),
            shape = RoundedCornerShape(theme.buttonCorner),
            colors = ButtonDefaults.buttonColors(
                containerColor = cropAccent,
                contentColor = theme.onPrimary
            )
        ) {
            Icon(
                Icons.Filled.Send,
                contentDescription = null,
                tint = theme.onPrimary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.size(10.dp))
            Text(
                if (confirming) "در حال ارسال…" else "ارسال",
                color = theme.onPrimary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 22.sp
            )
        }
    }
}

package com.vipx.ultimate

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * User-started CameraX analysis. The exact same world-rig adapter, 3D scene
 * builder, cloth runtime and GLES preview are used by the screen-analysis path.
 * Frames are processed in memory and discarded immediately.
 */
@Composable
internal fun LiveCameraPanel(
    garmentEnabled: Boolean,
    garmentColorHex: String,
    garmentStyle: SheerGarmentStyle,
    autoStartRequest: Int,
    onBodyAnalysis: (String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var running by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("الكاميرا متوقفة. شغّلها عند رغبتك.") }
    var detected by remember { mutableStateOf(false) }
    var meshVertices by remember { mutableStateOf<FloatArray?>(null) }
    var meshTriangles by remember { mutableStateOf<IntArray?>(null) }
    var liningTriangles by remember { mutableStateOf<IntArray?>(null) }
    var outerTriangles by remember { mutableStateOf<IntArray?>(null) }
    var occluderTriangles by remember { mutableStateOf<IntArray?>(null) }
    val permissionRequest = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        if (granted) running = true else status = "لم تمنح إذن الكاميرا."
    }

    LaunchedEffect(autoStartRequest) {
        if (autoStartRequest > 0 && !running) {
            if (!permissionGranted) {
                status = "نطلب إذن الكاميرا من Android لبدء التجربة"
                permissionRequest.launch(Manifest.permission.CAMERA)
            } else {
                running = true
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF12263B))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("الكاميرا المباشرة • تحليل محلي", color = Color(0xFF43E0C6))
            Text("يبدأ التحليل بعد اعتماد التصميم ومنح إذن الكاميرا. لا نحفظ الإطارات ولا نرفعها.", color = Color(0xFFA8B9CA))
            Button(
                onClick = { useFrontCamera = !useFrontCamera },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (useFrontCamera) "استخدام الكاميرا الخلفية" else "استخدام الكاميرا الأمامية") }
            if (running) {
                Button(
                    onClick = {
                        running = false
                        detected = false
                        meshVertices = null
                        meshTriangles = null
                        liningTriangles = null
                        outerTriangles = null
                        occluderTriangles = null
                        status = "تم إيقاف الكاميرا والتحليل."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("إيقاف التجربة الحية") }
            }
            if (running && activity != null) {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    CameraXLivePreview(
                    activity = activity,
                    modifier = Modifier.matchParentSize(),
                    garmentColorHex = garmentColorHex,
                    garmentStyle = garmentStyle,
                    useFrontCamera = useFrontCamera,
                    onStatus = { status = it },
                    onDetection = { detected = it },
                    onBodyAnalysis = onBodyAnalysis,
                    onGeometry = { vertices, triangles, lining, outer, occluders ->
                        meshVertices = vertices
                        meshTriangles = triangles
                        liningTriangles = lining
                        outerTriangles = outer
                        occluderTriangles = occluders
                    }
                    )
                    if (garmentEnabled && meshVertices != null && meshTriangles != null) {
                        Vipx3DPreview(
                            meshVertices, meshTriangles, garmentColorHex, garmentStyle,
                            liningIndices = liningTriangles,
                            outerIndices = outerTriangles,
                            occluderIndices = occluderTriangles,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
            }
            if (running) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF43E0C6),
                    trackColor = Color(0xFF29435C)
                )
            }
            Text(status, color = Color.White)
            if (detected) Text("تم رصد وضعية الجسم • اللباس مثبت فوق صورة الكاميرا ويتحرك مع الجسم", color = Color(0xFF43E0C6))
        }
    }
}

@Composable
private fun CameraXLivePreview(
    activity: ComponentActivity,
    modifier: Modifier = Modifier,
    garmentColorHex: String,
    garmentStyle: SheerGarmentStyle,
    useFrontCamera: Boolean,
    onStatus: (String) -> Unit,
    onDetection: (Boolean) -> Unit,
    onBodyAnalysis: (String) -> Unit,
    onGeometry: (FloatArray?, IntArray?, IntArray?, IntArray?, IntArray?) -> Unit
) {
    val context = activity.applicationContext
    val previewView = remember { PreviewView(activity).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    } }
    val cameraExecutor = remember(activity, useFrontCamera) { Executors.newSingleThreadExecutor() }
    val latestGarmentStyle by rememberUpdatedState(garmentStyle)
    val latestBodyAnalysisCallback by rememberUpdatedState(onBodyAnalysis)
    val clothRuntime = remember(activity, useFrontCamera) { Vipx3DClothRuntime() }
    val motionTracker = remember(activity, useFrontCamera) { PoseMotionEventTracker() }
    val processor = remember(activity, useFrontCamera) {
        LiveFrameProcessor(
            context = context,
            onFrame = { frame ->
                val rig = frame?.let { MediaPipeWorldRigAdapter.from(it) }
                val motion = rig?.let { motionTracker.update(it) }
                val bodyReport = if (frame != null && rig != null && motion != null) {
                    BodyAwareGarmentTeam.analyze(frame, rig, latestGarmentStyle, motion)
                        .joinToString("\n") { (role, report) -> "$role: $report" }
                } else ""
                val geometry = if (rig != null) runCatching {
                    val scene = Vipx3DSceneBuilder.build(rig)
                    val occluders = scene.bodyCollisionMeshes.map { it.copy(sourceBone = "occluder-" + it.sourceBone) }
                    val cloth = clothRuntime.update(rig, motion?.event ?: BodyMotionEvent.UNKNOWN)
                    Vipx3DGeometryPacker.pack(occluders + scene.garmentMeshes + cloth)
                }.getOrNull() else null
                activity.runOnUiThread {
                    val poseFound = rig != null
                    onDetection(poseFound)
                    if (bodyReport.isNotBlank()) latestBodyAnalysisCallback(bodyReport)
                    if (!poseFound) {
                        onStatus("الكاميرا تعمل • لم تُكتشف وضعية جسم موثوقة")
                        onGeometry(null, null, null, null, null)
                    } else {
                        onStatus("الكاميرا تعمل • ${motion?.arabicLabel ?: "تتبع الجسم"} • تحديث اللباس ثلاثي الأبعاد")
                        if (geometry != null) onGeometry(geometry.vertices, geometry.triangles, geometry.liningTriangles, geometry.outerTriangles, geometry.occluderTriangles)
                    }
                }
            },
            onError = { error ->
                activity.runOnUiThread { onStatus("خطأ في تحليل الكاميرا: ${error.message ?: "غير معروف"}") }
            }
        )
    }

    DisposableEffect(activity, useFrontCamera) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        onStatus("جارٍ تشغيل الكاميرا...")
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if (disposed) return@addListener
            try {
                val cameraProvider = future.get()
                provider = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { image ->
                    try {
                        val bitmap = image.toBitmap()
                        try {
                            processor.submit(bitmap, image.imageInfo.timestamp / 1_000_000L)
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    } catch (error: Throwable) {
                        activity.runOnUiThread {
                            onStatus("تعذر تجهيز إطار الكاميرا: ${error.message ?: "خطأ"}")
                        }
                    } finally {
                        image.close()
                    }
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    activity,
                    if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                onStatus(if (useFrontCamera) "الكاميرا الأمامية تعمل • وجّهها نحو الجسم" else "الكاميرا الخلفية تعمل • وجّهها نحو الجسم")
            } catch (error: Throwable) {
                onStatus("تعذر تشغيل الكاميرا: ${error.message ?: "خطأ"}")
            }
        }, ContextCompat.getMainExecutor(activity))

        onDispose {
            disposed = true
            runCatching { provider?.unbindAll() }
            cameraExecutor.shutdown()
            processor.close()
            clothRuntime.reset()
            motionTracker.reset()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}

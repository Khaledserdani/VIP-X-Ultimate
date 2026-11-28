package com.vipx.ultimate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Consent-based, video-only screen analysis.
 *
 * Android supplies frames only after the system MediaProjection consent dialog.
 * Frames are held briefly in RAM, passed to the same local pose processor as
 * CameraX, and immediately released. This service does not record, persist,
 * upload, forward, or capture audio. FLAG_SECURE/protected surfaces remain
 * subject to Android's black-frame protection.
 */
internal class ScreenCaptureAnalysisService : Service() {
    companion object {
        const val ACTION_START = "com.vipx.ultimate.action.START_SCREEN_ANALYSIS"
        const val ACTION_STOP = "com.vipx.ultimate.action.STOP_SCREEN_ANALYSIS"
        const val ACTION_OVERLAY_ON = "com.vipx.ultimate.action.GARMENT_OVERLAY_ON"
        const val ACTION_OVERLAY_OFF = "com.vipx.ultimate.action.GARMENT_OVERLAY_OFF"
        const val ACTION_STATUS = "com.vipx.ultimate.action.SCREEN_ANALYSIS_STATUS"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_STATUS = "status"
        const val EXTRA_DETECTED = "detected"
        const val EXTRA_GARMENT_VERTICES = "garment_vertices"
        const val EXTRA_GARMENT_CONTOUR = "garment_contour"
        const val EXTRA_GARMENT_LEGS = "garment_legs"
        const val EXTRA_3D_VERTICES = "garment_3d_vertices"
        const val EXTRA_3D_TRIANGLES = "garment_3d_triangles"
        const val EXTRA_SHOW_OVERLAY = "show_garment_overlay"
        const val EXTRA_GARMENT_COLOR = "garment_color"
        const val EXTRA_GARMENT_STYLE = "garment_style"
        const val EXTRA_BODY_TEAM_REPORT = "body_team_report"
        const val EXTRA_3D_LINING_TRIANGLES = "3d_lining_triangles"
        const val EXTRA_3D_OUTER_TRIANGLES = "3d_outer_triangles"
        const val EXTRA_3D_OCCLUDER_TRIANGLES = "3d_occluder_triangles"
        private const val LIVE_TRYON_PREFS = "vipx_live_tryon_state"
        private const val PREF_CAPTURE_ACTIVE = "screen_capture_active"
        private const val PREF_OVERLAY_ENABLED = "garment_overlay_enabled"
        private const val CHANNEL_ID = "vipx_screen_analysis"
        private const val NOTIFICATION_ID = 7302
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var processor: LiveFrameProcessor? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var stopping = false
    private var showGarmentOverlay = false
    private var overlayView: HybridGarmentOverlayView? = null
    private var overlayManager: WindowManager? = null
    private var overlayColorHex = "#FFFFFF"
    private var overlayStyle = SheerGarmentStyle.CHIFFON_OVERLAY
    private val previewClothRuntime = Vipx3DClothRuntime(rows = 8, columns = 10)
    private val localAiScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var localAiTeamReport = ""
    private var localAiTeamStarted = false
    private val previewMotionTracker = PoseMotionEventTracker()

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCapture("أوقف Android مشاركة الشاشة")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCapture("تم إيقاف تحليل الشاشة")
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_START -> startCapture(intent, startId)
            ACTION_OVERLAY_ON -> {
                showGarmentOverlay = true
                getSharedPreferences(LIVE_TRYON_PREFS, MODE_PRIVATE).edit().putBoolean(PREF_OVERLAY_ENABLED, true).apply()
                overlayColorHex = intent.getStringExtra(EXTRA_GARMENT_COLOR) ?: overlayColorHex
                overlayStyle = runCatching { SheerGarmentStyle.valueOf(intent.getStringExtra(EXTRA_GARMENT_STYLE) ?: overlayStyle.name) }.getOrDefault(overlayStyle)
                attachGarmentOverlay()
            }
            ACTION_OVERLAY_OFF -> {
                showGarmentOverlay = false
                getSharedPreferences(LIVE_TRYON_PREFS, MODE_PRIVATE).edit().putBoolean(PREF_OVERLAY_ENABLED, false).apply()
                detachGarmentOverlay()
            }
            else -> {
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent, startId: Int) {
        if (projection != null) return
        localAiTeamReport = ""
        localAiTeamStarted = false
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
        if (resultCode == 0 || resultData == null) {
            stopCapture("لم تصل موافقة مشاركة الشاشة من Android")
            stopSelf(startId)
            return
        }

        showGarmentOverlay = intent.getBooleanExtra(EXTRA_SHOW_OVERLAY, false)
        overlayColorHex = intent.getStringExtra(EXTRA_GARMENT_COLOR) ?: "#FFFFFF"
        overlayStyle = runCatching { SheerGarmentStyle.valueOf(intent.getStringExtra(EXTRA_GARMENT_STYLE) ?: SheerGarmentStyle.CHIFFON_OVERLAY.name) }.getOrDefault(SheerGarmentStyle.CHIFFON_OVERLAY)

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mediaProjection = manager.getMediaProjection(resultCode, resultData)
            projection = mediaProjection
            getSharedPreferences(LIVE_TRYON_PREFS, MODE_PRIVATE).edit().putBoolean(PREF_CAPTURE_ACTIVE, true).putBoolean(PREF_OVERLAY_ENABLED, showGarmentOverlay).apply()
            mediaProjection.registerCallback(projectionCallback, Handler(mainLooper))

            // Keep the last body-anchored mesh through temporary missed detections; face visibility is irrelevant.
            var lastGarmentVertices: FloatArray? = null
            var lastGarmentContour: FloatArray? = null
            var lastGarmentLegs: List<FloatArray> = emptyList()
            var lastGarmentLegsObservedAtMs = 0L
            var lastGarmentObservedAtMs = 0L
            val motionTracker = PoseMotionEventTracker()
            val maxOverlayPredictionAgeMs = 350L
            // Reuse the exact same on-device pose engine as the live camera path.
            processor = LiveFrameProcessor(
                context = applicationContext,
                onFrame = { frame ->
                    val mesh = frame?.takeIf { it.hasReliablePose() }?.let { PoseGarmentRig.build(it) }
                    val rig3D = frame?.takeIf { it.hasReliablePose() }?.let { MediaPipeWorldRigAdapter.from(it) }
                    val motion = rig3D?.let { motionTracker.update(it) }
                    val bodyTeamReport = if (frame != null && rig3D != null && motion != null) {
                        BodyAwareGarmentTeam.analyze(frame, rig3D, overlayStyle, motion)
                            .joinToString("\n") { (role, report) -> "$role: $report" }
                    } else ""
                    // Run the four Qwen specialists once per screen-capture session,
                    // after a reliable pose arrives. The deterministic on-device
                    // body team remains available even when Qwen has not been downloaded.
                    if (frame != null && rig3D != null && motion != null && !localAiTeamStarted) {
                        localAiTeamStarted = true
                        localAiScope.launch {
                            localAiTeamReport = runCatching {
                                if (!LocalLlmRuntime.isReady() && LocalLlmRuntime.isModelDownloaded(applicationContext)) {
                                    LocalLlmRuntime.initialize(applicationContext)
                                }
                                if (LocalLlmRuntime.isReady()) {
                                    LocalLlmRuntime.analyzeGarmentTeam(
                                        "التصميم المختار", overlayColorHex, overlayStyle.name, bodyTeamReport
                                    ).joinToString("\\n") { (role, report) -> "$role: $report" }
                                } else {
                                    "الذكاء المحلي Qwen غير مفعّل: نزّل النموذج مرة واحدة من داخل VIP X لتشغيل المراجعة الذكية."
                                }
                            }.getOrElse { error -> "تعذر تشغيل فريق Qwen المحلي: ${error.message ?: "خطأ"}" }
                        }
                    }
                    val freshVertices = mesh?.takeIf { it.valid }?.vertices
                        ?.flatMap { listOf(it.x, it.y) }?.toFloatArray()
                    val freshContour = mesh?.takeIf { it.valid }?.torsoContour
                        ?.takeIf { it.size >= 24 }?.flatMap { listOf(it.x, it.y) }?.toFloatArray()
                    val freshLegs = mesh?.takeIf { it.valid }?.legContours?.map { panel ->
                        panel.flatMap { listOf(it.x, it.y) }.toFloatArray()
                    } ?: emptyList()
                    val nowMs = SystemClock.elapsedRealtime()
                    if (freshVertices != null) {
                        lastGarmentVertices = freshVertices
                        lastGarmentContour = freshContour
                        lastGarmentObservedAtMs = nowMs
                        // Do not erase both trouser legs because one knee/ankle
                        // was briefly occluded during a jump or crossing step.
                        if (freshLegs.size >= 2 ||
                            lastGarmentLegsObservedAtMs == 0L ||
                            nowMs - lastGarmentLegsObservedAtMs > maxOverlayPredictionAgeMs
                        ) {
                            lastGarmentLegs = freshLegs
                            lastGarmentLegsObservedAtMs = if (freshLegs.isNotEmpty()) nowMs else 0L
                        }
                    }
                    if (lastGarmentLegsObservedAtMs > 0L &&
                        nowMs - lastGarmentLegsObservedAtMs > maxOverlayPredictionAgeMs
                    ) {
                        lastGarmentLegs = emptyList()
                        lastGarmentLegsObservedAtMs = 0L
                    }
                    val predictionAgeMs = nowMs - lastGarmentObservedAtMs
                    val vertices = freshVertices ?: lastGarmentVertices?.takeIf {
                        lastGarmentObservedAtMs > 0L && predictionAgeMs in 0L..maxOverlayPredictionAgeMs
                    }
                    val contour = if (vertices == null) null else freshContour ?: lastGarmentContour
                    if (vertices == null) {
                        lastGarmentVertices = null
                        lastGarmentContour = null
                        lastGarmentLegs = emptyList()
                        lastGarmentLegsObservedAtMs = 0L
                    }
                    publish(
                        status = when {
                            freshVertices != null -> "تحليل البث يعمل • ${motion?.arabicLabel ?: "تتبع الجسم"} • القالب مثبت على الجسم"
                            vertices != null -> "تعذر تحديث النقاط مؤقتاً • تثبيت قصير للقالب على آخر موضع موثوق"
                            else -> "تحليل البث يعمل • في انتظار ظهور منطقة جسم واضحة"
                        },
                        detected = vertices != null,
                        garmentVertices = vertices,
                        garmentContour = contour,
                        garmentLegs = if (vertices == null) emptyList() else lastGarmentLegs,
                        garmentRig3D = rig3D,
                        bodyTeamReport = listOf(bodyTeamReport, localAiTeamReport).filter { it.isNotBlank() }.joinToString("\n")
                    )
                },
                onError = { error ->
                    publish("تعذر تحليل إطار الشاشة: ${error.message ?: "خطأ"}", false)
                }
            )

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.getRealMetrics(metrics)
            val sourceWidth = metrics.widthPixels.coerceAtLeast(1)
            val sourceHeight = metrics.heightPixels.coerceAtLeast(1)
            // Downscale the virtual display itself, not only the bitmap after
            // capture. This bounds ImageReader buffers and avoids allocating
            // several full-resolution phone-screen bitmaps on low-memory devices.
            val captureScale = minOf(
                1f,
                640f / maxOf(sourceWidth, sourceHeight)
            )
            val width = (sourceWidth * captureScale).toInt().coerceAtLeast(1)
            val height = (sourceHeight * captureScale).toInt().coerceAtLeast(1)
            val density = metrics.densityDpi

            captureThread = HandlerThread("VIPX-ScreenFrames").also { it.start() }
            captureHandler = Handler(captureThread!!.looper)
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ source ->
                val image = try { source.acquireLatestImage() } catch (_: Throwable) { null }
                    ?: return@setOnImageAvailableListener
                consumeFrame(image)
            }, captureHandler)

            virtualDisplay = mediaProjection.createVirtualDisplay(
                "VIP X body analysis",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )
            if (showGarmentOverlay) attachGarmentOverlay()
            publish("تحليل الشاشة نشط • الإطارات مؤقتة ولا تُحفظ أو تُرسل", false)
        } catch (error: Throwable) {
            stopCapture("تعذر بدء تحليل الشاشة: ${error.message ?: "خطأ غير معروف"}")
            stopSelf(startId)
        }
    }

    private fun consumeFrame(image: Image) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride <= 0 || rowStride <= 0) return
            val paddedWidth = rowStride / pixelStride
            if (paddedWidth < image.width) return

            val padded = Bitmap.createBitmap(
                paddedWidth,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            try {
                plane.buffer.rewind()
                padded.copyPixelsFromBuffer(plane.buffer)
                val cropped = if (paddedWidth == image.width) null
                    else Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                val source = cropped ?: padded
                try {
                    // Bound inference memory and latency on mid-range Android phones.
                    val maxDimension = 640
                    val scale = minOf(
                        1f,
                        maxDimension.toFloat() / maxOf(source.width, source.height)
                    )
                    val targetWidth = (source.width * scale).toInt().coerceAtLeast(1)
                    val targetHeight = (source.height * scale).toInt().coerceAtLeast(1)
                    val frame = if (targetWidth == source.width && targetHeight == source.height)
                        source
                    else Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
                    try {
                        processor?.submit(frame, SystemClock.elapsedRealtime())
                    } finally {
                        if (frame !== source && !frame.isRecycled) frame.recycle()
                    }
                } finally {
                    if (cropped != null && !cropped.isRecycled) cropped.recycle()
                }
            } finally {
                if (!padded.isRecycled) padded.recycle()
            }
        } catch (error: Throwable) {
            publish("تعذر تجهيز إطار الشاشة: ${error.message ?: "خطأ"}", false)
        } finally {
            image.close()
        }
    }

    private fun publish(
        status: String,
        detected: Boolean,
        garmentVertices: FloatArray? = null,
        garmentContour: FloatArray? = null,
        garmentLegs: List<FloatArray> = emptyList(),
        garmentRig3D: ArticulatedRig3D? = null,
        bodyTeamReport: String = ""
    ) {
        if (showGarmentOverlay) Handler(mainLooper).post {
            val activeOverlay = overlayView
            if (garmentVertices != null) {
                if (garmentRig3D != null) activeOverlay?.update3D(garmentRig3D, overlayColorHex, overlayStyle)
                else activeOverlay?.update2D(garmentVertices, overlayColorHex, overlayStyle, garmentContour, garmentLegs)
            } else {
                // Remove stale garment pixels as soon as the body-tracking hold expires.
                activeOverlay?.clear()
            }
        }
        // publish() can be called from both the capture worker and main thread
        // (for example when the overlay permission changes). Keep the stateful
        // preview cloth solver serialized across those call sites.
        val packedPreview = synchronized(previewClothRuntime) {
            val previewMeshes = if (garmentRig3D != null) {
                runCatching {
                    val motion = previewMotionTracker.update(garmentRig3D)
                    Vipx3DSceneBuilder.build(garmentRig3D).let { scene ->
                        scene.bodyCollisionMeshes.map { it.copy(sourceBone = "occluder-" + it.sourceBone) } +
                            scene.garmentMeshes
                    } + previewClothRuntime.update(garmentRig3D, motion.event)
                }.getOrDefault(emptyList())
            } else {
                previewClothRuntime.reset()
                previewMotionTracker.reset()
                emptyList()
            }
            Vipx3DGeometryPacker.pack(previewMeshes)
        }
        sendBroadcast(
            Intent(ACTION_STATUS)
                .setPackage(packageName)
                .putExtra(EXTRA_STATUS, status)
                .putExtra(EXTRA_DETECTED, detected)
                .putExtra(EXTRA_GARMENT_VERTICES, garmentVertices)
                .putExtra(EXTRA_GARMENT_CONTOUR, garmentContour)
                .putExtra(EXTRA_GARMENT_LEGS, ArrayList(garmentLegs))
                .putExtra(EXTRA_3D_VERTICES, packedPreview?.vertices)
                .putExtra(EXTRA_3D_TRIANGLES, packedPreview?.triangles)
                .putExtra(EXTRA_3D_LINING_TRIANGLES, packedPreview?.liningTriangles)
                .putExtra(EXTRA_3D_OUTER_TRIANGLES, packedPreview?.outerTriangles)
                .putExtra(EXTRA_3D_OCCLUDER_TRIANGLES, packedPreview?.occluderTriangles)
                .putExtra(EXTRA_BODY_TEAM_REPORT, bodyTeamReport)
        )
    }

    private fun attachGarmentOverlay() {
        if (!showGarmentOverlay || projection == null) return
        if (!Settings.canDrawOverlays(this)) {
            publish("تحليل الشاشة يعمل؛ امنح إذن الظهور فوق التطبيقات لإظهار الملابس خارج VIP X", false)
            return
        }
        if (overlayView != null) return
        runCatching {
            val manager = getSystemService(WINDOW_SERVICE) as WindowManager
            val view = HybridGarmentOverlayView(this)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            manager.addView(view, params)
            overlayManager = manager
            overlayView = view
            publish("الملابس الافتراضية ظاهرة فوق التطبيقات الأخرى", false)
        }.onFailure {
            overlayView = null
            overlayManager = null
            publish("تعذر إظهار الطبقة العائمة", false)
        }
    }

    private fun detachGarmentOverlay() {
        val view = overlayView ?: return
        runCatching { overlayManager?.removeView(view) }
        overlayView = null
        overlayManager = null
    }

    private fun stopCapture(message: String) {
        if (stopping) return
        stopping = true
        showGarmentOverlay = false
        getSharedPreferences(LIVE_TRYON_PREFS, MODE_PRIVATE).edit().putBoolean(PREF_CAPTURE_ACTIVE, false).putBoolean(PREF_OVERLAY_ENABLED, false).apply()
        detachGarmentOverlay()
        previewClothRuntime.reset()
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { processor?.close() }
        processor = null
        runCatching { projection?.unregisterCallback(projectionCallback) }
        val oldProjection = projection
        projection = null
        runCatching { oldProjection?.stop() }
        captureHandler = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        publish(message, false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopping = false
    }

    override fun onDestroy() {
        stopCapture("توقف تحليل الشاشة")
        localAiScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "تحليل الشاشة في VIP X",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "إشعار واضح أثناء تحليل الشاشة بموافقة المستخدم" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureAnalysisService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            7303,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("VIP X • تحليل الشاشة")
            .setContentText("تحليل محلي مؤقت — اضغط إيقاف لإنهائه")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "إيقاف التحليل", stopPendingIntent)
            .build()
    }
}

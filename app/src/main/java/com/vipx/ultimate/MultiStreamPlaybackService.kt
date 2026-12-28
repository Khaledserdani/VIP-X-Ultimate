package com.vipx.ultimate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.core.app.NotificationCompat
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Owns up to four independent stream players.
 * Player instances are not tied to an Activity lifecycle. User-started streams
 * continue while the grid is hidden; audio remains muted unless the user selects
 * one stream, and video surfaces can detach/re-attach without stopping playback.
 * Access remains in-process only.
 */
internal fun shouldKeepLiveStreamPlaying(
    hasVisiblePlayerView: Boolean,
    isSelectedAudioStream: Boolean,
    hasAudioFocus: Boolean
): Boolean = hasVisiblePlayerView || (isSelectedAudioStream && hasAudioFocus)
 
/**
 * A PlayerView being registered is not enough to prove video can be rendered.
 * Require the complete view hierarchy and the actual Media3 output surface to
 * be visible, attached, laid out, and backed by a live Android surface/texture.
 */
/**
 * View.isShown() checks ancestor visibility, but not their alpha values.
 * Walk the View hierarchy so a fully transparent parent cannot make an
 * invisible preview pass the rendered-output acceptance gate.
 */
private fun hasVisibleAlphaHierarchy(view: View): Boolean {
    if (!view.isShown) return false
    var current: View? = view
    while (current != null) {
        if (current.visibility != View.VISIBLE || current.alpha <= 0f) return false
        current = current.parent as? View
    }
    return true
}

private fun isRenderableVideoOutput(view: PlayerView): Boolean {
    if (!view.isAttachedToWindow || !hasVisibleAlphaHierarchy(view) ||
        view.width <= 0 || view.height <= 0
    ) return false

    val output = view.videoSurfaceView ?: return false
    if (!output.isAttachedToWindow || !hasVisibleAlphaHierarchy(output) ||
        output.width <= 0 || output.height <= 0
    ) return false

    return when (output) {
        is SurfaceView -> output.holder.surface.isValid
        is TextureView -> output.isAvailable
        else -> false
    }
}

@OptIn(UnstableApi::class)
class MultiStreamPlaybackService : MediaSessionService() {
    inner class LocalBinder : Binder() {
        fun service(): MultiStreamPlaybackService = this@MultiStreamPlaybackService
    }

    private val binder = LocalBinder()
    private var mediaSession: MediaSession? = null
    private var mediaSessionStreamUrl: String? = null
    private val players = linkedMapOf<String, ExoPlayer>()
    private val retryHandler = Handler(Looper.getMainLooper())
    private val networkRetryCounts = mutableMapOf<String, Int>()
    private val pendingRetries = mutableMapOf<String, Runnable>()
    // Every UI PlayerView is registered here so it can be detached synchronously
    // before its ExoPlayer is released, including Compose grid previews.
    private val attachedPlayerViews = linkedMapOf<String, MutableSet<PlayerView>>()
    private val gridPlayerViews = linkedMapOf<String, MutableSet<PlayerView>>()
    // A full-screen surface temporarily owns this stream and must not be displaced
    // by a floating-preview window created while the activity is visible.
    private val fullScreenPlayerViews = linkedMapOf<String, PlayerView>()
    // Surface attachment/layout can change after Compose's AndroidView factory/update
    // callbacks. Observe those transitions so playback is reevaluated once a view is
    // actually attached and measured, not only when it is first registered.
    private val surfaceLifecycleListeners = linkedMapOf<
        PlayerView,
        Pair<android.view.View.OnAttachStateChangeListener, android.view.View.OnLayoutChangeListener>
    >()
    private var gridVisible = false
    private var audioStreamUrl: String? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var focusRequestActive = false
    private var audioDucked = false
    private val streamsChangedListeners = linkedSetOf<() -> Unit>()
    private var audioSelectionChangedListener: ((String?) -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == "androidx.media3.session.MediaSessionService") super.onBind(intent)
        else binder

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    private val mediaSessionCallback = object : MediaSession.Callback {
        override fun onPlayerInteractionFinished(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            playerCommands: Player.Commands
        ) {
            if (playerCommands.contains(Player.COMMAND_STOP)) {
                mediaSessionStreamUrl?.let(::stopStream)
            }
        }
    }

    private fun updateMediaSessionTarget() {
        val targetUrl = audioStreamUrl?.takeIf { players.containsKey(it) } ?: players.keys.firstOrNull()
        val targetPlayer = targetUrl?.let(players::get)
        if (targetUrl == null || targetPlayer == null) {
            mediaSession?.release()
            mediaSession = null
            mediaSessionStreamUrl = null
            return
        }
        val current = mediaSession
        if (current == null) {
            val stopButton = CommandButton.Builder(CommandButton.ICON_STOP)
                .setDisplayName("إيقاف")
                .setPlayerCommand(Player.COMMAND_STOP)
                .build()
            mediaSession = MediaSession.Builder(this, targetPlayer)
                .setCallback(mediaSessionCallback)
                .setMediaButtonPreferences(listOf(stopButton))
                .build()
            mediaSessionStreamUrl = targetUrl
        } else if (mediaSessionStreamUrl != targetUrl) {
            current.setPlayer(targetPlayer)
            mediaSessionStreamUrl = targetUrl
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioManager = getSystemService(AudioManager::class.java)
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener(::onAudioFocusChanged, Handler(Looper.getMainLooper()))
            .setWillPauseWhenDucked(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            stopAll()
            return START_NOT_STICKY
        }
        // Let MediaSessionService process platform media-button intents.
        return super.onStartCommand(intent, flags, startId)
    }

    @Synchronized
    fun playStream(url: String, drmEnabled: Boolean, licenseUrl: String, authorization: String) {
        val uri = Uri.parse(url)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank()) { "يجب استخدام رابط بث HTTPS صالح" }
        require(players.size < MAX_STREAMS || players.containsKey(url)) { "الحد الأقصى أربعة بثوث متزامنة" }
        if (players.containsKey(url)) return // keep an already-running stream alive when the grid is reopened
        if (drmEnabled) {
            require(AuthorizationVault.isValidAuthorization(authorization)) {
                "Authorization غير صالح؛ أزل الأسطر الجديدة أو اختصر القيمة"
            }
        }
        val license = if (drmEnabled) Uri.parse(licenseUrl) else null
        require(!drmEnabled || (license?.scheme == "https" && !license.host.isNullOrBlank())) {
            "رابط ترخيص Widevine غير صالح"
        }
        val item = if (drmEnabled) {
            val drm = MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID).setLicenseUri(license!!)
            if (authorization.isNotBlank()) drm.setLicenseRequestHeaders(mapOf("Authorization" to authorization))
            MediaItem.Builder().setUri(uri).setDrmConfiguration(drm.build()).build()
        } else MediaItem.fromUri(uri)
        // Each of the four independent players gets a smaller target buffer.
        // This is a LoadControl target, not a hard process-memory cap.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                1_000, // minimum buffer
                8_000, // maximum buffer
                500,   // buffer required to start playback
                1_000  // buffer required after rebuffering
            )
            .setTargetBufferBytes(8 * 1024 * 1024)
            .setBackBuffer(0, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            // The service arbitrates focus for the single audible preview; muted
            // players must not independently compete for system audio focus.
            .setAudioAttributes(
                Media3AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                false
            )
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                handlePlayerError(url, player, error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    networkRetryCounts.remove(url)
                    pendingRetries.remove(url)?.let(retryHandler::removeCallbacks)
                }
            }
        })
        try {
            player.volume = 0f // previews stay muted until the user selects one audio stream
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.setMediaItem(item)
            players[url] = player
            updateMediaSessionTarget()
            player.prepare()
            player.playWhenReady = true
            // A bound-only service may have lost its started state after the last
            // stream stopped or failed. Re-start it before foreground promotion so
            // restored streams and manual retries share a valid service lifecycle.
            startService(Intent(this, MultiStreamPlaybackService::class.java))
            updateNotification()
            notifyStreamsChanged()
        } catch (error: Throwable) {
            if (players[url] === player) players.remove(url)
            updateMediaSessionTarget()
            player.release()
            if (audioStreamUrl == url) audioStreamUrl = null
            if (players.isEmpty()) stopPlaybackService()
            else updateNotification()
            notifyStreamsChanged()
            throw error
        }
    }

    @Synchronized
    fun addStreamsChangedListener(listener: () -> Unit) {
        streamsChangedListeners.add(listener)
    }

    @Synchronized
    fun removeStreamsChangedListener(listener: () -> Unit) {
        streamsChangedListeners.remove(listener)
    }

    private fun notifyStreamsChanged() {
        streamsChangedListeners.toList().forEach { listener -> listener() }
    }

    private fun notifyAudioSelectionChanged() {
        audioSelectionChangedListener?.invoke(audioStreamUrl)
    }

    @Synchronized
    fun setAudioSelectionChangedListener(listener: ((String?) -> Unit)?) {
        audioSelectionChangedListener = listener
    }

    @Synchronized
    fun activeStreamUrls(): List<String> = players.keys.toList()

    @Synchronized
    fun floatingPreviewStreamUrls(): List<String> =
        players.keys.filterNot { it in fullScreenPlayerViews }

    @Synchronized
    fun playerFor(url: String): ExoPlayer? = players[url]

    @Synchronized
    fun hasVisibleGridOutput(url: String): Boolean {
        val player = players[url] ?: return false
        // A registered PlayerView is not necessarily on-screen: Compose can retain
        // an AndroidView while its Activity is stopped or the view is being detached.
        // Count output as visible only while the actual surface host is attached,
        // laid out, visible, and still bound to this exact service-owned player.
        return gridVisible && gridPlayerViews[url].orEmpty().any { view ->
            view.player === player && isRenderableVideoOutput(view)
        }
    }

    @Synchronized
    private fun registerSurfaceLifecycle(url: String, view: PlayerView) {
        if (surfaceLifecycleListeners.containsKey(view)) return
        val attachListener = object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                synchronized(this@MultiStreamPlaybackService) { updatePlaybackState(url) }
            }
            override fun onViewDetachedFromWindow(v: android.view.View) {
                synchronized(this@MultiStreamPlaybackService) { updatePlaybackState(url) }
            }
        }
        val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            synchronized(this@MultiStreamPlaybackService) { updatePlaybackState(url) }
        }
        surfaceLifecycleListeners[view] = attachListener to layoutListener
        view.addOnAttachStateChangeListener(attachListener)
        view.addOnLayoutChangeListener(layoutListener)
    }

    @Synchronized
    private fun unregisterSurfaceLifecycle(view: PlayerView) {
        surfaceLifecycleListeners.remove(view)?.let { (attachListener, layoutListener) ->
            view.removeOnAttachStateChangeListener(attachListener)
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }

    @Synchronized
    fun attachPlayerView(url: String, view: PlayerView) {
        registerSurfaceLifecycle(url, view)
        attachedPlayerViews.getOrPut(url) { linkedSetOf() }.add(view)
        // A Media3 video renderer has one active output surface per player. When the
        // floating window takes ownership, detach the grid surface rather than
        // competing with it; the grid surface is restored when the overlay detaches.
        gridPlayerViews[url].orEmpty().forEach { gridView -> gridView.player = null }
        attachedPlayerViews[url].orEmpty().filter { it !== view }.forEach { other ->
            if (other !in gridPlayerViews[url].orEmpty()) other.player = null
        }
        view.player = players[url]
        updatePlaybackState(url)
    }

    @Synchronized
    fun attachFullScreenPlayerView(url: String, view: PlayerView) {
        fullScreenPlayerViews[url] = view
        attachPlayerView(url, view)
        notifyStreamsChanged()
    }

    @Synchronized
    fun detachFullScreenPlayerView(url: String, view: PlayerView) {
        if (fullScreenPlayerViews[url] === view) fullScreenPlayerViews.remove(url)
        detachPlayerView(url, view)
        notifyStreamsChanged()
    }

    @Synchronized
    fun attachGridPlayerView(url: String, view: PlayerView) {
        registerSurfaceLifecycle(url, view)
        gridPlayerViews.getOrPut(url) { linkedSetOf() }.add(view)
        attachedPlayerViews.getOrPut(url) { linkedSetOf() }.add(view)
        if (hasFloatingPlayerView(url)) {
            view.player = null
        } else {
            gridPlayerViews[url].orEmpty().filter { it !== view }.forEach { other -> other.player = null }
            view.player = if (gridVisible) players[url] else null
        }
        updatePlaybackState(url)
    }

    private fun hasFloatingPlayerView(url: String): Boolean =
        attachedPlayerViews[url].orEmpty().any { view -> view !in gridPlayerViews[url].orEmpty() }

    private fun restoreGridOutputIfAvailable(url: String) {
        if (!gridVisible || hasFloatingPlayerView(url)) return
        val player = players[url]
        gridPlayerViews[url].orEmpty().forEachIndexed { index, view ->
            view.player = if (index == 0) player else null
        }
    }

    @Synchronized
    fun detachGridPlayerView(url: String, view: PlayerView) {
        gridPlayerViews[url]?.let { views ->
            views.remove(view)
            if (views.isEmpty()) gridPlayerViews.remove(url)
        }
        attachedPlayerViews[url]?.let { views ->
            views.remove(view)
            if (views.isEmpty()) attachedPlayerViews.remove(url)
        }
        view.player = null
        unregisterSurfaceLifecycle(view)
        restoreGridOutputIfAvailable(url)
        updatePlaybackState(url)
    }

    @Synchronized
    fun setGridVisible(visible: Boolean) {
        if (gridVisible == visible) return
        gridVisible = visible
        players.keys.toList().forEach { url ->
            if (visible) restoreGridOutputIfAvailable(url)
            else gridPlayerViews[url].orEmpty().forEach { view -> view.player = null }
        }
        updateAllPlaybackStates()
    }

    @Synchronized
    fun detachPlayerView(url: String, view: PlayerView) {
        attachedPlayerViews[url]?.let { views ->
            views.remove(view)
            if (views.isEmpty()) attachedPlayerViews.remove(url)
        }
        view.player = null
        unregisterSurfaceLifecycle(view)
        restoreGridOutputIfAvailable(url)
        updatePlaybackState(url)
    }

    private fun detachPlayerViews(url: String) {
        attachedPlayerViews.remove(url)?.forEach { view ->
            view.player = null
            unregisterSurfaceLifecycle(view)
        }
        gridPlayerViews.remove(url)
        fullScreenPlayerViews.remove(url)
        updatePlaybackState(url)
    }

    private fun updatePlaybackState(url: String) {
        val player = players[url] ?: return
        // A live decoder should run only while a real presentation surface is bound,
        // or while this stream is the selected audible route and still owns audio focus.
        // Grid surfaces are cleared when the grid stops; floating/full-screen surfaces
        // remain registered while they own presentation. This avoids hidden muted
        // previews consuming decoder, network, and battery resources in the background.
        val hasVisiblePlayerView = attachedPlayerViews[url].orEmpty().any { view ->
            // Keep lifecycle ownership separate from the stricter rendered-output
            // acceptance gate. Surface creation is asynchronous; pausing the player
            // until SurfaceHolder reports validity could prevent the first frame and
            // leave no callback path to resume it.
            view.player === player &&
                view.isAttachedToWindow &&
                view.isShown &&
                view.width > 0 &&
                view.height > 0 &&
                view.alpha > 0f
        }
        val isSelectedAudioStream = audioStreamUrl == url
        player.playWhenReady = shouldKeepLiveStreamPlaying(
            hasVisiblePlayerView,
            isSelectedAudioStream,
            hasAudioFocus
        )
    }

    private fun updateAllPlaybackStates() {
        players.keys.toList().forEach(::updatePlaybackState)
    }

    private fun detachAllPlayerViews() {
        attachedPlayerViews.values.flatten().forEach { view ->
            view.player = null
            unregisterSurfaceLifecycle(view)
        }
        attachedPlayerViews.clear()
        gridPlayerViews.clear()
    }

    /** Route audible output from one selected stream while visible previews continue. */
    @Synchronized
    fun selectAudioStream(url: String?): Boolean {
        require(url == null || players.containsKey(url)) { "البث الصوتي غير موجود" }
        if (url == null) {
            audioStreamUrl = null
            applyPreviewVolumes()
            abandonPreviewAudioFocus()
            updateMediaSessionTarget()
            updateAllPlaybackStates()
            notifyAudioSelectionChanged()
            return true
        }
        if (!requestPreviewAudioFocus()) {
            audioStreamUrl = null
            applyPreviewVolumes()
            abandonPreviewAudioFocus()
            updateMediaSessionTarget()
            updateAllPlaybackStates()
            notifyAudioSelectionChanged()
            return false
        }
        audioStreamUrl = url
        updateMediaSessionTarget()
        applyPreviewVolumes()
        updateAllPlaybackStates()
        notifyAudioSelectionChanged()
        return true
    }

    private fun requestPreviewAudioFocus(): Boolean {
        val manager = audioManager ?: return false
        val request = audioFocusRequest ?: return false
        if (focusRequestActive) return hasAudioFocus
        val result = manager.requestAudioFocus(request)
        focusRequestActive = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        hasAudioFocus = focusRequestActive
        return hasAudioFocus
    }

    private fun abandonPreviewAudioFocus() {
        if (focusRequestActive) {
            audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        }
        focusRequestActive = false
        hasAudioFocus = false
        audioDucked = false
    }

    @Synchronized
    private fun onAudioFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                focusRequestActive = true
                hasAudioFocus = true
                audioDucked = false
                applyPreviewVolumes()
                updateAllPlaybackStates()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                audioDucked = true
                applyPreviewVolumes()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                applyPreviewVolumes()
                updateAllPlaybackStates()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                focusRequestActive = false
                audioStreamUrl = null
                audioDucked = false
                applyPreviewVolumes()
                abandonPreviewAudioFocus()
                updateMediaSessionTarget()
                updateAllPlaybackStates()
                notifyAudioSelectionChanged()
            }
        }
    }

    private fun applyPreviewVolumes() {
        players.forEach { (streamUrl, player) ->
            player.volume = when {
                streamUrl != audioStreamUrl || !hasAudioFocus -> 0f
                audioDucked -> 0.2f
                else -> 1f
            }
        }
    }

    @Synchronized
    fun selectedAudioStream(): String? = audioStreamUrl

    @Synchronized
    fun stopStream(url: String) {
        pendingRetries.remove(url)?.let(retryHandler::removeCallbacks)
        networkRetryCounts.remove(url)
        val removedPlayer = players.remove(url)
        fullScreenPlayerViews.remove(url)
        updateMediaSessionTarget()
        if (audioStreamUrl == url) {
            audioStreamUrl = null
            abandonPreviewAudioFocus()
        }
        if (players.isEmpty()) stopPlaybackService()
        else updateNotification()
        notifyAudioSelectionChanged()
        // Detach grid and overlay PlayerViews before releasing their shared player.
        detachPlayerViews(url)
        notifyStreamsChanged()
        removedPlayer?.release()
    }

    @Synchronized
    fun stopAll() {
        pendingRetries.values.forEach(retryHandler::removeCallbacks)
        pendingRetries.clear()
        networkRetryCounts.clear()
        val removedPlayers = players.values.toList()
        mediaSession?.release()
        mediaSession = null
        mediaSessionStreamUrl = null
        players.clear()
        fullScreenPlayerViews.clear()
        audioStreamUrl = null
        abandonPreviewAudioFocus()
        stopPlaybackService()
        notifyAudioSelectionChanged()
        // Detach every registered grid/overlay view while players are still valid.
        detachAllPlayerViews()
        notifyStreamsChanged()
        removedPlayers.forEach { it.release() }
    }

    @Synchronized
    private fun handlePlayerError(
        url: String,
        failedPlayer: ExoPlayer,
        error: androidx.media3.common.PlaybackException
    ) {
        if (players[url] !== failedPlayer) return

        // Retry only transient network failures. Authorization, DRM, malformed
        // media and decoder errors follow the normal failure path unchanged.
        val isTransientNetworkError = error.errorCode ==
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode ==
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

        val attempts = networkRetryCounts[url] ?: 0
        if (isTransientNetworkError && attempts < MAX_NETWORK_RETRIES) {
            pendingRetries.remove(url)?.let(retryHandler::removeCallbacks)
            val nextAttempt = attempts + 1
            networkRetryCounts[url] = nextAttempt
            val delayMs = RETRY_BASE_DELAY_MS * (1L shl (nextAttempt - 1))
            val retry = Runnable {
                synchronized(this) {
                    pendingRetries.remove(url)
                    if (players[url] !== failedPlayer) return@synchronized
                    runCatching {
                        failedPlayer.prepare()
                        updatePlaybackState(url)
                    }.onFailure {
                        handlePlayerError(url, failedPlayer, error)
                    }
                }
            }
            pendingRetries[url] = retry
            retryHandler.postDelayed(retry, delayMs)
            return
        }

        pendingRetries.remove(url)?.let(retryHandler::removeCallbacks)
        networkRetryCounts.remove(url)
        players.remove(url)
        fullScreenPlayerViews.remove(url)
        updateMediaSessionTarget()
        if (audioStreamUrl == url) {
            audioStreamUrl = null
            abandonPreviewAudioFocus()
        }
        if (players.isEmpty()) stopPlaybackService()
        else updateNotification()
        notifyAudioSelectionChanged()
        detachPlayerViews(url)
        notifyStreamsChanged()
        failedPlayer.release()
    }

    private fun stopPlaybackService() {
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            NOTIFICATION_ID,
            Intent(this, MultiStreamPlaybackService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("VIP X • تشغيل البثوث")
            .setContentText("يعمل الآن ${players.size} من 4 بثوث متزامنة")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(android.R.drawable.ic_media_pause, "إيقاف الكل", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "تشغيل البثوث", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        pendingRetries.values.forEach(retryHandler::removeCallbacks)
        pendingRetries.clear()
        networkRetryCounts.clear()
        val remainingPlayers = players.values.toList()
        mediaSession?.release()
        mediaSession = null
        mediaSessionStreamUrl = null
        players.clear()
        fullScreenPlayerViews.clear()
        audioStreamUrl = null
        abandonPreviewAudioFocus()
        audioFocusRequest = null
        audioManager = null
        streamsChangedListeners.clear()
        audioSelectionChangedListener = null
        detachAllPlayerViews()
        remainingPlayers.forEach { it.release() }
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP_ALL = "com.vipx.ultimate.STOP_ALL_STREAMS"
        private const val CHANNEL_ID = "vipx_multi_stream"
        private const val NOTIFICATION_ID = 4204
        const val MAX_STREAMS = 4
        private const val MAX_NETWORK_RETRIES = 3
        private const val RETRY_BASE_DELAY_MS = 1_000L
    }
}

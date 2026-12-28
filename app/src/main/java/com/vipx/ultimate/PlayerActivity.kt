package com.vipx.ultimate

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Full-screen surface for a stream already owned by MultiStreamPlaybackService.
 * The activity never creates a second ExoPlayer: grid, floating previews and
 * full-screen playback all attach/detach surfaces from the same service player.
 */
class PlayerActivity : ComponentActivity() {
    private var playbackService: MultiStreamPlaybackService? = null
    private var activePlayer by mutableStateOf<ExoPlayer?>(null)
    private var playbackMessage by mutableStateOf("جارٍ الاتصال بمحرك البث الموحد…")
    private var playerView: PlayerView? = null
    private var isBound = false
    private var streamUrl = ""
    private var drmEnabled = false
    private var licenseUrl = ""
    private var authorization = ""

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            playbackMessage = when (playbackState) {
                Player.STATE_BUFFERING -> "جارٍ تحميل البث…"
                Player.STATE_READY -> if (activePlayer?.isPlaying == true) "البث يعمل" else "البث جاهز"
                Player.STATE_ENDED -> "انتهى البث"
                Player.STATE_IDLE -> "في انتظار البث…"
                else -> playbackMessage
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (activePlayer?.playbackState == Player.STATE_READY) {
                playbackMessage = if (isPlaying) "البث يعمل" else "البث جاهز"
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            playbackMessage = when {
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "انقطع الاتصال مؤقتاً؛ يحاول محرك البث إعادة الاتصال تلقائياً…"
                error.errorCodeName.contains("DRM", ignoreCase = true) ->
                    "تعذر التحقق من ترخيص Widevine؛ تحقق من صلاحية الترخيص وبيانات الوصول."
                error.errorCodeName.contains("DECODER", ignoreCase = true) ->
                    "تعذر فك ترميز الفيديو على هذا الجهاز."
                else -> "تعذر تشغيل البث: ${error.errorCodeName}"
            }
        }
    }

    private val playbackConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val engine = (binder as? MultiStreamPlaybackService.LocalBinder)?.service()
            if (engine == null) {
                playbackMessage = "تعذر الاتصال بمحرك البث الموحد."
                return
            }
            playbackService = engine
            try {
                // Normal grid handoff finds the already-running player. This fallback
                // also makes an explicitly launched full-screen activity recoverable.
                if (engine.playerFor(streamUrl) == null) {
                    engine.playStream(streamUrl, drmEnabled, licenseUrl, authorization)
                }
                authorization = ""
                val player = engine.playerFor(streamUrl)
                if (player == null) {
                    playbackMessage = "لم يتمكن محرك البث من إنشاء جلسة التشغيل."
                    return
                }
                activePlayer = player
                player.addListener(playerListener)
                playerView?.let { engine.attachFullScreenPlayerView(streamUrl, it) }
                if (!engine.selectAudioStream(streamUrl)) {
                    playbackMessage = "الفيديو يعمل، لكن النظام لم يمنح تركيز الصوت؛ قد يبقى الصوت مكتوماً."
                } else if (player.playbackState == Player.STATE_READY && player.isPlaying) {
                    playbackMessage = "البث يعمل"
                } else {
                    playbackMessage = "جارٍ تحميل البث…"
                }
            } catch (error: Exception) {
                authorization = ""
                playbackMessage = error.message?.takeIf { it.isNotBlank() }
                    ?: "تعذر بدء جلسة البث."
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            activePlayer?.removeListener(playerListener)
            activePlayer = null
            playbackService = null
            playbackMessage = "انقطع الاتصال بمحرك البث."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        streamUrl = intent.getStringExtra(EXTRA_STREAM_URL)?.trim().orEmpty()
        val parsedUri = Uri.parse(streamUrl)
        if (parsedUri.scheme != "https" || parsedUri.host.isNullOrBlank()) {
            playbackMessage = "مصدر البث غير صالح؛ يلزم رابط HTTPS."
            finish()
            return
        }

        drmEnabled = intent.getBooleanExtra(EXTRA_DRM_ENABLED, false)
        licenseUrl = intent.getStringExtra(EXTRA_DRM_LICENSE_URL)?.trim().orEmpty()
        authorization = intent.getStringExtra(EXTRA_DRM_AUTHORIZATION)?.trim().orEmpty()
        if (drmEnabled && authorization.isBlank()) {
            authorization = AuthorizationVault.load(this, streamUrl).orEmpty()
        }
        // Never retain a temporary credential in the Activity's launch Intent.
        intent.removeExtra(EXTRA_DRM_AUTHORIZATION)
        if (drmEnabled) {
            val licenseUri = Uri.parse(licenseUrl)
            if (licenseUri.scheme != "https" || licenseUri.host.isNullOrBlank()) {
                authorization = ""
                playbackMessage = "رابط ترخيص Widevine غير صالح؛ يلزم HTTPS."
                finish()
                return
            }
            if (!AuthorizationVault.isValidAuthorization(authorization)) {
                authorization = ""
                playbackMessage = "بيانات Authorization غير صالحة؛ أدخل قيمة صحيحة دون أسطر جديدة."
                finish()
                return
            }
        } else {
            authorization = ""
        }

        playerView = PlayerView(this).apply {
            useController = true
            keepScreenOn = true
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { playerView!! },
                        modifier = Modifier.fillMaxSize(),
                        update = { view ->
                            if (view.player !== activePlayer) view.player = activePlayer
                        }
                    )
                    if (playbackMessage != "البث جاهز" && playbackMessage != "البث يعمل") {
                        Text(
                            text = playbackMessage,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                                .background(Color(0xCC101820))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        isBound = bindService(
            Intent(this, MultiStreamPlaybackService::class.java),
            playbackConnection,
            Context.BIND_AUTO_CREATE
        )
        if (!isBound) playbackMessage = "تعذر ربط خدمة تشغيل البث."

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(true) }
                .build()
            setPictureInPictureParams(params)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            activePlayer?.isPlaying == true
        ) {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            )
        }
    }

    override fun onDestroy() {
        activePlayer?.removeListener(playerListener)
        playerView?.let { view ->
            playbackService?.detachFullScreenPlayerView(streamUrl, view)
            view.player = null
        }
        activePlayer = null
        if (isBound) {
            runCatching { unbindService(playbackConnection) }
            isBound = false
        }
        playbackService = null
        authorization = ""
        super.onDestroy()
    }

    companion object {
        const val EXTRA_STREAM_URL = "com.vipx.ultimate.STREAM_URL"
        const val EXTRA_DRM_ENABLED = "com.vipx.ultimate.DRM_ENABLED"
        const val EXTRA_DRM_LICENSE_URL = "com.vipx.ultimate.DRM_LICENSE_URL"
        const val EXTRA_DRM_AUTHORIZATION = "com.vipx.ultimate.DRM_AUTHORIZATION"
    }
}

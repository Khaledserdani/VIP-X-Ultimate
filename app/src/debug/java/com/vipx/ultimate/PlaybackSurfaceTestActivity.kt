package com.vipx.ultimate

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView

/** Debug-only host used by instrumentation tests; not present in release builds. */
class PlaybackSurfaceTestActivity : Activity() {
    private lateinit var root: FrameLayout
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this)
        setContentView(root)
    }
    fun attachPlayerView(view: PlayerView) {
        root.removeAllViews()
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
    }
    fun detachPlayerView(view: PlayerView) {
        view.player = null
        root.removeView(view)
    }
}
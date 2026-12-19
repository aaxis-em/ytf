package app.ytf.ui

import android.content.Context
import android.view.View
import app.ytf.YtfApplication
import org.mozilla.geckoview.GeckoView

class KeepAliveGeckoView(context: Context) : GeckoView(context) {
    init {
        // TextureView paints inside Compose on this phone. SurfaceView stays blank
        // after the activity is covered, and two SurfaceViews cannot stack for mini player.
        setViewBackend(BACKEND_TEXTURE_VIEW)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            restoreDisplay()
        } else {
            keepSessionActive()
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == View.VISIBLE) {
            restoreDisplay()
        } else {
            keepSessionActive()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restoreDisplay()
    }

    override fun onDetachedFromWindow() {
        val current = session
        super.onDetachedFromWindow()
        if (YtfApplication.instance.holdPlayback) {
            current?.setActive(true)
        }
    }

    fun restoreDisplay() {
        val current = session ?: return
        current.setActive(true)
        current.setFocused(YtfApplication.instance.appInForeground)
        if (width > 0 && height > 0) {
            val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
            val heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            measure(widthSpec, heightSpec)
            layout(left, top, right, bottom)
        }
        requestLayout()
        invalidate()
        post {
            current.setActive(true)
            requestLayout()
            invalidate()
        }
    }

    private fun keepSessionActive() {
        if (YtfApplication.instance.holdPlayback || YtfApplication.instance.mediaPlaying) {
            session?.setActive(true)
        }
    }
}

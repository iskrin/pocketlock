package pl.iskri.pocketlock

import android.graphics.Color
import android.os.Bundle
import android.view.ViewTreeObserver

/**
 * Android draws wallpaper below application windows, including the game that was on screen.
 * The wallpaper theme hides that task. The service overlay stays black until this window draws,
 * so a slow or denied activity launch can't reveal the game through a transparent overlay.
 */
class WallpaperLockActivity : LockActivity() {

    private val revealWallpaper = Runnable { LockService.setWallpaperVisible(true) }
    private val firstDraw = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            val decor = window.decorView
            decor.viewTreeObserver.removeOnPreDrawListener(this)
            decor.postOnAnimation(revealWallpaper)
            return true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The activity draws the controls itself above a system keyguard.
        findViewById<LockOverlayView>(R.id.lock_root).setBackgroundColor(Color.TRANSPARENT)
    }

    override fun onResume() {
        super.onResume()
        val decor = window.decorView
        decor.viewTreeObserver.addOnPreDrawListener(firstDraw)
        decor.invalidate()
    }

    override fun onPause() {
        val decor = window.decorView
        decor.viewTreeObserver.removeOnPreDrawListener(firstDraw)
        decor.removeCallbacks(revealWallpaper)
        if (!isFinishing) LockService.setWallpaperVisible(false)
        super.onPause()
    }
}

package soc.athara.app.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat






internal class AutoHideSystemBars : Application.ActivityLifecycleCallbacks {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    private fun cancel() {
        pending?.let(handler::removeCallbacks)
        pending = null
    }

    private fun schedule(activity: Activity) {
        cancel()
        val hide = Runnable {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
        }
        pending = hide
        handler.postDelayed(hide, HIDE_DELAY_MS)
    }

    override fun onActivityResumed(activity: Activity) {
        val decor = activity.window.decorView
        WindowCompat.getInsetsController(activity.window, decor).systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ViewCompat.setOnApplyWindowInsetsListener(decor) { view, insets ->
            val visible = insets.isVisible(WindowInsetsCompat.Type.statusBars()) ||
                insets.isVisible(WindowInsetsCompat.Type.navigationBars())
            if (visible) schedule(activity) else cancel()
            ViewCompat.onApplyWindowInsets(view, insets)
        }
        schedule(activity)
    }

    override fun onActivityPaused(activity: Activity) = cancel()

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    private companion object {
        const val HIDE_DELAY_MS = 3_000L
    }
}

package org.homemedia.tv.core

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.Window
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.homemedia.tv.faststart.WarmManager

/**
 * Feeds [WarmManager.gate]: app foreground/background (process lifecycle) and every remote key press
 * (by wrapping each activity's window callback - no upstream activity changes needed).
 */
class HomeMediaActivityWatcher(private val warm: WarmManager) : Application.ActivityLifecycleCallbacks {
	fun install(app: Application) {
		app.registerActivityLifecycleCallbacks(this)
		ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onStart(owner: LifecycleOwner) {
				warm.gate.foreground = true
				warm.gate.onInput(SystemClock.uptimeMillis())
				warm.start()
			}

			override fun onStop(owner: LifecycleOwner) {
				warm.gate.foreground = false
				warm.stop()
			}
		})
	}

	override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
		val window = activity.window ?: return
		val original = window.callback ?: return
		if (original is KeyWatchingCallback) return
		window.callback = KeyWatchingCallback(original) { warm.gate.onInput(SystemClock.uptimeMillis()) }
	}

	override fun onActivityStarted(activity: Activity) = Unit
	override fun onActivityResumed(activity: Activity) {
		if (activity is org.jellyfin.androidtv.ui.browsing.MainActivity && activity is androidx.lifecycle.LifecycleOwner) {
			activity.lifecycleScope.launch { StartRoute.onMainResumed(activity) }
			org.homemedia.tv.family.FamilyRuntime.onMainResumed(activity)
		}
	}
	override fun onActivityPaused(activity: Activity) = Unit
	override fun onActivityStopped(activity: Activity) = Unit
	override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
	override fun onActivityDestroyed(activity: Activity) = Unit
}

private class KeyWatchingCallback(
	private val delegate: Window.Callback,
	private val onKey: () -> Unit,
) : Window.Callback by delegate {
	override fun dispatchKeyEvent(event: KeyEvent): Boolean {
		if (event.action == KeyEvent.ACTION_DOWN) onKey()
		return delegate.dispatchKeyEvent(event)
	}
}

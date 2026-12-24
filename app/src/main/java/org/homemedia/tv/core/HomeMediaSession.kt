package org.homemedia.tv.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.theme.ThemeRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import timber.log.Timber
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Background work tied to the signed-in session: plugin detection, theme/layout refresh (layout
 * every 30 min), plus hooks other HomeMedia components register via [onSessionReady].
 */
class HomeMediaSession(
	private val sessionRepository: SessionRepository,
	private val plugin: PluginClient,
	private val themeRepository: ThemeRepository,
	private val layoutRepository: LayoutRepository,
) {
	val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private var periodic: Job? = null
	private val readyHooks = CopyOnWriteArrayList<suspend () -> Unit>()

	/** The signed-in user, without dashes; null on the user picker. */
	val userId: String? get() = sessionRepository.currentSession.value?.userId?.toString()?.replace("-", "")

	fun onSessionReady(hook: suspend () -> Unit) {
		readyHooks += hook
	}

	fun start() {
		sessionRepository.currentSession
			.distinctUntilChanged { a, b -> a?.userId == b?.userId && a?.serverId == b?.serverId }
			.onEach { session ->
				periodic?.cancel()
				if (session == null) return@onEach
				periodic = scope.launch {
					// The API client is updated by the session repository; give it a moment.
					delay(500)
					plugin.detect(force = true)
					runCatching { layoutRepository.refresh() }
					// a newly fetched server theme is used right away (Compose screens redraw; View screens on next start)
					if (runCatching { themeRepository.refresh(force = true) }.getOrDefault(false)) { // every app start
						org.homemedia.tv.theme.HomeMediaTheme.tokens = org.homemedia.tv.theme.ThemeRepository.applyOverrides(
							themeRepository.loadInitial(), layoutRepository.cached().theme,
						)
					}
					for (hook in readyHooks) runCatching { hook() }.onFailure { Timber.w(it, "HomeMedia session hook failed") }
					while (isActive) {
						delay(LAYOUT_REFRESH_MS)
						if (plugin.detect() == org.homemedia.tv.plugin.PluginState.Present) runCatching { layoutRepository.refresh() }
					}
				}
			}
			.launchIn(scope)
	}

	companion object {
		const val LAYOUT_REFRESH_MS = 30 * 60 * 1000L
	}
}

package org.homemedia.tv.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.homemedia.tv.core.HomeMediaHttp
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.plugin.PluginVersionInfo
import org.jellyfin.androidtv.BuildConfig
import timber.log.Timber
import java.io.File
import java.net.URI

/** Pure update rules (unit-tested). */
object UpdatePolicy {
	const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

	fun fromPlugin(info: PluginVersionInfo?): UpdateInfo? {
		val version = info?.latestAppVersion ?: return null
		val apk = info.apkUrl ?: return null
		return UpdateInfo(version, apk, info.releaseNotes)
	}

	fun offer(info: UpdateInfo?, current: String): UpdateInfo? =
		info?.takeIf { AppVersion.isNewer(it.version, current) && isAllowedApkUrl(it.apkUrl) }

	fun shouldCheck(manual: Boolean, enabled: Boolean, lastCheck: Long, now: Long): Boolean =
		manual || (enabled && now - lastCheck >= CHECK_INTERVAL_MS)

	fun isAllowedApkUrl(url: String): Boolean = runCatching {
		val u = URI(url)
		u.scheme.equals("https", true) && u.path.orEmpty().endsWith(".apk", true)
	}.getOrDefault(false)
}

/**
 * In-app updates: the companion plugin's /HomeMediaTv/Version, else GitHub releases/latest of this repo.
 * Downloads the APK into app storage and opens the system installer via a FileProvider.
 */
class UpdateManager(
	private val context: Context,
	private val plugin: PluginClient,
	private val http: HomeMediaHttp,
	private val prefs: HomeMediaPreferences,
) {
	sealed interface State {
		data object Idle : State
		data object Checking : State
		data object UpToDate : State
		data class Available(val info: UpdateInfo) : State
		data class Downloading(val percent: Int) : State
		data class Ready(val info: UpdateInfo) : State
		data class Failed(val message: String) : State
	}

	private val _state = MutableStateFlow<State>(State.Idle)
	val state: StateFlow<State> = _state.asStateFlow()
	private val apkFile get() = File(context.filesDir, "updates/homemedia-tv.apk")

	suspend fun check(manual: Boolean, now: Long = System.currentTimeMillis()): UpdateInfo? {
		if (!UpdatePolicy.shouldCheck(manual, prefs[HomeMediaPreferences.autoUpdateCheck], prefs[HomeMediaPreferences.lastUpdateCheck], now)) {
			return (state.value as? State.Available)?.info
		}
		_state.value = State.Checking
		val fromPlugin = if (plugin.isPresent) UpdatePolicy.fromPlugin(plugin.get("Version", PluginVersionInfo.serializer())) else null
		var status = 200
		val info = fromPlugin ?: http.get(GITHUB_LATEST, mapOf("Accept" to "application/vnd.github+json"))
			.also { status = it.status }.body?.let(ReleaseParser::fromGithub)
		// a check that got no answer doesn't count: try again at the next start instead of tomorrow
		if (status != 0) prefs[HomeMediaPreferences.lastUpdateCheck] = now
		val offer = UpdatePolicy.offer(info, BuildConfig.VERSION_NAME)
		_state.value = when {
			offer != null -> State.Available(offer)
			status == 0 && manual -> State.Failed("Could not reach the update server")
			info == null && status == 404 && manual -> State.Failed("No release has been published yet")
			else -> State.UpToDate
		}
		return offer
	}

	suspend fun download(info: UpdateInfo): Boolean = withContext(Dispatchers.IO) {
		if (!UpdatePolicy.isAllowedApkUrl(info.apkUrl)) return@withContext false
		_state.value = State.Downloading(0)
		try {
			apkFile.parentFile?.mkdirs()
			val tmp = File(apkFile.parentFile, "download.tmp")
			http.client.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
				check(r.isSuccessful) { "HTTP ${r.code}" }
				val body = r.body ?: error("empty")
				val total = body.contentLength()
				body.byteStream().use { input ->
					tmp.outputStream().use { out ->
						val buf = ByteArray(64 * 1024)
						var done = 0L
						while (true) {
							ensureActive() // leaving half-way must not leave half an APK behind as "ready"
							val n = input.read(buf)
							if (n < 0) break
							out.write(buf, 0, n)
							done += n
							check(done <= MAX_APK_BYTES) { "The download is too large" }
							if (total > 0) _state.value = State.Downloading((done * 100 / total).toInt())
						}
						check(total <= 0 || done == total) { "The download stopped early" }
					}
				}
			}
			ApkCheck.problem(context, tmp)?.let { problem ->
				tmp.delete()
				error(problem)
			}
			check(tmp.renameTo(apkFile)) { "Could not save the download" }
			_state.value = State.Ready(info)
			true
		} catch (e: CancellationException) {
			_state.value = State.Available(info)
			throw e
		} catch (e: Exception) {
			Timber.w(e, "Update download failed")
			_state.value = State.Failed(e.message ?: "Download failed")
			false
		}
	}

	/** Android 8+: the app needs "Install unknown apps"; true when it already has it. */
	fun canInstall(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

	fun openInstallPermissionSettings() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			context.startActivity(
				Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
					.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
			)
		}
	}

	fun install() {
		val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apkFile)
		context.startActivity(
			Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
		)
	}

	companion object {
		private const val MAX_APK_BYTES = 400L * 1024 * 1024
		const val GITHUB_LATEST = "https://api.github.com/repos/codemastervy/jellyfin-custom-tv/releases/latest"
	}
}

package org.bhullar.tv.update

import kotlinx.serialization.Serializable
import org.bhullar.tv.plugin.BhullarJson

/**
 * Version "<upstream>[-pre.N]-bhullar.N", e.g. 0.20.1-bhullar.3 or 0.21.0-rc.1-bhullar.1.
 * Ordering: upstream core, then upstream pre-release (rc < final), then the bhullar build number.
 */
data class AppVersion(
	val major: Int,
	val minor: Int,
	val patch: Int,
	val preRelease: Int?,
	val bhullar: Int,
) : Comparable<AppVersion> {
	override fun compareTo(other: AppVersion): Int = compareValuesBy(
		this, other,
		{ it.major }, { it.minor }, { it.patch },
		{ it.preRelease ?: Int.MAX_VALUE },
		{ it.bhullar },
	)

	override fun toString() = buildString {
		append("$major.$minor.$patch")
		if (preRelease != null) append("-rc.$preRelease")
		append("-bhullar.$bhullar")
	}

	companion object {
		private val PATTERN = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-(?!bhullar)[a-z]+\.?(\d+))?(?:-bhullar\.(\d+))?$""", RegexOption.IGNORE_CASE)

		fun parse(text: String?): AppVersion? {
			val m = PATTERN.find(text?.trim() ?: return null) ?: return null
			val g = m.groupValues
			return AppVersion(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toIntOrNull(), g[5].toIntOrNull() ?: 0)
		}

		fun isNewer(candidate: String?, current: String?): Boolean {
			val c = parse(candidate) ?: return false
			val cur = parse(current) ?: return true
			return c > cur
		}
	}
}

@Serializable
data class GithubAsset(val name: String = "", val browser_download_url: String = "", val size: Long = 0)

@Serializable
data class GithubRelease(
	val tag_name: String = "",
	val name: String? = null,
	val body: String? = null,
	val html_url: String? = null,
	val draft: Boolean = false,
	val prerelease: Boolean = false,
	val published_at: String? = null,
	val assets: List<GithubAsset> = emptyList(),
)

/** What the updater needs, from the plugin's /BhullarTv/Version or GitHub's latest release. */
data class UpdateInfo(val version: String, val apkUrl: String, val notes: String?)

object ReleaseParser {
	fun fromGithub(json: String): UpdateInfo? {
		val r = runCatching { BhullarJson.decodeFromString(GithubRelease.serializer(), json) }.getOrNull() ?: return null
		if (r.draft || r.prerelease) return null
		val apk = pickApk(r.assets) ?: return null
		return UpdateInfo(r.tag_name.removePrefix("v"), apk, r.body)
	}

	/** Prefer the signed release APK over debug builds. */
	fun pickApk(assets: List<GithubAsset>): String? {
		val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
		return (apks.firstOrNull { it.name.contains("release", true) } ?: apks.firstOrNull { !it.name.contains("debug", true) })
			?.browser_download_url
	}
}

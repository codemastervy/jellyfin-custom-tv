package org.homemedia.tv.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/** What identifies an app package: its id and the SHA-256 of each signing certificate. */
data class ApkIdentity(val packageName: String, val signers: Set<String>)

/**
 * Looks at a downloaded APK before the installer opens. Android refuses an update with another signature anyway; this
 * says so in plain words, and stops an APK with another id from being installed next to this app.
 */
object ApkCheck {
	/** Pure: what is wrong with [download] as an update of [installed], or null. */
	fun problem(installed: ApkIdentity, download: ApkIdentity?): String? = when {
		download == null -> "The download isn't a valid app package"
		download.packageName != installed.packageName -> "The update is for another version of the app (${download.packageName})"
		installed.signers.isNotEmpty() && download.signers.none { it in installed.signers } -> "The update isn't signed with this app's key"
		else -> null
	}

	fun problem(context: Context, apk: File): String? = runCatching {
		val pm = context.packageManager
		@Suppress("DEPRECATION")
		val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
		val installed = pm.getPackageInfo(context.packageName, flags)
		val download = pm.getPackageArchiveInfo(apk.path, flags)
		problem(identity(installed), download?.let(::identity))
	}.getOrElse { "The download could not be checked" }

	private fun identity(info: PackageInfo): ApkIdentity {
		@Suppress("DEPRECATION")
		val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
		} else info.signatures
		val hashes = certificates.orEmpty().map { c ->
			MessageDigest.getInstance("SHA-256").digest(c.toByteArray()).joinToString("") { "%02x".format(it) }
		}
		return ApkIdentity(info.packageName, hashes.toSet())
	}
}

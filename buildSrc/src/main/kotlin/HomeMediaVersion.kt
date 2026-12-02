/**
 * Home Media TV version scheme: "<upstream version>-homemedia.N", e.g. "0.20.1-homemedia.3".
 *
 * versionCode = upstream versionCode * 1000 + N, so it always increases when either the
 * upstream version or N increases (N must stay below 1000). Upstream version codes come from
 * the unchanged upstream [getVersionCode], e.g. 0.20.1 -> 200199, 0.21.0-rc.1 -> 210001.
 */
fun getHomeMediaVersionCode(versionName: String): Int {
	val marker = "-homemedia."
	val index = versionName.indexOf(marker)
	val upstream = if (index == -1) versionName else versionName.substring(0, index)
	val build = if (index == -1) 0 else versionName.substring(index + marker.length).toIntOrNull() ?: 0
	require(build in 0..999) { "homemedia build number must be 0-999" }
	val code = getVersionCode(upstream).toLong() * 1000 + build
	require(code <= Int.MAX_VALUE) { "versionCode overflow for $versionName" }
	return code.toInt()
}

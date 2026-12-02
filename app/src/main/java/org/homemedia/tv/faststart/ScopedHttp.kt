package org.homemedia.tv.faststart

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * OkHttp network interceptor enforcing [HeaderScope]: per-channel headers are added only to requests
 * whose host is the stream host or a host it redirected to. Network interceptors run once per hop,
 * so each redirect is checked separately.
 */
class HeaderScopeInterceptor(private val scope: HeaderScope) : Interceptor {
	override fun intercept(chain: Interceptor.Chain): Response {
		val original = chain.request()
		val url = original.url.toString()
		val headers = scope.headersFor(url)
		val request = if (headers.isEmpty()) original else original.newBuilder().apply {
			for ((name, value) in headers) header(name, value)
		}.build()
		val response = chain.proceed(request)
		if (response.isRedirect) {
			response.header("Location")?.let { location ->
				val target = original.url.resolve(location)?.toString()
				if (target != null) scope.onRedirect(url, target)
			}
		}
		return response
	}
}

object ScopedHttp {
	private val base by lazy {
		OkHttpClient.Builder()
			.connectTimeout(5, TimeUnit.SECONDS)
			.readTimeout(8, TimeUnit.SECONDS)
			.followRedirects(true)
			.followSslRedirects(true)
			.build()
	}

	/** A client for one channel's stream: shares the connection pool, adds the scoped headers. */
	fun clientFor(scope: HeaderScope): OkHttpClient = base.newBuilder()
		.addNetworkInterceptor(HeaderScopeInterceptor(scope))
		.build()

	data class Fetched(val finalUrl: String, val status: Int, val body: String?)

	/** GET [url] with the channel's scoped headers; returns the final URL after redirects. */
	fun get(scope: HeaderScope, url: String, maxBytes: Int = 256 * 1024): Fetched? = runCatching {
		clientFor(scope).newCall(Request.Builder().url(url).get().build()).execute().use { r ->
			val source = r.body?.source()
			val text = source?.let { s ->
				s.request(maxBytes.toLong())
				val n = minOf(s.buffer.size, maxBytes.toLong())
				s.buffer.readUtf8(n)
			}
			Fetched(r.request.url.toString(), r.code, text)
		}
	}.getOrNull()
}

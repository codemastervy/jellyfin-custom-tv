package org.homemedia.tv.livetv

import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.homemedia.tv.faststart.HomeMediaLiveStart
import org.homemedia.tv.livetv.timeshift.LiveTvExtras
import org.homemedia.tv.livetv.timeshift.StallWatchdog
import org.homemedia.tv.plugin.FastStartInfo
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * On the device, with the real ExoPlayer and a local live channel: pause and rewind past the channel's own
 * 6-second window, and stall recovery after the channel freezes.
 */
@RunWith(AndroidJUnit4::class)
class LiveTvExtrasDeviceTest {
	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private val context: Context = instrumentation.targetContext
	private lateinit var server: LiveTestServer
	private lateinit var cacheDir: File
	private var cache: SimpleCache? = null
	private var player: ExoPlayer? = null
	@Volatile private var error: PlaybackException? = null

	@Before
	fun setUp() {
		server = LiveTestServer(instrumentation.context.assets)
		cacheDir = File(context.cacheDir, "homemedia-timeshift-test").apply { deleteRecursively() }
	}

	@After
	fun tearDown() {
		instrumentation.runOnMainSync { player?.release() }
		cache?.release()
		server.close()
		cacheDir.deleteRecursively()
	}

	private fun info() = FastStartInfo(channelId = "test", url = server.url, container = "hls", videoCodec = "avc1.42c01e", audioCodec = "mp4a.40.2")

	private fun start(factory: DataSource.Factory) {
		instrumentation.runOnMainSync {
			player = ExoPlayer.Builder(context).build().apply {
				addListener(object : Player.Listener {
					override fun onPlayerError(e: PlaybackException) {
						error = e
					}
				})
				setMediaSource(HomeMediaLiveStart.createSource(info(), factory))
				volume = 0f
				playWhenReady = true
				prepare()
			}
		}
	}

	private fun <T> onMain(block: (ExoPlayer) -> T): T {
		val out = arrayOfNulls<Any>(1)
		instrumentation.runOnMainSync { out[0] = block(player!!) }
		@Suppress("UNCHECKED_CAST")
		return out[0] as T
	}

	private fun waitUntil(timeoutMs: Long, check: () -> Boolean): Boolean {
		val end = System.currentTimeMillis() + timeoutMs
		while (System.currentTimeMillis() < end) {
			if (check()) return true
			Thread.sleep(200)
		}
		return false
	}

	private fun tick(w: StallWatchdog) = onMain { p ->
		w.tick(System.currentTimeMillis(), p.currentPosition, p.playWhenReady, p.playbackState == Player.STATE_BUFFERING, p.isPlaying)
	}

	@Test
	fun pauseAndRewindGoFurtherBackThanTheChannelsWindow() {
		cache = SimpleCache(cacheDir, NoOpCacheEvictor(), StandaloneDatabaseProvider(context))
		start(LiveTvExtras.factory(context, DefaultHttpDataSource.Factory(), maxSeconds = 120.0, cache = cache!!))

		assertTrue("did not start playing: ${error?.errorCodeName}", waitUntil(15_000) { onMain { it.isPlaying } })
		// let the channel move on several segments; the buffer keeps the ones that slid out of its 6 s window
		Thread.sleep(14_000)
		val window = onMain { it.duration }
		assertTrue("buffered window $window ms should be longer than the channel's 6 s", window >= 12_000)

		// pause for a few seconds, then carry on
		onMain { it.pause() }
		Thread.sleep(4_000)
		onMain { it.play() }
		assertTrue("didn't resume after pause: ${error?.errorCodeName}", waitUntil(10_000) { onMain { it.isPlaying } })

		// rewind 10 s, past the start of the channel's own window
		val before = onMain { it.currentPosition }
		onMain { it.seekTo(LiveTvExtras.seekTarget(it.currentPosition, it.duration, -10_000)) }
		assertTrue("didn't play after rewinding: ${error?.errorCodeName}", waitUntil(10_000) { onMain { it.isPlaying } })
		val after = onMain { it.currentPosition }
		assertTrue("rewound from $before to $after", after < before - 5_000)
		assertTrue("playback error: ${error?.errorCodeName}", error == null)
		android.util.Log.i("HomeMediaDeviceTest", "timeshift window $window ms, rewound $before -> $after")
	}

	@Test
	fun withoutTimeshiftTheWindowStaysTheChannels() {
		start(DefaultHttpDataSource.Factory())
		assertTrue("did not start playing: ${error?.errorCodeName}", waitUntil(15_000) { onMain { it.isPlaying } })
		Thread.sleep(8_000)
		val window = onMain { it.duration }
		assertTrue("window $window ms", window in 1..8_000)
	}

	@Test
	fun aFrozenChannelIsNoticedAndRecoversAfterRePreparing() {
		start(DefaultHttpDataSource.Factory())
		assertTrue("did not start playing: ${error?.errorCodeName}", waitUntil(15_000) { onMain { it.isPlaying } })
		Thread.sleep(3_000)

		val watchdog = StallWatchdog(stallMs = 3_000, retryMs = 8_000)
		tick(watchdog)
		server.freeze()
		var action = StallWatchdog.Action.NONE
		val noticed = waitUntil(60_000) {
			action = tick(watchdog)
			action != StallWatchdog.Action.NONE
		}
		assertTrue("stall not noticed", noticed)
		assertTrue("first step is re-preparing, got $action", action == StallWatchdog.Action.REPREPARE)

		// the channel comes back; re-preparing at the live edge picks it up
		server.unfreeze()
		error = null
		onMain { p -> p.seekToDefaultPosition(); p.prepare(); p.play() }
		val p0 = onMain { it.currentPosition }
		val recovered = waitUntil(20_000) {
			tick(watchdog)
			onMain { it.isPlaying && it.currentPosition != p0 }
		}
		assertTrue("didn't recover: ${error?.errorCodeName}", recovered)
		assertTrue("recoveries ${watchdog.recoveryCount}", watchdog.recoveryCount == 1)
	}
}

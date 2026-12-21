package org.homemedia.tv.family

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The PIN hash Kids Mode keeps on the TV so it can be unlocked offline: PBKDF2-HMAC-SHA256 written out with
 * javax.crypto.Mac (works on every Android version the app supports). Stored as "iterations:salt:hash" in hex.
 */
object LocalPin {
	const val ITERATIONS = 20_000

	fun pbkdf2(pin: String, salt: ByteArray, iterations: Int, length: Int = 32): ByteArray {
		val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
		val out = ByteArray(length)
		var block = 1
		var offset = 0
		while (offset < length) {
			mac.update(salt)
			mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
			var u = mac.doFinal()
			val t = u.copyOf()
			repeat(iterations - 1) {
				u = mac.doFinal(u)
				for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
			}
			val n = minOf(t.size, length - offset)
			System.arraycopy(t, 0, out, offset, n)
			offset += n
			block++
		}
		return out
	}

	private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

	private fun unhex(text: String) = ByteArray(text.length / 2) { i -> text.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

	fun hash(pin: String, iterations: Int = ITERATIONS): String {
		val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
		return "$iterations:${hex(salt)}:${hex(pbkdf2(pin, salt, iterations))}"
	}

	fun matches(pin: String, stored: String): Boolean = runCatching {
		val (iter, salt, hash) = stored.split(':', limit = 3)
		val expected = unhex(hash)
		expected.isNotEmpty() && MessageDigest.isEqual(pbkdf2(pin, unhex(salt), iter.toInt(), expected.size), expected)
	}.getOrDefault(false)

	fun valid(pin: String?) = pin != null && pin.length in 4..8 && pin.all { it in '0'..'9' }
}

/** Kids Mode's exit lock: 5 wrong PINs lock it for 60 s, doubling each time (up to an hour). Pure. */
object KidsLock {
	const val MAX_FAILS = 5

	data class State(val fails: Int = 0, val lockouts: Int = 0, val lockUntil: Long = 0)

	fun lockedForSeconds(state: State, now: Long): Int = if (state.lockUntil > now) ((state.lockUntil - now + 999) / 1000).toInt() else 0

	fun afterTry(state: State, ok: Boolean, now: Long): State = when {
		ok -> State()
		state.fails + 1 >= MAX_FAILS -> {
			val lockouts = state.lockouts + 1
			val seconds = minOf(3600L, 60L shl (lockouts - 1).coerceAtMost(10))
			State(0, lockouts, now + seconds * 1000)
		}
		else -> state.copy(fails = state.fails + 1)
	}
}

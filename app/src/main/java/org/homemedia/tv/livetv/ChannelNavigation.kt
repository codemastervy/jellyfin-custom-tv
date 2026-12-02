package org.homemedia.tv.livetv

/**
 * Remote number entry: digits are collected and, [delayMs] after the last digit, committed as a
 * channel number. Pure state machine (time is passed in) so it can be unit-tested.
 */
class NumberEntry(private val delayMs: Long, private val maxDigits: Int = 5) {
	var digits: String = ""
		private set
	private var lastInputAt = 0L

	val isActive get() = digits.isNotEmpty()

	/** Returns the text to show in the number box. */
	fun append(digit: Int, now: Long): String {
		require(digit in 0..9)
		if (digits.length >= maxDigits) digits = ""
		digits += digit
		lastInputAt = now
		return digits
	}

	fun backspace(now: Long): String {
		digits = digits.dropLast(1)
		lastInputAt = now
		return digits
	}

	fun isDue(now: Long) = isActive && now - lastInputAt >= delayMs

	fun dueAt(): Long = lastInputAt + delayMs

	/** Take the entered number and reset. */
	fun commit(): String? = digits.takeIf { it.isNotEmpty() }?.also { digits = "" }

	fun cancel() {
		digits = ""
	}
}

object ChannelNavigator {
	/** Exact number match, else the nearest higher number, else the highest channel. */
	fun findByNumber(channels: List<ChannelSummary>, number: String): ChannelSummary? {
		val target = number.trimStart('0').ifEmpty { "0" }.toDoubleOrNull() ?: return null
		val sorted = channels.filter { it.number?.toDoubleOrNull() != null }.sortedWith(ChannelGrouper.byNumber)
		return sorted.firstOrNull { it.number!!.toDouble() == target }
			?: sorted.firstOrNull { it.number!!.toDouble() > target }
			?: sorted.lastOrNull()
	}

	/** Next (+1) or previous (-1) channel by number, wrapping around. */
	fun step(channels: List<ChannelSummary>, currentId: String, direction: Int): ChannelSummary? {
		val sorted = channels.sortedWith(ChannelGrouper.byNumber)
		if (sorted.isEmpty()) return null
		val index = sorted.indexOfFirst { RecentChannelsStore.sameId(it.id, currentId) }
		if (index == -1) return sorted.first()
		val next = Math.floorMod(index + direction, sorted.size)
		return sorted[next]
	}

	/** Channels around the current one, for the mini guide strip. */
	fun nearby(channels: List<ChannelSummary>, currentId: String, radius: Int = 10): List<ChannelSummary> {
		val sorted = channels.sortedWith(ChannelGrouper.byNumber)
		val index = sorted.indexOfFirst { RecentChannelsStore.sameId(it.id, currentId) }.coerceAtLeast(0)
		val from = (index - radius).coerceAtLeast(0)
		val to = (index + radius + 1).coerceAtMost(sorted.size)
		return sorted.subList(from, to)
	}
}

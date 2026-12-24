package org.homemedia.tv.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.RecentChannel

class RecentAndNavigationTests : FunSpec({
	class MemoryStorage(var text: String? = null) : RecentStorage {
		override fun read() = text
		override fun write(text: String) {
			this.text = text
		}
	}

	test("recent list: newest first, de-duplicated, limited to 30") {
		val store = RecentChannelsStore(MemoryStorage())
		for (i in 1..40) store.record("ch$i", now = i.toLong())
		store.record("ch5", now = 100)
		store.ids() shouldHaveSize 30
		store.ids().first() shouldBe "ch5"
		store.ids()[1] shouldBe "ch40"
		store.ids().count { it == "ch5" } shouldBe 1
		store.previous() shouldBe "ch40"
	}

	test("recent list persists across restarts") {
		val storage = MemoryStorage()
		RecentChannelsStore(storage).apply {
			record("a", 1); record("b", 2)
		}
		RecentChannelsStore(storage).ids() shouldBe listOf("b", "a")
	}

	test("corrupt storage starts empty") {
		RecentChannelsStore(MemoryStorage("{garbage")).ids() shouldBe emptyList()
	}

	test("merge with the plugin's per-user list keeps the latest time per channel") {
		val store = RecentChannelsStore(MemoryStorage())
		store.record("a", 10)
		store.record("b-1", 20)
		store.merge(listOf(RecentChannel("B1", 30), RecentChannel("c", 5), RecentChannel("a", 1)))
		store.channels.value.map { it.channelId to it.watchedAt } shouldBe listOf("B1" to 30L, "a" to 10L, "c" to 5L)
	}

	test("each user of the TV has their own recent channels") {
		val files = mutableMapOf<String, MemoryStorage>()
		val archive = { name: String -> files.getOrPut(name) { MemoryStorage() } }
		val current = MemoryStorage()
		val store = RecentChannelsStore(current, archive)
		store.record("a", 1)
		store.switchUser("User-1") // the first user after an update keeps the list
		store.ids() shouldBe listOf("a")
		store.switchUser("user-2")
		store.ids() shouldBe emptyList()
		store.record("b", 2)
		store.switchUser("USER1")
		store.ids() shouldBe listOf("a")
		// after a restart the current user's list is there before anybody signs in
		RecentChannelsStore(current, archive).apply { ids() shouldBe listOf("a"); switchUser("user2"); ids() shouldBe listOf("b") }
	}

	test("number entry commits after the delay and resets") {
		val entry = NumberEntry(delayMs = 1500)
		entry.append(1, now = 0) shouldBe "1"
		entry.append(0, now = 1000) shouldBe "10"
		entry.isDue(2000) shouldBe false
		entry.isDue(2500) shouldBe true
		entry.commit() shouldBe "10"
		entry.isActive shouldBe false
		entry.commit() shouldBe null
	}

	test("number entry is limited to 5 digits, then starts over") {
		val entry = NumberEntry(1500)
		for (d in listOf(1, 2, 3, 4, 5)) entry.append(d, 0)
		entry.append(7, 0) shouldBe "7"
	}

	val channels = listOf(
		ChannelSummary("nz1", "1", "TVNZ 1"), ChannelSummary("nz2", "2", "TVNZ 2"),
		ChannelSummary("in1", "101", "PTC"), ChannelSummary("in2", "105", "Zee"),
		ChannelSummary("au", "5000", "ABC"), ChannelSummary("none", null, "Unnumbered"),
	)

	test("find by number: exact, nearest higher, else last; leading zeros ignored") {
		ChannelNavigator.findByNumber(channels, "101")?.id shouldBe "in1"
		ChannelNavigator.findByNumber(channels, "0101")?.id shouldBe "in1"
		ChannelNavigator.findByNumber(channels, "102")?.id shouldBe "in2"
		ChannelNavigator.findByNumber(channels, "9999")?.id shouldBe "au"
	}

	test("channel up/down steps by number and wraps") {
		ChannelNavigator.step(channels, "nz2", +1)?.id shouldBe "in1"
		ChannelNavigator.step(channels, "nz1", -1)?.id shouldBe "none"
		ChannelNavigator.step(channels, "none", +1)?.id shouldBe "nz1"
		ChannelNavigator.step(channels, "missing", +1)?.id shouldBe "nz1"
		ChannelNavigator.step(emptyList(), "x", 1) shouldBe null
	}

	test("nearby channels for the mini guide") {
		ChannelNavigator.nearby(channels, "in1", radius = 1).map { it.id } shouldBe listOf("nz2", "in1", "in2")
	}
})

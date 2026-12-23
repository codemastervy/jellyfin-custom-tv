package org.homemedia.tv.family

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.discovery.FeaturesInfo
import org.homemedia.tv.plugin.HomeMediaJson
import org.homemedia.tv.toolbar.topBarPills
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

class FamilyLogicTests : FunSpec({
	test("PBKDF2-HMAC-SHA256 matches the published test vector") {
		val out = LocalPin.pbkdf2("password", "salt".toByteArray(), 1, 32)
		out.joinToString("") { "%02x".format(it.toInt() and 0xff) } shouldBe "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
		val two = LocalPin.pbkdf2("password", "salt".toByteArray(), 2, 32)
		two.joinToString("") { "%02x".format(it.toInt() and 0xff) } shouldBe "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43"
	}

	test("local PIN hash: matches, salted, rejects junk") {
		val h = LocalPin.hash("2468", 50)
		LocalPin.matches("2468", h) shouldBe true
		LocalPin.matches("2469", h) shouldBe false
		(LocalPin.hash("2468", 50) == h) shouldBe false
		LocalPin.matches("2468", "") shouldBe false
		LocalPin.matches("2468", "x:y:z") shouldBe false
		LocalPin.valid("1234") shouldBe true
		LocalPin.valid("123") shouldBe false
		LocalPin.valid("12a4") shouldBe false
	}

	test("Kids Mode exit lock: 5 wrong PINs lock it for 60 s, then 120 s; a right PIN resets") {
		var s = KidsLock.State()
		repeat(4) { s = KidsLock.afterTry(s, ok = false, now = 0) }
		KidsLock.lockedForSeconds(s, 0) shouldBe 0
		s = KidsLock.afterTry(s, ok = false, now = 0)
		KidsLock.lockedForSeconds(s, 0) shouldBe 60
		KidsLock.lockedForSeconds(s, 59_500) shouldBe 1
		KidsLock.lockedForSeconds(s, 60_000) shouldBe 0
		repeat(5) { s = KidsLock.afterTry(s, ok = false, now = 60_000) }
		KidsLock.lockedForSeconds(s, 60_000) shouldBe 120
		KidsLock.afterTry(s, ok = true, now = 200_000) shouldBe KidsLock.State()
	}

	test("Kids Mode stays on offline, and ends when the dashboard switches it off") {
		KidsMode.active(local = true, server = FamilySettings(kidsMode = true), pluginPresent = true) shouldBe true
		KidsMode.active(local = true, server = FamilySettings(kidsMode = false), pluginPresent = true) shouldBe false
		KidsMode.active(local = true, server = null, pluginPresent = false) shouldBe true
		KidsMode.active(local = false, server = FamilySettings(kidsMode = true), pluginPresent = true) shouldBe false
	}

	test("Kids Mode top bar: no Favorites, Live TV, Top rated or Calendar, and only the kids libraries") {
		val kidsLib = UUID.randomUUID()
		val views = listOf(
			BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, name = "Live TV", collectionType = CollectionType.LIVETV),
			BaseItemDto(id = kidsLib, type = BaseItemKind.COLLECTION_FOLDER, name = "Kids", collectionType = CollectionType.MOVIES),
			BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, name = "Movies", collectionType = CollectionType.MOVIES),
		)
		val features = FeaturesInfo(ratings = true, calendar = true)
		val kids = FamilySettings(kidsMode = true, kidsLibraries = listOf(kidsLib.toString().replace("-", "")))
		topBarPills(views, "Favorites", "Live TV", features, kids).map { it.label } shouldBe listOf("Kids")
		topBarPills(views, "Favorites", "Live TV", features, kids.copy(kidsHideLiveTv = false, kidsLibraries = emptyList())).map { it.label } shouldBe listOf("Live TV")
		topBarPills(views, "Favorites", "Live TV", features).size shouldBe 6
	}

	test("PIN pad keys") {
		PinPad.press("12", "3") shouldBe "123"
		PinPad.press("123", "del") shouldBe "12"
		PinPad.press("123", "clear") shouldBe ""
		PinPad.press("12345678", "9") shouldBe "12345678"
		PinPad.press("12", "x") shouldBe "12"
		PinPad.dots("") shouldBe "–"
		PinPad.dots("123") shouldBe "●●●"
	}

	test("family settings parse from the layout with defaults") {
		val f = HomeMediaJson.decodeFromString(FamilySettings.serializer(), """{"kidsMode":true,"unknown":1}""")
		f.kidsMode shouldBe true
		f.settingsSync shouldBe false
		f.profilePins shouldBe true
		f.kidsMaxRating shouldBe "PG"
	}

	val defaults = mapOf("a" to "", "b" to "true", "c" to "1")

	test("settings sync, first time: sends only what this TV changed and the server doesn't have; takes the rest") {
		val reply = SettingsReply(profiles = mapOf("all" to mapOf("a" to SyncedValue("Spotlight", 100))))
		val plan = SettingsSyncClient.plan(mapOf("a" to "Classic", "b" to "false", "c" to "1"), defaults, emptyMap(), reply, useTv = false, pushVersion = 0, now = 1000)
		plan.send shouldBe mapOf("b" to SyncedValue("false", 1000))
		plan.apply shouldBe mapOf("a" to "Spotlight")
		plan.snapshot["a"] shouldBe SyncedValue("Spotlight", 100)
		plan.snapshot["c"] shouldBe SyncedValue("1", 0)
	}

	test("settings sync later: local changes win over older server values, newer server values are applied") {
		val snapshot = mapOf("a" to SyncedValue("x", 100), "b" to SyncedValue("true", 100), "c" to SyncedValue("1", 100))
		val reply = SettingsReply(profiles = mapOf("all" to mapOf("a" to SyncedValue("server", 200), "b" to SyncedValue("server", 500), "c" to SyncedValue("9", 300))))
		val plan = SettingsSyncClient.plan(mapOf("a" to "x", "b" to "false", "c" to "1"), defaults, snapshot, reply, useTv = false, pushVersion = 0, now = 1000)
		plan.send shouldBe mapOf("b" to SyncedValue("false", 1000))
		plan.apply shouldBe mapOf("a" to "server", "c" to "9")
	}

	test("settings sync: the TV profile overrides all; defaults fill unset keys; pushes apply once") {
		val reply = SettingsReply(
			profiles = mapOf("all" to mapOf("a" to SyncedValue("all", 200)), "tv" to mapOf("a" to SyncedValue("tv", 150))),
			defaults = mapOf("c" to "5"),
			pushes = listOf(SettingsPush(1, mapOf("b" to "false")), SettingsPush(2, mapOf("zzz" to "ignored"))),
		)
		val snapshot = mapOf("a" to SyncedValue("", 0), "b" to SyncedValue("true", 0), "c" to SyncedValue("1", 0))
		val plan = SettingsSyncClient.plan(mapOf("a" to "", "b" to "true", "c" to "1"), defaults, snapshot, reply, useTv = true, pushVersion = 0, now = 1000)
		plan.apply shouldBe mapOf("a" to "tv", "c" to "5", "b" to "false")
		plan.send shouldBe mapOf("b" to SyncedValue("false", 1000))
		plan.pushVersion shouldBe 2
		val again = SettingsSyncClient.plan(mapOf("a" to "tv", "b" to "false", "c" to "5"), defaults, plan.snapshot, reply, useTv = true, pushVersion = 2, now = 2000)
		again.apply shouldBe emptyMap()
		again.send shouldBe emptyMap()
	}

	test("settings sync: another user's values on the TV are never sent as one's own") {
		val local = mapOf("a" to "somebody", "b" to "false", "c" to "1")
		val reply = SettingsReply(profiles = mapOf("all" to mapOf("a" to SyncedValue("mine", 5))), defaults = mapOf("c" to "7"))
		val plan = SettingsSyncClient.plan(local, defaults, SettingsSyncClient.snapshotForNewUser(local), reply, useTv = false, pushVersion = 0, now = 1000)
		plan.send shouldBe emptyMap()
		plan.apply shouldBe mapOf("a" to "mine", "c" to "7")
	}

	test("Kids Mode says when it opens again") {
		KidsMode.closedText(KidsTime(false, "07:00")) shouldBe "That's all for now. You can watch again from 07:00."
		KidsMode.closedText(KidsTime(false, "")) shouldBe "That's all for now."
	}

	test("the synced settings never include device-only state") {
		val keys = SettingsSyncClient.registry.keys
		("kids_mode" in keys) shouldBe false
		("kids_pin_hash" in keys) shouldBe false
		("sync_snapshot" in keys) shouldBe false
		("detail_style" in keys) shouldBe true
		("up.subtitles_text_size" in keys) shouldBe true
		("up.media_segment_actions" in keys) shouldBe true
	}
})

package org.homemedia.tv.look

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.home.MediaBarQuery
import org.homemedia.tv.theme.ThemeTokens
import org.homemedia.tv.theme.css.BackgroundLayer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.LocalDateTime
import java.util.UUID

class LookTests : FunSpec({
	val now = LocalDateTime.of(2026, 12, 21, 12, 0)
	val s = LookSettings()
	fun item(type: BaseItemKind, created: LocalDateTime? = null, premiere: LocalDateTime? = null, played: Boolean = false) = BaseItemDto(
		id = UUID.randomUUID(), type = type, dateCreated = created, premiereDate = premiere,
		userData = UserItemDataDto(playbackPositionTicks = 0, playCount = 0, isFavorite = false, played = played, key = "k", itemId = UUID.randomUUID()),
	)

	test("a movie added in the last 14 days is new, even when played") {
		NewLabel.isNew(item(BaseItemKind.MOVIE, created = now.minusDays(13)), s, now) shouldBe true
		NewLabel.isNew(item(BaseItemKind.MOVIE, created = now.minusDays(13), played = true), s, now) shouldBe true
		NewLabel.isNew(item(BaseItemKind.MOVIE, created = now.minusDays(14)), s, now) shouldBe false
	}

	test("a recent premiere is new only while unplayed") {
		NewLabel.isNew(item(BaseItemKind.MOVIE, created = now.minusDays(100), premiere = now.minusDays(20)), s, now) shouldBe true
		NewLabel.isNew(item(BaseItemKind.MOVIE, created = now.minusDays(100), premiere = now.minusDays(20), played = true), s, now) shouldBe false
		NewLabel.isNew(item(BaseItemKind.MOVIE, premiere = now.plusDays(3)), s, now) shouldBe false
	}

	test("episodes: added in the last 7 days and unplayed") {
		NewLabel.isNew(item(BaseItemKind.EPISODE, created = now.minusDays(6)), s, now) shouldBe true
		NewLabel.isNew(item(BaseItemKind.EPISODE, created = now.minusDays(6), played = true), s, now) shouldBe false
		NewLabel.isNew(item(BaseItemKind.EPISODE, created = now.minusDays(8)), s, now) shouldBe false
	}

	test("series and switched-off labels are never new") {
		NewLabel.isNew(item(BaseItemKind.SERIES, created = now), s, now) shouldBe false
		NewLabel.isNew(item(BaseItemKind.MOVIE, created = now), s.copy(newReleases = false), now) shouldBe false
	}

	test("the TV's choice wins, empty means the dashboard default") {
		EffectiveLook.of(s.copy(mediaBarLayout = "Card"), "", "", "", "").layout shouldBe MediaBarLayout.Card
		EffectiveLook.of(s.copy(mediaBarLayout = "Card"), "Minimal", "", "", "").layout shouldBe MediaBarLayout.Minimal
		EffectiveLook.of(s, "nonsense", "", "", "").layout shouldBe MediaBarLayout.FullBleed
	}

	test("New Releases falls back to Random when the dashboard switches it off") {
		EffectiveLook.of(s.copy(newReleases = false), "", "NewReleases", "", "").source shouldBe MediaBarSource.Random
		EffectiveLook.of(s, "", "NewReleases", "", "").source shouldBe MediaBarSource.NewReleases
	}

	test("OLED and trailer preview follow both switches") {
		EffectiveLook.of(s, "", "", "", "").oled shouldBe false
		EffectiveLook.of(s.copy(oledDefault = true), "", "", "", "").oled shouldBe true
		EffectiveLook.of(s.copy(oledDefault = true), "", "", "off", "").oled shouldBe false
		EffectiveLook.of(s.copy(oledAvailable = false), "", "", "on", "").oled shouldBe false
		EffectiveLook.of(s, "", "", "", "").trailerPreview shouldBe false
		EffectiveLook.of(s.copy(trailerPreview = true), "", "", "", "").trailerPreview shouldBe true
		EffectiveLook.of(s.copy(trailerPreview = true), "", "", "", "off").trailerPreview shouldBe false
	}

	test("media bar queries per source") {
		MediaBarQuery.of(MediaBarSource.Random, s).sortBy shouldBe listOf(ItemSortBy.RANDOM)
		val nr = MediaBarQuery.of(MediaBarSource.NewReleases, s)
		nr.descending shouldBe true
		nr.types shouldBe listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE)
		nr.minDateCreatedDaysAgo shouldBe 14
		MediaBarQuery.of(MediaBarSource.Favourites, s).favouritesOnly shouldBe true
	}

	test("OLED makes the page and surfaces black and caps card fills") {
		val t = ThemeTokens(
			colors = mapOf("bg1" to 0xFF050A0F, "bg2" to 0xFF0A141A, "accent" to 0xFF00A4DC, "cardBackground" to 0x40FFFFFF, "text" to 0xFFF5F5F4),
			lengths = emptyMap(), numbers = emptyMap(), fontFamily = "Inter", logo = null,
			pageBackground = emptyList(), pageOverlay = emptyList(), ringColor = 0, ringWidth = 0.0, glowColor = 0, glowRadius = 0.0,
		)
		val o = Oled.apply(t)
		o.colors["bg1"] shouldBe 0xFF000000
		o.colors["bg2"] shouldBe 0xFF000000
		o.colors["accent"] shouldBe 0xFF00A4DC
		o.colors["text"] shouldBe 0xFFF5F5F4
		o.colors["cardBackground"] shouldBe 0x0FFFFFFF
		(o.pageBackground.single() as BackgroundLayer.Solid).color.value shouldBe 0xFF000000
	}
})

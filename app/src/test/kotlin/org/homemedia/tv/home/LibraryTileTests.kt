package org.homemedia.tv.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.CollectionType

class LibraryTileTests : FunSpec({
	test("tiles take the web's gradients in row order and wrap around after the last one") {
		LibraryTiles.gradientIndex(position = 0, count = 4) shouldBe 0
		LibraryTiles.gradientIndex(position = 3, count = 4) shouldBe 3
		LibraryTiles.gradientIndex(position = 4, count = 4) shouldBe 0
		LibraryTiles.gradientIndex(position = 5, count = 3) shouldBe 2
	}

	test("no gradients in the theme means no gradient index") {
		LibraryTiles.gradientIndex(position = 0, count = 0) shouldBe null
		LibraryTiles.gradientIndex(position = -1, count = 4) shouldBe null
	}

	test("icons follow the library type like the web (TV, clapperboard, screen)") {
		LibraryTiles.icon(CollectionType.LIVETV) shouldBe R.drawable.ic_tv_play
		LibraryTiles.icon(CollectionType.MOVIES) shouldBe R.drawable.ic_clapperboard
		LibraryTiles.icon(CollectionType.TVSHOWS) shouldBe R.drawable.ic_tv
		LibraryTiles.icon(CollectionType.MUSIC) shouldBe R.drawable.ic_album
		LibraryTiles.icon(null) shouldBe R.drawable.ic_folder
	}
})

package org.homemedia.tv.family

import android.content.UriMatcher
import android.database.MatrixCursor
import android.net.Uri
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.mockk.MockKException
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import org.homemedia.tv.core.HomeMediaPreferences
import org.jellyfin.androidtv.integration.MediaContentProvider
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class KidsModeTvSearchTests : FunSpec({
	afterTest {
		stopKoin()
		unmockkAll()
	}

	test("the TV's own search asks the server for titles, except in Kids Mode") {
		val api = mockk<ApiClient>() // answers nothing, so asking the server throws
		var kids = true
		val prefs = mockk<HomeMediaPreferences> { every { get(HomeMediaPreferences.kidsMode) } answers { kids } }
		startKoin { modules(module { single { api }; single { mockk<ImageHelper>() }; single { prefs } }) }
		mockkConstructor(UriMatcher::class)
		every { anyConstructed<UriMatcher>().addURI(any(), any(), any()) } returns Unit
		every { anyConstructed<UriMatcher>().match(any()) } returns 1
		mockkConstructor(MatrixCursor::class)
		val uri = mockk<Uri>(relaxed = true) { every { getQueryParameter(any()) } returns null }

		MediaContentProvider().query(uri, null, null, arrayOf("film"), null).shouldNotBeNull()

		kids = false
		shouldThrow<MockKException> { MediaContentProvider().query(uri, null, null, arrayOf("film"), null) }
	}
})

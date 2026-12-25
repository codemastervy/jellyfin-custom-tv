package org.jellyfin.androidtv.auth

import android.content.Context
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import java.io.File
import java.util.UUID

class AuthenticationStoreTests : FunSpec({
	val serverId = UUID.randomUUID()
	val userId = UUID.randomUUID()
	val token = "made-up-token"

	fun open(dir: File) = AuthenticationStore(mockk<Context> { every { filesDir } returns dir })
	fun File.backedUp() = resolve("authentication_store.json").readText()
	fun signIn(dir: File) = open(dir).apply {
		putServer(serverId, AuthenticationStoreServer(name = "Server", address = "http://server.test"))
		putUser(serverId, userId, AuthenticationStoreUser(name = "User", accessToken = token)) shouldBe true
	}

	test("The backed up file has no token and the login survives a restart") {
		val dir = tempdir()
		signIn(dir)

		dir.backedUp() shouldContain "http://server.test"
		dir.backedUp() shouldNotContain token
		open(dir).getUser(serverId, userId)?.accessToken shouldBe token
	}

	test("A token written by an older version is kept and moved out of the backed up file") {
		val dir = tempdir()
		dir.resolve("authentication_store.json").writeText(
			"""{"version":2,"servers":{"$serverId":{"name":"Server","address":"http://server.test",""" +
				""""users":{"$userId":{"name":"User","access_token":"$token"}}}}}"""
		)

		open(dir).getUser(serverId, userId)?.accessToken shouldBe token
		dir.backedUp() shouldNotContain token
		open(dir).getUser(serverId, userId)?.accessToken shouldBe token
	}

	test("A restored backup keeps the server and user but asks to sign in") {
		val dir = tempdir()
		signIn(dir)
		dir.resolve("authentication_tokens.json").delete() shouldBe true

		val restored = open(dir)
		restored.getServer(serverId)?.address shouldBe "http://server.test"
		restored.getUser(serverId, userId)?.name shouldBe "User"
		restored.getUser(serverId, userId)?.accessToken shouldBe null
	}

	test("Signing out and removing a user or server delete the token") {
		val dir = tempdir()
		val tokens = dir.resolve("authentication_tokens.json")

		signIn(dir).run { putUser(serverId, userId, getUser(serverId, userId)!!.copy(accessToken = null)) }
		tokens.readText() shouldNotContain token
		open(dir).getUser(serverId, userId)?.accessToken shouldBe null

		signIn(dir).removeUser(serverId, userId)
		tokens.readText() shouldNotContain token

		signIn(dir).removeServer(serverId)
		tokens.readText() shouldNotContain token
	}
})

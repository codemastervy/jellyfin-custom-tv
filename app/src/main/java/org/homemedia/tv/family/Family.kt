package org.homemedia.tv.family

import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.plugin.PluginClient
import org.koin.core.context.GlobalContext

/** Shared helpers for the Phase 4 family features. */
internal object Family {
	fun plugin(): PluginClient? = GlobalContext.getOrNull()?.getOrNull<PluginClient>()

	/** The dashboard's Family switches, when the companion plugin is there. */
	fun settings(): FamilySettings? {
		val koin = GlobalContext.getOrNull() ?: return null
		if (koin.getOrNull<PluginClient>()?.isPresent != true) return null
		return koin.getOrNull<LayoutRepository>()?.cached()?.family
	}

	suspend fun pinStatus(): PinStatus? = plugin()?.get("Pin/Status", PinStatus.serializer())

	suspend fun verify(pin: String): PinCheck? =
		plugin()?.postFor("Pin/Verify", PinBody.serializer(), PinBody(pin = pin), PinCheck.serializer())

	fun lockedText(seconds: Int) = "Too many wrong PINs. Try again in $seconds seconds."
}

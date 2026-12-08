package org.homemedia.tv.dvdmenu

import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.java.KoinJavaComponent

/** "Disc menu" on a movie's details page, shown only when the server has a disc menu for it (DVD Menus plugin). */
object DvdMenuDetails {
	@JvmStatic
	fun addButton(fragment: Fragment, row: MyDetailsOverviewRow, item: BaseItemDto, buttonSize: Int, playButton: TextUnderButton?) {
		if (item.type != BaseItemKind.MOVIE && item.type != BaseItemKind.VIDEO) return
		val client = KoinJavaComponent.get<DvdMenuClient>(DvdMenuClient::class.java)
		val navigation = KoinJavaComponent.get<NavigationRepository>(NavigationRepository::class.java)
		val open = View.OnClickListener { navigation.navigate(DiscMenuFragment.destination(item.id)) }
		val button = TextUnderButton.create(fragment.requireContext(), R.drawable.ic_select_chapter, buttonSize, 2,
			fragment.getString(R.string.homemedia_disc_menu), open)
		button.visibility = View.GONE
		row.addAction(button)
		fragment.lifecycleScope.launch {
			val info = client.itemInfo(item.id.toString().replace("-", ""))
			if (!info.hasMenu) return@launch
			button.visibility = View.VISIBLE
			// the user's choice on the server: Play opens the disc menu
			if (info.defaultToMenu) playButton?.setOnClickListener(open)
		}
	}
}

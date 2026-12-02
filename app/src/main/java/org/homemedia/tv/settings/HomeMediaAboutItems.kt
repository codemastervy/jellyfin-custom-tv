package org.homemedia.tv.settings

import android.content.ClipData
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.util.copyAction

/** About screen additions: unofficial notice, upstream credit and source link (GPL). */
@Composable
fun HomeMediaAboutItems() {
	Column {
		val notice = stringResource(R.string.homemedia_unofficial_notice)
		ListButton(
			leadingContent = { Icon(painterResource(R.drawable.ic_info), contentDescription = null) },
			headingContent = { Text(notice) },
			captionContent = { Text(stringResource(R.string.homemedia_license_notice)) },
			onClick = copyAction(ClipData.newPlainText(notice, notice)),
			modifier = Modifier.focusKey("homemedia_notice"),
		)
		val credit = stringResource(R.string.homemedia_based_on)
		val source = stringResource(R.string.homemedia_source_url)
		ListButton(
			// The only place the Jellyfin logo appears in this app (attribution).
			leadingContent = { Icon(painterResource(R.drawable.ic_jellyfin), contentDescription = null) },
			headingContent = { Text(credit) },
			captionContent = { Text(source) },
			onClick = copyAction(ClipData.newPlainText(credit, source)),
			modifier = Modifier.focusKey("homemedia_credit"),
		)
	}
}

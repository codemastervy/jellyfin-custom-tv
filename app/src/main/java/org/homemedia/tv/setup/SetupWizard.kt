package org.homemedia.tv.setup

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.details.DetailStyle
import org.homemedia.tv.look.EffectiveLook
import org.homemedia.tv.look.HomeRowStyles
import org.homemedia.tv.look.LookSettings
import org.homemedia.tv.look.MediaBarLayout
import org.homemedia.tv.look.MediaBarSource
import org.homemedia.tv.look.RowStyle
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.theme.ThemeRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject
import org.koin.core.context.GlobalContext

/** Wizard steps and the "has this user done it" rule. Pure; unit-tested. */
object SetupSteps {
	enum class Step { Welcome, MediaBar, Source, Rows, Details, Oled, Done }

	fun steps(s: LookSettings): List<Step> = Step.entries.filter {
		when (it) {
			Step.Source -> s.mediaBar
			Step.MediaBar -> s.mediaBar
			Step.Rows -> s.rowStyles
			Step.Details -> s.detailStyles
			Step.Oled -> s.oledAvailable
			else -> true
		}
	}

	fun isDone(doneFor: String, userId: String) = userId in doneFor.split(',')
	fun markDone(doneFor: String, userId: String) = (doneFor.split(',').filter { it.isNotBlank() } + userId).distinct().takeLast(20).joinToString(",")
}

/** Opens the wizard once per user on this TV (dashboard switch "first-run wizard"). Called when Home is shown. */
object SetupWizard {
	fun maybeShow() = runCatching {
		val koin = GlobalContext.get()
		val prefs = koin.get<HomeMediaPreferences>()
		val user = koin.get<UserRepository>().currentUser.value?.id?.toString() ?: return@runCatching
		if (!koin.get<LayoutRepository>().cached().look.setupWizard) return@runCatching
		if (SetupSteps.isDone(prefs[HomeMediaPreferences.setupDoneFor], user)) return@runCatching
		prefs[HomeMediaPreferences.setupDoneFor] = SetupSteps.markDone(prefs[HomeMediaPreferences.setupDoneFor], user)
		koin.get<NavigationRepository>().navigate(destination())
	}

	fun destination() = fragmentDestination<SetupWizardFragment>()
}

class SetupWizardFragment : Fragment() {
	private val navigation by inject<NavigationRepository>()

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply { setContent { Wizard { navigation.goBack() } } }
}

@Composable
private fun Wizard(close: () -> Unit) {
	val prefs = koinInject<HomeMediaPreferences>()
	val themeRepository = koinInject<ThemeRepository>()
	val layout = koinInject<LayoutRepository>().cached()
	val start = remember { EffectiveLook.current() }
	val steps = remember { SetupSteps.steps(layout.look) }
	var index by remember { mutableStateOf(0) }
	var barLayout by remember { mutableStateOf(start.layout) }
	var source by remember { mutableStateOf(start.source) }
	var rowStyle by remember { mutableStateOf(RowStyle.entries.firstOrNull { it.name == layout.look.defaultRowStyle } ?: RowStyle.Classic) }
	var detail by remember { mutableStateOf(DetailStyle.entries.firstOrNull { it.name == layout.look.defaultDetailStyle } ?: DetailStyle.Classic) }
	var oled by remember { mutableStateOf(start.oled) }
	val items = rememberPreviewItems()
	val step = steps[index]

	fun finish() {
		prefs[HomeMediaPreferences.mediaBarLayout] = barLayout.name
		prefs[HomeMediaPreferences.mediaBarSource] = source.name
		prefs[HomeMediaPreferences.detailStyle] = detail.name
		prefs[HomeMediaPreferences.oled] = if (oled) "on" else "off"
		// the row style applies to every Home row seen so far and is the default for new ones
		val titles = prefs[HomeMediaPreferences.rowStyleTitles].split('\n').filter { it.isNotBlank() }
		prefs[HomeMediaPreferences.rowStyles] = HomeRowStyles.encode(titles.associateWith { rowStyle.name } + ("*" to rowStyle.name))
		HomeMediaTheme.tokens = ThemeRepository.applyOverrides(themeRepository.loadInitial(), layout.theme, oled)
		close()
	}

	val t = HomeMediaTheme.current
	Row(Modifier.fillMaxSize().background(if (oled) Color.Black else HomeMediaTheme.c(t.color("bg1"))).padding(56.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
		Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
			Text("Step ${index + 1} of ${steps.size}", color = HomeMediaTheme.c(t.text2), fontSize = 14.sp)
			val (title, body) = when (step) {
				SetupSteps.Step.Welcome -> "Welcome" to "Pick how the app looks. The preview uses your own library. You can change all of this later in Settings › ${"Home Media TV"}."
				SetupSteps.Step.MediaBar -> "Media bar" to "The featured strip at the top of Home."
				SetupSteps.Step.Source -> "What it shows" to "Which titles the media bar picks."
				SetupSteps.Step.Rows -> "Home rows" to "Card style for the rows. You can set each row on its own in Settings."
				SetupSteps.Step.Details -> "Details screen" to "What opens when you pick a movie or show."
				SetupSteps.Step.Oled -> "OLED true black" to "Pure black backgrounds on top of your web theme."
				SetupSteps.Step.Done -> "All set" to "Enjoy!"
			}
			Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
			Text(body, color = HomeMediaTheme.c(t.text), fontSize = 15.sp)
			key(step) {
				val first = remember { FocusRequester() }
				Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
					@Composable fun choice(label: String, selected: Boolean, focusFirst: Boolean = false, onClick: () -> Unit) =
						Option(label, selected, if (focusFirst) Modifier.focusRequester(first) else Modifier, onClick)
					when (step) {
						SetupSteps.Step.MediaBar -> MediaBarLayout.entries.forEachIndexed { i, v -> choice(mapOf(MediaBarLayout.FullBleed to "Full-bleed", MediaBarLayout.Card to "Card", MediaBarLayout.Minimal to "Minimal")[v]!!, barLayout == v, i == 0) { barLayout = v } }
						SetupSteps.Step.Source -> MediaBarSource.entries.filter { it != MediaBarSource.NewReleases || layout.look.newReleases }.forEachIndexed { i, v ->
							choice(mapOf(MediaBarSource.Random to "Random picks", MediaBarSource.NewReleases to "New releases", MediaBarSource.RecentlyAdded to "Recently added", MediaBarSource.Favourites to "Favourites")[v]!!, source == v, i == 0) { source = v }
						}
						SetupSteps.Step.Rows -> RowStyle.entries.forEachIndexed { i, v -> choice(v.label, rowStyle == v, i == 0) { rowStyle = v } }
						SetupSteps.Step.Details -> DetailStyle.entries.forEachIndexed { i, v -> choice(v.label, detail == v, i == 0) { detail = v } }
						SetupSteps.Step.Oled -> { choice("Off", !oled, true) { oled = false }; choice("On", oled) { oled = true } }
						else -> Unit
					}
					Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						val last = index == steps.lastIndex
						val noChoices = step == SetupSteps.Step.Welcome || step == SetupSteps.Step.Done
						Option(if (last) "Finish" else "Next", false, if (noChoices) Modifier.focusRequester(first) else Modifier) { if (last) finish() else index++ }
						if (index > 0 && !last) Option("Back", false) { index-- }
						if (!last) Option("Skip setup", false) { close() }
					}
				}
				LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
			}
		}
		LookPreview(
			PreviewChoice(barLayout, rowStyle, detail, oled, layout.look.posterLabels, showDetail = step == SetupSteps.Step.Details),
			items, Modifier.fillMaxWidth(),
		)
	}
}

@Composable
fun Option(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(50)
	Box(
		modifier.clip(shape).background(when { focused -> Color.White; selected -> Color(0x55FFFFFF); else -> Color(0x22FFFFFF) })
			.border(1.dp, if (selected && !focused) Color.White else Color(0x33FFFFFF), shape)
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 20.dp, vertical = 9.dp),
	) { Text((if (selected) "✓  " else "") + label, color = if (focused) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

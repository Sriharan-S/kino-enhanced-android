package me.sriharan.kino.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import me.sriharan.kino.ui.adaptive.PanelTab
import me.sriharan.kino.ui.screen.MediaSheet

/**
 * The player's own UI state (wiki Reference-Android-Design §9.2): which Picture/Audio/Subtitles/Chapters sheet is
 * open, which tab the stacked and wide layouts show, which side sheet immersive shows (null: none), and whether the
 * wide layout's pane is hidden. Saved with the activity's state, so it outlives rotation, folding and process death;
 * what Back does with it is [me.sriharan.kino.ui.adaptive.PlayerLayout.back].
 */
@Stable
class PlayerChrome(tab: PanelTab, sheet: MediaSheet?, panel: PanelTab? = null, paneHidden: Boolean = false) {
    var tab by mutableStateOf(tab)
    var sheet by mutableStateOf(sheet)
    var panel by mutableStateOf(panel)
    var paneHidden by mutableStateOf(paneHidden)

    companion object {
        val Saver = listSaver<PlayerChrome, Any?>(
            save = { listOf(it.tab.name, it.sheet?.name, it.panel?.name, it.paneHidden) },
            restore = { v ->
                PlayerChrome(
                    PanelTab.valueOf(v[0] as String),
                    (v[1] as String?)?.let(MediaSheet::valueOf),
                    (v[2] as String?)?.let(PanelTab::valueOf),
                    v[3] as Boolean,
                )
            },
        )
    }
}

@Composable
fun rememberPlayerChrome(initialTab: PanelTab, initialSheet: MediaSheet?): PlayerChrome =
    rememberSaveable(saver = PlayerChrome.Saver) { PlayerChrome(initialTab, initialSheet) }

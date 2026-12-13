package me.sriharan.kino.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A button's label that turns into a small spinner and what it is doing while [busy] (Windows 0.6.1, owner request
 * 2026-12-13: "Joining…", "Creating…", "Checking…", "Matching…"). The button itself is disabled by its caller meanwhile.
 */
@Composable
fun BusyLabel(label: String, busy: Boolean, busyLabel: String = "Checking…") {
    if (!busy) return Text(label)
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp).testTag("busy"), color = LocalContentColor.current, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(busyLabel)
    }
}

/** The texts a busy button shows (Windows' words). */
object Busy {
    const val JOINING = "Joining…"
    const val CREATING = "Creating…"
    const val CHECKING = "Checking…"
    const val MATCHING = "Matching…"
}

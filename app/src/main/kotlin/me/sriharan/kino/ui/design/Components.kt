package me.sriharan.kino.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.sriharan.kino.ui.theme.Sizes
import me.sriharan.kino.ui.theme.Space

// The small component set every screen uses (wiki Reference-Android-Design §8).

/** A titled group in a sheet or page: Title Small in primary, a heading for TalkBack. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth()) {
        Text(
            title,
            Modifier.padding(top = Space.l, bottom = Space.xs).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        content()
    }
}

/** Supporting text in a sheet: Body Medium, the quiet colour. */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A row with a label (and a line under it) and something at its end; 56 dp, or 72 dp with the second line. */
@Composable
fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = if (supporting == null) Sizes.rowOneLine else Sizes.rowTwoLines).alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(Space.l))
        }
        Column(Modifier.weight(1f).padding(vertical = Space.s)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            supporting?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing?.invoke(this)
    }
}

/** A switch row: the whole row toggles it. */
@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, supporting: String? = null, onChange: (Boolean) -> Unit) {
    SettingRow(
        label,
        Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        supporting = supporting,
        enabled = enabled,
    ) { Switch(checked = checked, onCheckedChange = null, enabled = enabled) }
}

/** A radio row: the whole row picks it. */
@Composable
fun RadioRow(label: String, selected: Boolean, enabled: Boolean = true, supporting: String? = null, onClick: () -> Unit) {
    SettingRow(
        label,
        Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        supporting = supporting,
        enabled = enabled,
        leading = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
    )
}

/** A check row: the whole row ticks it; [supporting] says why it is off when it is. */
@Composable
fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, supporting: String? = null, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    SettingRow(
        label,
        modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        supporting = supporting,
        enabled = enabled,
        leading = { Checkbox(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** A coloured dot, always beside text (C-23.3.1: never colour alone). */
@Composable
fun StatusDot(colour: Color, size: Int = 8) {
    Box(Modifier.size(size.dp).background(colour, CircleShape))
}

/** A small label chip: host, co-host #n, you, private… */
@Composable
fun KinoChip(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: Color = MaterialTheme.colorScheme.onSurface,
    dot: Color? = null,
) {
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = Space.s, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) {
                StatusDot(dot, 6)
                Spacer(Modifier.width(Space.xs))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** "Movie night · Aurora · 42 ms": the room pill (Windows 0.5.0), ellipsised at 280 dp. */
@Composable
fun RoomPill(text: String, modifier: Modifier = Modifier, onVideo: Boolean = false) {
    Surface(
        modifier,
        color = if (onVideo) Color(0x33FFFFFF) else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (onVideo) Color.White else MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
    ) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The count a badge shows: 99+ above 99. */
fun badgeText(count: Int): String = if (count > 99) "99+" else "$count"

/**
 * A tab with its icon, its label and a badge (§8): counts in a quiet badge, unread chat in the error colour. TalkBack
 * reads "Viewers, 3" or "Chat, 2 unread".
 */
@Composable
fun CountTab(selected: Boolean, onClick: () -> Unit, icon: ImageVector, label: String, count: Int, alert: Boolean = false, showLabel: Boolean = true) {
    val name = when {
        count <= 0 -> label
        alert -> "$label, $count unread"
        else -> "$label, $count"
    }
    Tab(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.heightIn(min = Sizes.touch).testTag("tab-$label").semantics { contentDescription = name },
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(Modifier.padding(vertical = Space.m).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            BadgedBox(badge = { if (count > 0) CountBadge(count, alert) }) { Icon(icon, null, Modifier.size(20.dp)) }
            if (showLabel) {
                Spacer(Modifier.width(Space.m))
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A badge with a count: quiet for counts, the error colour for unread. */
@Composable
fun CountBadge(count: Int, alert: Boolean) {
    if (alert) Badge { Text(badgeText(count)) }
    else Badge(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface) { Text(badgeText(count)) }
}

/** An empty list or tab: one quiet line (and an action under it). */
@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = Space.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) {
            Spacer(Modifier.size(Space.m))
            action()
        }
    }
}

/** Content colour helper for icons drawn on video or surface. */
@Composable
fun contentOn(onVideo: Boolean): Color = if (onVideo) Color.White else LocalContentColor.current

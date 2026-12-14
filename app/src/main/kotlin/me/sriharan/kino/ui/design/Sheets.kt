package me.sriharan.kino.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.adaptive.WindowClass
import me.sriharan.kino.ui.adaptive.windowClass
import me.sriharan.kino.ui.theme.Motion
import me.sriharan.kino.ui.theme.Sizes
import me.sriharan.kino.ui.theme.Space

/**
 * What a sheet holds decides its container (wiki Reference-Android-Design §5): a **Panel** (Picture, Audio, Subtitles,
 * Chapters, actions) is a bottom sheet on a phone held upright and a side sheet otherwise; a **Page** (Screen settings,
 * Roles, Overrides) is a full-screen page on a phone held upright and a wide side sheet otherwise; a **Form** (Create,
 * Join, Name, links, Invite) is a bottom sheet over the keyboard on a phone held upright and a dialog otherwise.
 */
enum class SheetKind { Panel, Page, Form }

/** Closes the sheet the content is in, for its header's ✕ (null in a bottom sheet: it has a drag handle and Back). */
val LocalSheetClose = compositionLocalOf<(() -> Unit)?> { null }

/** Tests and previews can ask for a container: the window's choice otherwise. */
val LocalSheetsAtSide = compositionLocalOf<Boolean?> { null }

/**
 * The adaptive sheet. Side sheets are drawn in the caller's composition (the player's or the lobby's root box), so the
 * caller puts this last in a full-size box; bottom sheets, pages on phones and form dialogs are windows. [dismissible]
 * false keeps it open (a form while it works).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KinoSheet(
    kind: SheetKind,
    onDismiss: () -> Unit,
    dismissible: Boolean = true,
    /** False for a list of actions whose rows run edge to edge. */
    padded: Boolean = true,
    window: WindowClass = windowClass(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismiss = { if (dismissible) onDismiss() }
    val side = LocalSheetsAtSide.current ?: window.sideSheets
    when {
        kind == SheetKind.Form && side -> BasicAlertDialog(
            onDismissRequest = dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = dismissible, dismissOnBackPress = dismissible),
        ) {
            Surface(
                Modifier.padding(Space.xl).widthIn(max = Sizes.formDialog).testTag("sheet-dialog"),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                CompositionLocalProvider(LocalSheetClose provides null) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.xl), content = content)
                }
            }
        }
        side -> SideSheet(
            width = if (kind == SheetKind.Page) Sizes.sideSheetPage else Sizes.sideSheet,
            onDismiss = dismiss,
        ) {
            CompositionLocalProvider(LocalSheetClose provides dismiss) {
                if (kind == SheetKind.Page) Column(Modifier.fillMaxSize(), content = content)
                else Column(
                    Modifier.windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime).only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                        .verticalScroll(rememberScrollState()).then(if (padded) Modifier.padding(start = Space.xl, end = Space.xl, bottom = Space.xl) else Modifier.padding(bottom = Space.m)),
                    content = content,
                )
            }
        }
        kind == SheetKind.Page -> Dialog(
            onDismissRequest = dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = dismissible),
        ) {
            Surface(Modifier.fillMaxSize().testTag("sheet-page"), color = MaterialTheme.colorScheme.surface) {
                CompositionLocalProvider(LocalSheetClose provides dismiss) { Column(Modifier.fillMaxSize(), content = content) }
            }
        }
        else -> ModalBottomSheet(
            onDismissRequest = dismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { dismissible }),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            CompositionLocalProvider(LocalSheetClose provides null) {
                Column(
                    Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
                        .verticalScroll(rememberScrollState()).then(if (padded) Modifier.padding(start = Space.xl, end = Space.xl, bottom = Space.xl) else Modifier.padding(bottom = Space.m)),
                    content = content,
                )
            }
        }
    }
}

/**
 * A modal side sheet from the end edge, drawn over the caller's content (§5): a light scrim that closes it, the sheet
 * full height, at most 90% of a narrow window, sliding in (200 ms; at once without animations). Back closes it.
 */
@Composable
fun SideSheet(width: Dp, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onDismiss)
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color(0x52000000))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close", onClick = onDismiss),
        )
        AnimatedVisibility(
            visibleState = shown,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(Motion.PANEL_IN_MS, easing = Motion.decelerate)) { it } + fadeIn(tween(Motion.PANEL_IN_MS)),
        ) {
            Surface(
                Modifier.fillMaxHeight().width(min(width, maxWidth * 0.9f)).testTag("side-sheet"),
                shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                content()
            }
        }
    }
}

/**
 * A sheet's title (§5): Title Large, the supporting text under it, the ✕ when the container has no drag handle, and
 * an action at the end (a page's Save).
 */
@Composable
fun SheetHeader(title: String, supporting: String? = null, action: (@Composable () -> Unit)? = null) {
    val close = LocalSheetClose.current
    Row(Modifier.fillMaxWidth().heightIn(min = Sizes.touch).padding(top = if (close != null) Space.s else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            supporting?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        action?.invoke()
        if (close != null) IconButton(onClick = close) { Icon(KinoIcons.close, "Close") }
    }
}

/**
 * Shows sheet content the way a bottom sheet frames it (top corners, the drag handle), for screenshot tests and
 * previews (Robolectric doesn't capture other windows).
 */
@Composable
fun BottomSheetFrame(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(32.dp).padding(0.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)).heightIn(min = 4.dp))
            }
            Column(Modifier.padding(start = Space.xl, end = Space.xl, bottom = Space.xl), content = content)
        }
    }
}

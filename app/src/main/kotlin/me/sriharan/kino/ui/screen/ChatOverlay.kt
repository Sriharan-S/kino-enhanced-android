package me.sriharan.kino.ui.screen

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.theme.KinoDarkColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The labels on reactions and GIF pop-ups: white on black at 55 %, flat (Windows `#8C000000`, web `rgb(0 0 0 / .55)`). */
private val Shade = Color(0x8C000000)

/** A text pop-up's card: the dark theme's container at 85 %, as Windows' `#D8181A26`; the video is always dark behind. */
private val PopCard = KinoDarkColors.surfaceContainer.copy(alpha = 0.85f)
private val PopText = KinoDarkColors.onSurface

/** Windows' reaction box: 120 × 120, its centre at a random 8–78 % across (§6.3). */
private val ReactionBox = 120.dp

/**
 * What lies over the video (wiki Reference-Chat-and-Notices §6.3 and §7): reactions rising along the bottom and fading,
 * and chat pop-ups at the bottom right. [bottomInset] keeps both above the fullscreen bar while it shows. Reactions
 * never take touches; a pop-up's body opens the chat and its button mutes the sender's pop-ups.
 */
@Composable
fun ChatOverlay(chat: ChatUiState, actions: ChatActions, openChat: () -> Unit, modifier: Modifier = Modifier, bottomInset: Dp = 0.dp) {
    if (chat.pops.isEmpty() && chat.reactions.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        var popsWidth by remember { mutableIntStateOf(0) }
        val animations = rememberAnimationsOn()
        for (r in chat.reactions) key(r.key) { Reaction(r, if (chat.pops.isEmpty()) null else popsWidth, bottomInset, animations) }
        if (chat.pops.isNotEmpty()) {
            // A GIF must leave room for the others in the small portrait video.
            val gifMaxH = min(130.dp, maxHeight * 0.45f)
            Column(
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 12.dp + bottomInset)
                    .widthIn(max = min(340.dp, maxWidth - 24.dp))
                    .onSizeChanged { popsWidth = it.width },
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (p in chat.pops) key(p.key) {
                    val from = p.message.from
                    Pop(p.message, gifMaxH, openChat) { if (from != null) actions.setQuiet(from, ChatRules.MUTE) }
                }
            }
        }
    }
}

/** Android's "Remove animations" (animator scale 0) is Windows' "Animation effects" off: no rise, the same fade. */
@Composable
private fun rememberAnimationsOn(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f }
}

/** A big emoji with the sender's name under it, rising 40 dp and fading over 3 s (Windows' keyframes, §6.3). */
@Composable
private fun BoxWithConstraintsScope.Reaction(r: FloatingReaction, popsWidthPx: Int?, bottomInset: Dp, animations: Boolean) {
    val density = LocalDensity.current
    val widthPx = constraints.maxWidth.toFloat()
    // Placed once; again only when the pop-ups' width becomes known (both can arrive in the same frame).
    val x = remember(r.key, popsWidthPx?.let { it > 0 }) {
        with(density) {
            val box = ReactionBox.toPx()
            var span = widthPx * 0.78f
            // Left of any chat pop-ups, so a reaction never sits on their buttons.
            val start = widthPx * 0.08f
            if (popsWidthPx != null) {
                val left = widthPx - 12.dp.toPx() - popsWidthPx - 8.dp.toPx() - box / 2
                // The narrow portrait video can leave no room beside a wide pop-up: then the whole range, under the cards.
                if (left - start >= box) span = min(span, left)
            }
            (start + r.spot * max(0f, span - start) - box / 2).coerceIn(0f, max(0f, widthPx - box))
        }
    }
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(r.key) {
        // Frame time, not an animation spec: "Remove animations" would end those at once and hide the reaction.
        val t0 = withFrameNanos { it }
        while (seconds < ChatRules.REACTION_MS / 1000f) withFrameNanos { seconds = (it - t0) / 1e9f }
    }
    Column(
        Modifier.align(Alignment.BottomStart)
            .padding(bottom = 12.dp + bottomInset)
            .offset { IntOffset(x.roundToInt(), -ChatRules.reactionRise(seconds, animations).dp.roundToPx()) }
            .width(ReactionBox)
            .alpha(ChatRules.reactionOpacity(seconds)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(r.reaction.emoji, fontSize = 38.sp, lineHeight = 40.sp)
        Text(
            r.reaction.name,
            Modifier.widthIn(max = 108.dp).background(Shade, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One pop-up: a GIF on its own with the name on it, or a card with the name and up to 3 lines (§7.4, §7.5). */
@Composable
private fun Pop(m: ChatMessage, gifMaxH: Dp, openChat: () -> Unit, mute: () -> Unit) {
    val name = m.name ?: ""
    val muteLabel = "Mute pop-ups from $name"
    val gif = m.gif?.takeIf { ChatRules.isGifLink(it.url) }
    if (gif != null) {
        val (w, h) = ChatRules.fitGif(gif.width, gif.height, 180.0, gifMaxH.value.toDouble())
        Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Open chat", onClick = openChat)) {
            GifImage(gif.url, gif.title ?: "GIF", Modifier.fillMaxSize(), ContentScale.Crop)
            Text(
                name,
                Modifier.align(Alignment.BottomStart).padding(6.dp).background(Shade, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // Always shown: a phone has no hover (the web shows it on hover only).
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp).clip(CircleShape).background(Shade)
                    .clickable(onClickLabel = muteLabel, onClick = mute).semantics { contentDescription = muteLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(KinoIcons.mute, null, Modifier.size(16.dp), tint = Color.White) }
        }
        return
    }
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(PopCard).clickable(onClickLabel = "Open chat", onClick = openChat)
            .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Clear of the button's 48 dp touch area, so a tap on a short message opens the chat.
        Column(Modifier.weight(1f, fill = false).padding(end = 8.dp)) {
            Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (m.gif != null) ChatRules.SENT_A_GIF else m.text ?: "",
                style = MaterialTheme.typography.bodySmall, color = PopText, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = muteLabel, onClick = mute).semantics { contentDescription = muteLabel },
            contentAlignment = Alignment.Center,
        ) { Icon(KinoIcons.mute, null, Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.7f)) }
    }
}

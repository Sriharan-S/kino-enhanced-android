package me.sriharan.kino.ui.screen

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import me.sriharan.kino.core.chat.ChatColors
import me.sriharan.kino.core.chat.ChatPops
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.theme.KinoDarkColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The labels on reactions and GIF pop-ups: white on black at 55 %, flat (Windows `#8C000000`, web `rgb(0 0 0 / .55)`). */
private val Shade = Color(0x8C000000)

/** A pop-up's bubble: flat #141218 at 85 % (no gradient), the same on every platform. */
private val Bubble = Color(0xD9141218)
private val PopText = KinoDarkColors.onSurface

/** Windows' reaction box: 120 × 120, its centre at a random 8–78 % across (§6.3). */
private val ReactionBox = 120.dp

/**
 * What lies over the video (wiki Reference-Chat-and-Notices §6.3 and §7): reactions rising along the bottom and fading,
 * and chat pop-ups at the bottom right (owner request 2026-12-12, [ChatPops]), right-aligned, 16 dp from the right and
 * the bottom. [bottomInset] keeps both above the fullscreen bar while it shows. In [fullscreen] each bubble gets the
 * outline and pulsing ring in the sender's colour. [onPopsSize] reports the pop-ups' size (px), so the notices can
 * sit above them. Reactions never take touches; a tap on a pop-up opens the chat, a long press offers to mute.
 */
@Composable
fun ChatOverlay(
    chat: ChatUiState, actions: ChatActions, openChat: () -> Unit, modifier: Modifier = Modifier, bottomInset: Dp = 0.dp, topInset: Dp = 0.dp,
    fullscreen: Boolean = false, onPopsSize: (IntSize) -> Unit = {},
) {
    if (chat.pops.isEmpty() && chat.reactions.isEmpty()) return
    // Below the fullscreen top bar while it shows ([topInset]): a tall stack is cut off there, not under the bar.
    BoxWithConstraints(modifier.fillMaxSize().padding(top = topInset).clipToBounds()) {
        var popsWidth by remember { mutableIntStateOf(0) }
        val animations = rememberAnimationsOn()
        if (chat.pops.isNotEmpty()) {
            // A GIF must leave room for the others in the small portrait video.
            val gifMaxH = min(120.dp, maxHeight * 0.45f)
            Column(
                // Taller than the video (three pop-ups in the small portrait video): it grows upwards and the oldest is cut
                // off at the top, so the newest always shows. In fullscreen the rings, not the bubbles, are 16 dp in.
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = ChatPops.MARGIN.dp, bottom = ChatPops.MARGIN.dp + bottomInset)
                    .wrapContentHeight(Alignment.Bottom, unbounded = true)
                    .widthIn(max = min(320.dp, maxWidth * 0.8f))
                    .onSizeChanged {
                        popsWidth = it.width
                        onPopsSize(it)
                    },
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (p in chat.pops) key(p.key) {
                    val from = p.message.from
                    Pop(p.message, gifMaxH, openChat, fullscreen, animations) { if (from != null) actions.setQuiet(from, ChatRules.MUTE) }
                }
            }
        }
        // Over the pop-ups when they meet (the narrow portrait video): reactions take no touches and leave in 3 s.
        for (r in chat.reactions) key(r.key) { Reaction(r, if (chat.pops.isEmpty()) null else popsWidth, bottomInset, animations) }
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
            val start = widthPx * 0.08f
            var end = widthPx * 0.78f
            // Left of any chat pop-ups (bottom right), so a reaction never sits on them.
            if (popsWidthPx != null) {
                val left = widthPx - ChatPops.MARGIN.dp.toPx() - popsWidthPx - 8.dp.toPx() - box / 2
                // The narrow portrait video can leave no room beside a wide pop-up: then the whole range, over the cards.
                if (left - start >= box) end = min(end, left)
            }
            (start + r.spot * max(0f, end - start) - box / 2).coerceIn(0f, max(0f, widthPx - box))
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

/**
 * One pop-up (owner design 2026-12-08, the same on every platform): a flat dark bubble with the sender's avatar (their
 * initial on their colour), their name in that colour, and the message (up to 3 lines) or the GIF (at most 160 × 120).
 * A tap opens the chat; a long press offers "Mute pop-ups from <name>". In [fullscreen] (owner request 2026-12-12,
 * [ChatPops]): a 2 dp outline in the sender's colour, and around it a 3 dp ring in that colour at 45 % that pulses and
 * fades ([popRing]); flat colours, no blur.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pop(m: ChatMessage, gifMaxH: Dp, openChat: () -> Unit, fullscreen: Boolean, animations: Boolean, mute: () -> Unit) {
    val name = m.name ?: ""
    val muteLabel = "Mute pop-ups from $name"
    val colour = Color(ChatColors.colour(m.from))
    val gif = m.gif?.takeIf { ChatRules.isGifLink(it.url) }
    val said = if (m.gif != null) "$name sent a GIF" else "$name: ${m.text ?: ""}"
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(BubbleRadius)
    Box(if (fullscreen) Modifier.popRing(colour, animations) else Modifier) {
        Row(
            Modifier.clip(shape).background(Bubble)
                .then(if (fullscreen) Modifier.border(ChatPops.OUTLINE_WIDTH.dp, colour, shape) else Modifier)
                .combinedClickable(
                    onClickLabel = "Open the chat",
                    onClick = openChat,
                    onLongClickLabel = muteLabel,
                    onLongClick = { menu = true },
                )
                .clearAndSetSemantics {
                    contentDescription = said
                    onClick("Open the chat") { openChat(); true }
                    onLongClick(muteLabel) { menu = true; true }
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(colour), contentAlignment = Alignment.Center) {
                Text(ChatColors.initial(name), color = Color(ChatColors.ON_AVATAR), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            Column(Modifier.padding(start = 8.dp).weight(1f, fill = false)) {
                Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colour, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (gif != null) {
                    val (w, h) = ChatRules.fitGif(gif.width, gif.height, 160.0, gifMaxH.value.toDouble())
                    GifImage(gif.url, gif.title ?: "GIF", Modifier.padding(top = 4.dp).size(w.dp, h.dp).clip(RoundedCornerShape(12.dp)), ContentScale.Crop)
                } else {
                    Text(
                        if (m.gif != null) ChatRules.SENT_A_GIF else m.text ?: "",
                        style = MaterialTheme.typography.bodyMedium, color = PopText, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(muteLabel) }, leadingIcon = { Icon(KinoIcons.mute, null) }, onClick = { menu = false; mute() })
        }
    }
}

/** The bubble's corner radius (§7.4). */
private val BubbleRadius = 16.dp

/**
 * The fullscreen ring (wiki Reference-Chat-and-Notices §7.3, [ChatPops.ringOpacity]): a 3 dp margin round the bubble,
 * drawn as a flat stroke in the sender's [colour] at 45 %, its opacity following the pulse from when the bubble first
 * shows in fullscreen. Frame time, not an animation spec, so "Remove animations" still shows it for 1.6 s (without the
 * pulse). Once its life is over the margin stays empty, leaving the outline.
 */
@Composable
private fun Modifier.popRing(colour: Color, animations: Boolean): Modifier {
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val life = ChatPops.ringLifeMs(animations)
        val t0 = withFrameNanos { it }
        while (ms < life) withFrameNanos { ms = (it - t0) / 1_000_000 }
    }
    val ring = Color(ChatPops.ringColour(colour.toArgb().toLong() and 0xFFFFFFFFL))
    return drawBehind {
        val opacity = ChatPops.ringOpacity(ms, animations)
        if (opacity <= 0f) return@drawBehind
        val w = ChatPops.RING_WIDTH.dp.toPx()
        val radius = BubbleRadius.toPx() + w / 2
        drawRoundRect(
            color = ring.copy(alpha = ring.alpha * opacity),
            topLeft = Offset(w / 2, w / 2),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = w),
        )
    }.padding(ChatPops.RING_WIDTH.dp)
}

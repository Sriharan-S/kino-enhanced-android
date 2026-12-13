package me.sriharan.kino.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.chat.ChatColors
import me.sriharan.kino.core.chat.ChatPops

/**
 * The fullscreen attention glow (owner correction 2026-12-12, wiki Reference-Chat-and-Notices §7.3): when a chat pop-up
 * appears in fullscreen, the edge of the video gets a 3 dp inset outline in the sender's colour, solid (no blur, no
 * gradient), its opacity 0 → 1 → 0.35 twice over 1.6 s, then fading to 0 by 2.0 s ([ChatPops.ringOpacity]); a new
 * pop-up restarts it in the new sender's colour. "Remove animations": opacity 1 for 1.6 s, then gone. It takes no
 * touches and lies above the video but below the bars and the pop-ups. The bubbles have no outline of their own.
 */
@Composable
fun AttentionGlow(pops: List<ChatPop>, animations: Boolean, modifier: Modifier = Modifier) {
    // Only a pop-up not seen before starts it: one going away (an older GIF outliving a newer text) never does.
    val seen = remember { mutableSetOf<Long>() }
    var start by remember { mutableStateOf<Pair<Long, Color>?>(null) }
    LaunchedEffect(pops.map { it.key }) {
        val fresh = pops.filter { it.key !in seen }
        seen.retainAll(pops.map { it.key }.toSet())
        seen.addAll(pops.map { it.key })
        val newest = fresh.lastOrNull() ?: return@LaunchedEffect
        start = newest.key to Color(ChatColors.colour(newest.message.from))
    }
    val (key, colour) = start ?: return
    var ms by remember(key) { mutableLongStateOf(0L) }
    LaunchedEffect(key) {
        val life = ChatPops.ringLifeMs(animations)
        val t0 = withFrameNanos { it }
        while (ms < life) withFrameNanos { ms = (it - t0) / 1_000_000 }
    }
    if (ms >= ChatPops.ringLifeMs(animations)) return
    Box(
        modifier.fillMaxSize().testTag("attention-glow").drawBehind {
            val opacity = ChatPops.ringOpacity(ms, animations)
            if (opacity <= 0f) return@drawBehind
            val w = GLOW_WIDTH.toPx()
            drawRect(colour.copy(alpha = opacity), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
        },
    )
}

/** The glow's width: 3 dp, inside the video's edge. */
private val GLOW_WIDTH = 3.dp

package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private const val REPO = "https://github.com/Sriharan-S/kino-enhanced-android"
private const val MAIN = "https://github.com/Sriharan-S/kino-enhanced"

/** About Kino (C-20.7, the web's dialog): version, licence, source, what stays here and what is shared, credits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDialog(version: String, onClose: () -> Unit) {
    BasicAlertDialog(onDismissRequest = onClose) { AboutCard(version, onClose) }
}

@Composable
fun AboutCard(version: String, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp)) {
            Text("About Kino", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 16.dp))
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { AboutBody(version) }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onClose) { Text("Close") }
            }
        }
    }
}

/**
 * About as a page (wiki Reference-Android-Design §4: a destination the lobby's menu opens; Back and the arrow return):
 * a top app bar and the same text.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AboutPage(version: String, onBack: () -> Unit) {
    androidx.compose.material3.Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("About Kino") },
                navigationIcon = { androidx.compose.material3.IconButton(onClick = onBack) { androidx.compose.material3.Icon(me.sriharan.kino.ui.KinoIcons.arrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp).widthIn(max = 720.dp),
        ) { AboutBody(version) }
    }
}

/** The text: version, licence and source, what stays and what is shared, credits. */
@Composable
fun AboutBody(version: String) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    run {
        run {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Kino") }
                        append(" for Android, version $version.")
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    buildAnnotatedString {
                        append("Free software under the ")
                        withLink(LinkAnnotation.Url("$REPO/blob/main/LICENSE", link)) { append("GNU GPL, version 3 or later") }
                        append(". Source: ")
                        withLink(LinkAnnotation.Url(REPO, link)) { append("kino-enhanced-android") }
                        append("; theatres and docs: ")
                        withLink(LinkAnnotation.Url(MAIN, link)) { append("kino-enhanced") }
                        append(". ")
                        withLink(LinkAnnotation.Url("$REPO/blob/main/CHANGELOG.md", link)) { append("What's new") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Heading("Stays on this device")
                Text(
                    "The files you play (Kino never sends video), a random device key (screens get a different token made from " +
                        "it, so they can't link you), your name, the screens you've joined, where you left each video, and your " +
                        "settings: sync offset, picture, volume and subtitles.",
                    style = MaterialTheme.typography.bodyMedium, color = muted,
                )
                Heading("Shared with the theatre and your screen")
                Text(
                    "Your name, the kind of device, your sync status and ping, chat and reactions, the names and lengths of files " +
                        "you add to the playlist, links you add, and subtitle files you choose to share.",
                    style = MaterialTheme.typography.bodyMedium, color = muted,
                )
                Heading("Credits")
                for (line in CREDITS) Text("· $line", style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))

private val CREDITS = listOf(
    "mpv and FFmpeg, through libmpv (under their own free-software licences)",
    "NewPipe Extractor by Team NewPipe, which finds YouTube videos' streams (GNU GPL, version 3 or later), with Mozilla Rhino (MPL 2.0), jsoup (MIT), nanojson (Apache licence 2.0) and Protocol Buffers (BSD)",
    "Jetpack Compose and AndroidX, OkHttp, kotlinx.serialization and Coil (Apache licence 2.0)",
    "Material Symbols by Google (Apache licence 2.0) · Lexend by Bonnie Shaver-Troup and others (SIL Open Font Licence)",
    "YouTube videos play in Kino's player, or in YouTube's own player when Kino can't open them, under YouTube's terms · GIF search by GIPHY",
    "Theatres run on Cloudflare Workers",
)

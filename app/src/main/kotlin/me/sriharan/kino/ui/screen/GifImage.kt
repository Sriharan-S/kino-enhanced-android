package me.sriharan.kino.ui.screen

import android.content.Context
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import me.sriharan.kino.KinoApplication
import okhttp3.OkHttpClient

/** The image loader GIFs use; tests provide one that never touches the network. Null means [GifLoader]'s. */
val LocalGifLoader = staticCompositionLocalOf<ImageLoader?> { null }

/** One animated-GIF loader for the app, on the app's OkHttp client (the GIF hosts see no referrer, as on the web). */
object GifLoader {
    @Volatile
    private var loader: ImageLoader? = null

    fun get(context: Context): ImageLoader = loader ?: synchronized(this) {
        loader ?: build(context.applicationContext).also { loader = it }
    }

    private fun build(app: Context): ImageLoader {
        val http = (app as? KinoApplication)?.http ?: OkHttpClient()
        return ImageLoader.Builder(app)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
                add(OkHttpNetworkFetcherFactory(callFactory = { http }))
            }
            .build()
    }
}

/** A GIF from [url], animated; a flat placeholder while it loads (or if it can't). */
@Composable
fun GifImage(url: String, contentDescription: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    val context = LocalContext.current
    val loader = LocalGifLoader.current ?: remember(context) { GifLoader.get(context) }
    val request = remember(url, context) { ImageRequest.Builder(context).data(url).build() }
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceContainerHighest)
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        imageLoader = loader,
        modifier = modifier,
        placeholder = placeholder,
        error = placeholder,
        contentScale = contentScale,
    )
}

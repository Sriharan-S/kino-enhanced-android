package me.sriharan.kino.core.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.ResolveResponse
import me.sriharan.kino.core.protocol.TheatreInfo
import okhttp3.OkHttpClient
import java.io.InterruptedIOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Result of probing one theatre with `GET /info`. */
data class TheatreProbe(val theatre: TheatreEntry, val info: TheatreInfo?, val rttMs: Double?, val failure: String?) {
    /** Reachable, reports ok, and accepts this client's protocol version. */
    val usable: Boolean
        get() = info != null && info.status == "ok" && info.minProtocol <= ProtocolInfo.VERSION && ProtocolInfo.VERSION <= info.protocol
}

/** One theatre's lobby listing, or why it couldn't be fetched. */
data class TheatreLobby(val theatre: TheatreEntry, val screens: List<LobbyScreen>, val requestMs: Double?, val failure: String?) {
    val available: Boolean get() = failure == null
}

/** A screen code found on a specific theatre. */
data class ResolvedScreen(val api: TheatreApi, val theatre: TheatreEntry, val screen: ResolveResponse)

/** [TheatreNetwork.resolve]'s answer: the match, if any, and how many theatres couldn't be asked. */
data class ResolveResult(val found: ResolvedScreen?, val unreachable: Int)

/** Operations across every theatre in the directory, run in parallel (spec §4.4, §8). */
class TheatreNetwork(
    val theatres: List<TheatreEntry>,
    http: OkHttpClient? = null,
    /** Per-theatre timeout, so one slow theatre never blocks the others (spec §10.4). */
    val timeout: Duration = 3.seconds,
) {
    private val http: OkHttpClient = http ?: defaultHttp
    private val apis: Map<String, TheatreApi>

    init {
        val map = LinkedHashMap<String, TheatreApi>()
        for (t in theatres) {
            require(t.id !in map) { "An item with the same key has already been added. Key: ${t.id}" }
            map[t.id] = TheatreApi(t.uri, this.http)
        }
        apis = map
    }

    fun api(theatre: TheatreEntry): TheatreApi = apis.getValue(theatre.id)

    /** Probes every theatre. The first request warms up the connection, so the second one is timed. */
    suspend fun probeAll(): List<TheatreProbe> = coroutineScope { theatres.map { async { probe(it) } }.awaitAll() }

    private suspend fun probe(t: TheatreEntry): TheatreProbe = try {
        withTimeout(timeout) {
            val api = apis.getValue(t.id)
            api.info() // DNS + TLS + connection setup
            val start = System.nanoTime()
            val info = api.info()
            val rtt = (System.nanoTime() - start) / 1e6
            TheatreProbe(t, info, rtt, null)
        }
    } catch (e: Exception) {
        TheatreProbe(t, null, null, failureOf(e))
    }

    /**
     * Fetches every theatre's lobby in parallel. A slow or failed theatre yields a result with
     * [TheatreLobby.failure] set instead of blocking the others. Once a connection is warm, the request
     * time doubles as the theatre's ping, so lobby refreshes cost one request per theatre.
     */
    suspend fun lobbyAll(): List<TheatreLobby> = coroutineScope { theatres.map { async { lobby(it) } }.awaitAll() }

    private suspend fun lobby(t: TheatreEntry): TheatreLobby = try {
        withTimeout(timeout) {
            val start = System.nanoTime()
            val lobby = apis.getValue(t.id).lobby()
            val ms = (System.nanoTime() - start) / 1e6
            TheatreLobby(t, lobby?.screens ?: emptyList(), ms, null)
        }
    } catch (e: Exception) {
        TheatreLobby(t, emptyList(), null, failureOf(e))
    }

    /**
     * Looks a code up on every theatre in parallel and returns the first match.
     * Theatres that are down or slow are skipped; [ResolveResult.unreachable] counts them.
     */
    suspend fun resolve(code: String): ResolveResult = coroutineScope {
        val results = Channel<Result<ResolvedScreen?>>(Channel.UNLIMITED)
        val jobs = theatres.map { t ->
            launch {
                val r = try {
                    withTimeout(timeout) {
                        val api = apis.getValue(t.id)
                        val screen = api.resolve(code)
                        Result.success(if (screen == null) null else ResolvedScreen(api, t, screen))
                    }
                } catch (e: Exception) {
                    rethrowIfCancelled(e)
                    Result.failure(e)
                }
                results.send(r)
            }
        }

        var unreachable = 0
        repeat(jobs.size) {
            val done = results.receive()
            if (done.isSuccess) {
                val found = done.getOrNull()
                if (found != null) {
                    jobs.forEach { it.cancel() } // stop the others
                    return@coroutineScope ResolveResult(found, unreachable)
                }
            } else {
                unreachable++
            }
        }
        ResolveResult(null, unreachable)
    }

    companion object {
        /** The usable theatre with the lowest latency, or null if none is usable. */
        fun fastest(probes: Iterable<TheatreProbe>): TheatreProbe? =
            probes.filter { it.usable }.sortedWith(compareBy { it.rttMs }).firstOrNull()

        /** Our own per-theatre timeout, or the client's, reads "timed out" (as an OperationCanceledException on Windows). */
        private fun failureOf(e: Exception): String {
            rethrowIfCancelled(e)
            return if (e is TimeoutCancellationException || e is InterruptedIOException) "timed out"
            else e.message ?: e.javaClass.simpleName
        }

        /** The caller's cancellation propagates; a timeout of ours (TimeoutCancellationException) doesn't. */
        private fun rethrowIfCancelled(e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
        }
    }
}

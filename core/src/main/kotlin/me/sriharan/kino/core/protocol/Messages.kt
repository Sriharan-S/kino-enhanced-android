package me.sriharan.kino.core.protocol

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Kino protocol v1 wire types. Spec: kino-enhanced/protocol/README.md (ported from the Windows client's Messages.cs). */
object ProtocolInfo {
    const val VERSION = 1

    /**
     * Additive theatre features (`features` in `/info` and `welcome`, protocol README "Features"): a feature is used
     * only when the theatre lists it. Theatres from before 2026-12-09 send none.
     */
    object Features {
        /** Change your display name while in a screen (C-3.2). */
        const val NAME_SET = "name.set"

        /** The "show what's playing in the lobby" screen setting and `nowPlaying` in `/lobby` (C-4.8). */
        const val LOBBY_NOW_PLAYING = "lobby.nowPlaying"

        /** Only `screen.invite` holders get the current code (C-6.11, protocol §4.5). */
        const val INVITE_PERMISSION = "invite.permission"

        /** Tracks for everyone: `item.tracks`, `Item.tracks` and the `tracks.control` permission (docs §13.8). */
        const val TRACKS_CONTROL = "tracks.control"
    }

    /** camelCase keys as sent; unknown keys ignored (forward compatible); nulls left out when writing. */
    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
    }
}

@Serializable
data class Anchor(
    val itemId: String? = null,
    val state: String,
    val position: Double,
    val rate: Double,
    val at: Double,
    val seq: Long,
) {
    val isPlaying: Boolean get() = state == "playing"

    /** Expected media position (s) at theatre time [nowMs]. */
    fun expectedAt(nowMs: Double): Double =
        if (!isPlaying || nowMs <= at) position else position + rate * (nowMs - at) / 1000.0
}

@Serializable
data class Item(
    val id: String,
    val kind: String,
    val name: String,
    val duration: Double? = null,
    val url: String? = null,
    /** Tracks for everyone (feature `tracks.control`, spec §13.8), applied by [me.sriharan.kino.core.media.TracksForEveryone]. */
    val tracks: ItemTracks? = null,
) {
    val isLocal: Boolean get() = kind == "local"
    val isYouTube: Boolean get() = kind == "youtube"
}

/** The host's track choice for one item (spec §13.8). A track is an object or "off" (subtitles), kept as JSON. */
@Serializable
data class TrackPolicy(
    val default: JsonElement? = null,
    val allowed: List<JsonElement>? = null,
    val rev: Long = 0,
    val by: String? = null,
)

@Serializable
data class ItemTracks(val audio: TrackPolicy? = null, val subtitle: TrackPolicy? = null)

@Serializable
data class ViewerInfo(
    val id: String,
    val name: String,
    val device: String? = null,
    val isHost: Boolean = false,
    val rtt: Double? = null,
    val buffering: Boolean = false,
    /** Custom role ids. */
    val roles: List<String> = emptyList(),
    /** 1-based co-host priority, or null. */
    val coHost: Int? = null,
    /** Standing in for the absent host. */
    val actingHost: Boolean = false,
    val muted: Boolean = false,
    /** Per-viewer overrides: deny beats allow beats roles. */
    val allow: List<String> = emptyList(),
    val deny: List<String> = emptyList(),
    /** Effective permissions, computed by the theatre. */
    val permissions: List<String> = emptyList(),
    /** False while their connection has dropped and they are in the reconnect grace period. */
    val connected: Boolean = true,
    /** "sync", "catching", "buffering", "mismatch", "waiting" or "nofile" (spec §12). */
    val status: String = "sync",
) {
    fun can(permission: String): Boolean = permission in permissions

    /** Defines the timeline: the host, or the acting host while the host is away. */
    val isTimelineAuthority: Boolean get() = isHost || actingHost
}

@Serializable
data class Role(
    val id: String,
    val name: String,
    val colour: String? = null,
    val position: Int,
    val permissions: List<String> = emptyList(),
    val builtin: Boolean = false,
)

@Serializable
data class ScreenInfo(
    val code: String,
    val name: String,
    val visibility: String,
    val maxViewers: Int,
    val showDevices: Boolean = true,
    val hidden: Boolean = false,
    val autoAdvance: Boolean = true,
    /** "keep" playing while someone buffers, or "wait" for everyone (spec §14.10). */
    val bufferingPolicy: String = "keep",
    /**
     * The lobby shows the current item's title (public screens only, C-4.8). Null on theatres without
     * `lobby.nowPlaying`: the setting isn't offered there.
     */
    val showNowPlaying: Boolean? = null,
    /** Maximum YouTube height (a number) or "auto" (feature `youtube.quality`, spec §15.6); kept, not applied yet. */
    val youtubeQuality: JsonElement? = null,
) {
    val isPrivate: Boolean get() = visibility == "private"
}

@Serializable
data class Welcome(
    val self: ViewerInfo,
    val screen: ScreenInfo,
    val viewers: List<ViewerInfo>,
    val item: Item? = null,
    val anchor: Anchor,
    val serverTime: Double,
    val roles: List<Role> = emptyList(),
    val coHosts: List<CoHostInfo> = emptyList(),
    val playlist: List<Item> = emptyList(),
    val chat: List<ChatMessage> = emptyList(),
    val subs: List<SubMeta> = emptyList(),
    val ready: ReadyCheck? = null,
    val hold: List<String>? = null,
    /** Additive features of this theatre ([ProtocolInfo.Features]); empty on older theatres. */
    val features: List<String> = emptyList(),
)

/** A ready check (spec §14.14). Answers are by viewer id. */
@Serializable
data class ReadyCheck(
    val id: Long,
    val by: String,
    val deadline: Double,
    val answers: Map<String, Boolean> = emptyMap(),
    val done: Boolean = false,
)

/** A shared subtitle file for one playlist item (contents are fetched over HTTP). */
@Serializable
data class SubMeta(
    val id: String,
    val itemId: String,
    val name: String,
    val format: String,
    val size: Long,
    val from: String,
    val fromName: String,
)

@Serializable
data class Gif(val url: String, val width: Int? = null, val height: Int? = null, val title: String? = null)

/** A chat line: kind is "text", "gif" or "system" (joins, leaves, roles, handover, now playing). */
@Serializable
data class ChatMessage(
    val id: Long,
    val at: Double,
    val kind: String,
    val from: String? = null,
    val name: String? = null,
    val text: String? = null,
    val gif: Gif? = null,
) {
    val isSystem: Boolean get() = kind == "system"
}

@Serializable
data class Reaction(val from: String, val name: String, val emoji: String)

/** A co-host in priority order, present or not. */
@Serializable
data class CoHostInfo(val id: String, val name: String)

@Serializable
data class Pong(val t0: Double, val ts: Double)

@Serializable
data class ServerError(val code: String, val message: String)

// ---- HTTP API ---------------------------------------------------------------------------

@Serializable
data class TheatreInfo(
    val id: String,
    val name: String,
    val protocol: Int,
    val minProtocol: Int,
    val status: String,
    val time: Double,
    /** Additive features ([ProtocolInfo.Features]); empty on older theatres. */
    val features: List<String> = emptyList(),
)

@Serializable
data class CreateScreenRequest(
    val name: String,
    val visibility: String,
    val password: String? = null,
    val hidden: Boolean? = null,
    val maxViewers: Int? = null,
)

@Serializable
data class CreateScreenResponse(val theatre: String, val code: String, val screenId: String, val claim: String)

@Serializable
data class ResolveResponse(val code: String, val screenId: String, val name: String, val visibility: String, val requiresPassword: Boolean)

@Serializable
data class LobbyScreen(
    val code: String,
    val name: String,
    val visibility: String,
    val viewers: Int,
    val maxViewers: Int,
    val host: String? = null,
    /** The current item's title while the host shows it (public screens only, C-4.8); null or absent otherwise. */
    val nowPlaying: String? = null,
)

@Serializable
data class LobbyResponse(val theatre: TheatreRef, val screens: List<LobbyScreen>)

@Serializable
data class TheatreRef(val id: String, val name: String)

/** A decoded theatre → client message. Unknown types are kept (and ignored) for forward compatibility. */
sealed interface ServerMessage {
    data class WelcomeMsg(val data: Welcome) : ServerMessage
    data class PongMsg(val data: Pong) : ServerMessage
    data class AnchorMsg(val data: Anchor) : ServerMessage
    data class ItemMsg(val data: Item?) : ServerMessage
    data class ViewersMsg(val data: List<ViewerInfo>) : ServerMessage
    data class RolesMsg(val data: List<Role>) : ServerMessage
    data class CoHostsMsg(val data: List<CoHostInfo>) : ServerMessage
    data class ScreenMsg(val data: ScreenInfo) : ServerMessage
    data class PlaylistMsg(val data: List<Item>) : ServerMessage
    data class ChatMsg(val data: ChatMessage) : ServerMessage
    data class ReactMsg(val data: Reaction) : ServerMessage
    data class SubsMsg(val data: List<SubMeta>) : ServerMessage
    data class ReadyMsg(val data: ReadyCheck?) : ServerMessage
    data class HoldMsg(val data: List<String>?) : ServerMessage
    data class ErrorMsg(val data: ServerError) : ServerMessage
    data class Unknown(val type: String) : ServerMessage

    companion object {
        /** Parses one frame. Throws on malformed JSON or a known type with a bad body (the caller skips it). */
        fun parse(text: String): ServerMessage {
            val j = ProtocolInfo.json
            val root: JsonObject = j.parseToJsonElement(text).jsonObject
            val type = root["type"]?.jsonPrimitive?.contentOrNull ?: ""
            val data: JsonElement = root["data"] ?: JsonNull
            return when (type) {
                "welcome" -> WelcomeMsg(j.decodeFromJsonElement(data))
                "pong" -> PongMsg(j.decodeFromJsonElement(data))
                "anchor" -> AnchorMsg(j.decodeFromJsonElement(data))
                "item" -> ItemMsg(if (data is JsonNull) null else j.decodeFromJsonElement<Item>(data))
                "viewers" -> ViewersMsg(j.decodeFromJsonElement(data))
                "roles" -> RolesMsg(j.decodeFromJsonElement(data))
                "cohosts" -> CoHostsMsg(j.decodeFromJsonElement(data))
                "screen" -> ScreenMsg(j.decodeFromJsonElement(data))
                "playlist" -> PlaylistMsg(j.decodeFromJsonElement(data))
                "chat" -> ChatMsg(j.decodeFromJsonElement(data))
                "react" -> ReactMsg(j.decodeFromJsonElement(data))
                "subs" -> SubsMsg(j.decodeFromJsonElement(data))
                "ready" -> ReadyMsg(if (data is JsonNull) null else j.decodeFromJsonElement<ReadyCheck>(data))
                "hold" -> HoldMsg(if (data is JsonNull) null else j.decodeFromJsonElement<List<String>>(data))
                "error" -> ErrorMsg(j.decodeFromJsonElement(data))
                else -> Unknown(type)
            }
        }
    }
}

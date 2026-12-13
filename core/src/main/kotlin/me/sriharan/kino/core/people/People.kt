package me.sriharan.kino.core.people

import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ReadyCheck
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import java.text.Collator
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * What the people pages offer (wiki Reference-People-and-Roles §6-§9). The theatre enforces every rule again; these
 * only decide what the UI shows, and mirror the Windows client's and the web's `rbac.ts` exactly.
 */
object People {
    const val MAX_CUSTOM_ROLES = 20
    const val CUSTOM_MIN = 1
    const val CUSTOM_MAX = 899

    /** The Windows role colour presets (`ViewerRow.cs`), with names for screen readers. Null is None. */
    val COLOUR_PRESETS: List<Pair<String, String?>> = listOf(
        "None" to null, "Red" to "#d64545", "Orange" to "#e8a33d", "Yellow" to "#d9c23a", "Green" to "#3dae5b",
        "Teal" to "#2fa6a0", "Blue" to "#3d8be8", "Purple" to "#8f5bd6", "Pink" to "#d65ba6",
    )

    /** Catalogue groups in order (Playback, Playlist, Screen, Chat, Moderation, Roles). */
    val GROUPS: List<String> = Permissions.catalogue.map { it.group }.distinct()

    /**
     * Windows' order (§6.3): rank descending, then co-host priority, then name (case-insensitive). Reconnecting
     * viewers sort with everyone else.
     */
    fun sorted(viewers: List<ViewerInfo>, roles: List<Role>): List<ViewerInfo> {
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        return viewers.sortedWith(
            compareByDescending<ViewerInfo> { Permissions.rankOf(it, roles) }
                .thenBy { it.coHost ?: Int.MAX_VALUE }
                .thenComparator { a, b -> collator.compare(a.name, b.name) },
        )
    }

    /** A co-host who isn't in the viewers list (past their grace), with their 1-based place. */
    data class AwayCoHost(val id: String, val name: String, val place: Int)

    fun awayCoHosts(viewers: List<ViewerInfo>, coHosts: List<CoHostInfo>): List<AwayCoHost> {
        val present = viewers.map { it.id }.toSet()
        return coHosts.mapIndexedNotNull { i, c -> if (c.id in present) null else AwayCoHost(c.id, c.name, i + 1) }
    }

    /** A viewer's custom roles that still exist, highest position first (Windows' badge order). */
    fun customRoles(v: ViewerInfo, roles: List<Role>): List<Role> =
        roles.filter { !it.builtin && it.id in v.roles }.sortedByDescending { it.position }

    /**
     * The row's colour dot (`ViewerRow.cs`): the host, else co-host or acting host gets the Co-host role's colour,
     * else the highest custom role that has a colour; null means the neutral colour.
     */
    fun dotColour(v: ViewerInfo, roles: List<Role>): DotColour = when {
        v.isHost -> DotColour.Host
        v.coHost != null || v.actingHost -> roles.firstOrNull { it.id == Permissions.COHOST_ROLE }?.colour?.let { DotColour.Hex(it) } ?: DotColour.None
        else -> customRoles(v, roles).firstOrNull { it.colour != null }?.colour?.let { DotColour.Hex(it) } ?: DotColour.None
    }

    sealed interface DotColour {
        data object Host : DotColour
        data object None : DotColour
        data class Hex(val hex: String) : DotColour
    }

    /** §6.6: the status text (an unknown status from a newer theatre shows as in sync). */
    fun statusText(status: String): String = when (status) {
        "catching" -> "🟡 catching up"
        "buffering" -> "🔵 buffering"
        "mismatch" -> "⚠ file differs"
        "waiting" -> "⏳ waiting"
        "nofile" -> "⛔ no file"
        else -> "🟢 in sync"
    }

    enum class Band { Good, Fair, Poor }

    /** §6.7 row bands: good below 100 ms, fair 100 to 250 ms, poor above; null when unknown. */
    fun band(rtt: Double?): Band? = when {
        rtt == null || !rtt.isFinite() -> null
        rtt < 100 -> Band.Good
        rtt <= 250 -> Band.Fair
        else -> Band.Poor
    }

    /** The device icon's accessible name and tooltip (C-10.3, the web's): `Windows`, `Linux`, `Android`, `Web browser`. */
    fun deviceLabel(device: String?): String? = when (device) {
        "windows" -> "Windows"
        "linux" -> "Linux"
        "android" -> "Android"
        "web" -> "Web browser"
        else -> null
    }

    /** `Windows`, `Linux`, `Android`, `Web` (Windows' text, §6.5). */
    fun deviceName(device: String?): String? = when (device) {
        null, "" -> null
        "web" -> "Web"
        else -> device.replaceFirstChar { it.uppercaseChar() }
    }

    // ---- The per-viewer menu (§7) ------------------------------------------------------------------

    sealed interface Action {
        data object MakeCoHost : Action
        data object RemoveCoHost : Action
        data object MoveUp : Action
        data object MoveDown : Action
        data object MakeHost : Action
        data class ToggleRole(val role: Role, val assigned: Boolean) : Action
        data object Permissions : Action
        data object Mute : Action
        data object Unmute : Action
        data object Kick : Action
        data object Ban : Action
    }

    /**
     * What [me] may do to [target] (§7.1), in Windows' order (§7.2): co-host items and Make host (the host only), the
     * roles, Permissions…, then mute, kick and ban. Moderation and roles need the permission and a target ranked
     * strictly below you. Never for yourself. Make host only for a connected viewer (as the web; the theatre refuses
     * one who isn't). [away] is an away co-host's row: only the co-host items.
     */
    fun actions(me: ViewerInfo?, target: ViewerInfo, roles: List<Role>, coHosts: List<CoHostInfo>, away: Boolean = false): List<Action> {
        if (me == null || me.id == target.id) return emptyList()
        val myRank = Permissions.rankOf(me, roles)
        val below = myRank > Permissions.rankOf(target, roles)
        val out = mutableListOf<Action>()
        if (me.isHost && !target.isHost) {
            val i = coHosts.indexOfFirst { it.id == target.id }
            if (i < 0) {
                if (!away) out += Action.MakeCoHost
            } else {
                out += Action.RemoveCoHost
                if (i > 0) out += Action.MoveUp
                if (i < coHosts.size - 1) out += Action.MoveDown
            }
            if (!away && target.connected) out += Action.MakeHost
        }
        if (away) return out
        if (below && me.can(Permissions.ROLES_ASSIGN)) {
            for (r in assignableRoles(myRank, roles)) out += Action.ToggleRole(r, r.id in target.roles)
        }
        if (below && me.can(Permissions.ROLES_MANAGE)) out += Action.Permissions
        if (below && me.can(Permissions.VIEWERS_MUTE)) out += if (target.muted) Action.Unmute else Action.Mute
        if (below && me.can(Permissions.VIEWERS_KICK)) out += Action.Kick
        if (below && me.can(Permissions.VIEWERS_BAN)) out += Action.Ban
        return out
    }

    /** Custom roles ranked below [myRank], highest first: the ones you may assign. */
    fun assignableRoles(myRank: Int, roles: List<Role>): List<Role> =
        roles.filter { !it.builtin && it.position < myRank }.sortedByDescending { it.position }

    /** The menu's text for an action (the web's labels, §7.1). */
    fun label(a: Action): String = when (a) {
        Action.MakeCoHost -> "Make co-host"
        Action.RemoveCoHost -> "Remove co-host"
        Action.MoveUp -> "Move up (takes over sooner)"
        Action.MoveDown -> "Move down"
        Action.MakeHost -> "Make host…"
        is Action.ToggleRole -> a.role.name
        Action.Permissions -> "Permissions…"
        Action.Mute -> "Chat-mute"
        Action.Unmute -> "Unmute chat"
        Action.Kick -> "Kick"
        Action.Ban -> "Ban…"
    }

    // ---- Roles (§2.6, §8) --------------------------------------------------------------------------

    /** §2.6: one above the highest custom role ranked below you, else 1; at most your rank − 1 and 899. */
    fun defaultPosition(actorRank: Int, roles: List<Role>): Int {
        val below = roles.filter { !it.builtin && it.position < actorRank }.maxOfOrNull { it.position }
        return min(min(below?.plus(1) ?: CUSTOM_MIN, actorRank - 1), CUSTOM_MAX)
    }

    /** The highest rank you may give a role (the web's `min(myRank − 1, 899)`). */
    fun maxRank(myRank: Int): Int = min(myRank - 1, CUSTOM_MAX)

    data class Access(val editable: Boolean, val detailsEditable: Boolean, val deletable: Boolean)

    /** The web's `roleAccess`: editable with `roles.manage`, not Co-host, and ranked below you. */
    fun access(me: ViewerInfo?, role: Role, roles: List<Role>): Access {
        val myRank = me?.let { Permissions.rankOf(it, roles) } ?: 0
        val editable = me?.can(Permissions.ROLES_MANAGE) == true && role.id != Permissions.COHOST_ROLE && role.position < myRank
        return Access(editable, editable && !role.builtin, editable && !role.builtin)
    }

    /** The list row's second line (the web's): `Rank <label> · N permission(s)`. */
    fun roleDetail(role: Role): String {
        val rank = when (role.id) {
            Permissions.COHOST_ROLE -> "900 (built in)"
            Permissions.VIEWER_ROLE -> "0 (everyone)"
            else -> role.position.toString()
        }
        val n = role.permissions.size
        return "Rank $rank · $n permission${if (n == 1) "" else "s"}"
    }

    /**
     * Permissions in catalogue order, as the theatre stores them, then any this Kino doesn't know, kept as they were:
     * the theatre stores the list as sent, so leaving one out would take it away (wiki Reference-People-and-Roles §2.1,
     * "A permission a client doesn't know").
     */
    fun ordered(perms: Collection<String>): List<String> {
        val known = Permissions.catalogue.map { it.key }
        return known.filter { it in perms } + perms.filter { it !in known }.distinct()
    }

    /** An override list to send: the choices made in the editor, plus what the viewer had that this Kino doesn't know. */
    fun keepUnknown(chosen: List<String>, had: List<String>): List<String> {
        val known = Permissions.catalogue.map { it.key }.toSet()
        return chosen + had.filter { it !in known && it !in chosen }.distinct()
    }

    // ---- Overrides (§8.4) ------------------------------------------------------------------------

    enum class Choice { Inherit, Allow, Deny }

    /** What their roles give them without overrides: the Viewer role and their custom roles, or all as co-host. */
    fun fromRoles(target: ViewerInfo, roles: List<Role>, permission: String): Boolean =
        target.coHost != null || target.actingHost ||
            roles.any { (it.id == Permissions.VIEWER_ROLE || (!it.builtin && it.id in target.roles)) && permission in it.permissions }

    /** The starting choice: Deny when in both lists (as Windows, and as the theatre decides). */
    fun initialChoice(target: ViewerInfo, permission: String): Choice = when (permission) {
        in target.deny -> Choice.Deny
        in target.allow -> Choice.Allow
        else -> Choice.Inherit
    }

    // ---- Ready check (§9 of Chat-and-Notices) ----------------------------------------------------------

    data class Tally(val ready: Int, val of: Int) {
        val everyone: Boolean get() = of > 0 && ready == of
    }

    /** n of m: true answers among the viewers connected now. */
    fun tally(r: ReadyCheck, viewers: List<ViewerInfo>): Tally {
        val connected = viewers.filter { it.connected }
        return Tally(connected.count { r.answers[it.id] == true }, connected.size)
    }

    /** Seconds left, rounded up, at least 0 (the web's countdown). */
    fun secondsLeft(r: ReadyCheck, theatreNowMs: Double): Int = max(0, ceil((r.deadline - theatreNowMs) / 1000).toInt())

    fun readyResult(t: Tally): String = if (t.everyone) "Everyone is ready" else "Ready check: ${t.ready} of ${t.of} ready"

    /** The hold banner's text (Windows'): "Waiting for A, B…". */
    fun holdText(names: List<String>): String = "Waiting for ${names.joinToString(", ")}…"

    // ---- Screen settings (Lobby-and-Screens §13.3) ---------------------------------------------------

    /** The settings form. */
    data class SettingsDraft(
        val name: String,
        val isPrivate: Boolean,
        val password: String,
        val hidden: Boolean,
        val maxViewers: String,
        val showDevices: Boolean,
        val autoAdvance: Boolean,
        val waitForEveryone: Boolean,
        /** Show what's playing in the lobby (C-4.8); null where the theatre doesn't have it (not shown, never sent). */
        val showNowPlaying: Boolean? = null,
        /** YouTube quality ("auto" or a height, feature `youtube.quality`); null where the theatre doesn't have it. */
        val youtubeQuality: String? = null,
    ) {
        companion object {
            fun of(s: ScreenInfo) = SettingsDraft(
                s.name, s.isPrivate, "", s.hidden, s.maxViewers.toString(), s.showDevices, s.autoAdvance, s.bufferingPolicy == "wait",
                s.showNowPlaying, me.sriharan.kino.core.media.YouTubeQuality.settingsValue(s.youtubeQuality),
            )
        }
    }

    /**
     * What changed, for [me.sriharan.kino.core.ScreenSession.updateSettings] (null fields are left out) and the two
     * separate updates; [isEmpty] when nothing did.
     */
    data class SettingsChange(
        val name: String? = null,
        val isPrivate: Boolean? = null,
        val password: String? = null,
        val hidden: Boolean? = null,
        val maxViewers: Int? = null,
        val showDevices: Boolean? = null,
        val autoAdvance: Boolean? = null,
        /** Only where the theatre has `lobby.nowPlaying`, and only when it changed (C-4.8). */
        val showNowPlaying: Boolean? = null,
        val waitForEveryone: Boolean? = null,
        /** Only where the theatre has `youtube.quality`, and only when it changed: "auto" or a height. */
        val youtubeQuality: String? = null,
    ) {
        val isEmpty: Boolean get() = this == SettingsChange()

        /** Anything for `settings.update` itself (auto-advance and buffering go as their own messages, as Windows). */
        val hasScreenFields: Boolean
            get() = name != null || isPrivate != null || password != null || hidden != null || maxViewers != null || showDevices != null ||
                showNowPlaying != null || youtubeQuality != null
    }

    sealed interface SettingsResult {
        data class Ok(val change: SettingsChange) : SettingsResult
        data class Invalid(val message: String) : SettingsResult
    }

    /** The web's validation, in its order, then only the fields that differ from [screen]. */
    fun settingsChange(screen: ScreenInfo, d: SettingsDraft): SettingsResult {
        val name = d.name.replace(Regex("\\s+"), " ").trim()
        if (name.isEmpty() || name.length > 64) return SettingsResult.Invalid("The screen needs a name (1 to 64 characters).")
        val max = d.maxViewers.trim().toIntOrNull()
        if (max == null || max < 2 || max > 25) return SettingsResult.Invalid("Max viewers must be 2 to 25.")
        if (d.isPrivate && !screen.isPrivate && d.password.isEmpty()) return SettingsResult.Invalid("Set a password to make the screen private.")
        if (d.password.length > 128) return SettingsResult.Invalid("The password can be at most 128 characters.")
        val hidden = d.isPrivate && d.hidden
        return SettingsResult.Ok(
            SettingsChange(
                name = name.takeIf { it != screen.name },
                isPrivate = d.isPrivate.takeIf { it != screen.isPrivate },
                password = d.password.takeIf { d.isPrivate && it.isNotEmpty() },
                hidden = hidden.takeIf { it != screen.hidden },
                maxViewers = max.takeIf { it != screen.maxViewers },
                showDevices = d.showDevices.takeIf { it != screen.showDevices },
                showNowPlaying = screen.showNowPlaying?.let { now -> d.showNowPlaying?.takeIf { it != now } },
                autoAdvance = d.autoAdvance.takeIf { it != screen.autoAdvance },
                waitForEveryone = d.waitForEveryone.takeIf { it != (screen.bufferingPolicy == "wait") },
                youtubeQuality = me.sriharan.kino.core.media.YouTubeQuality.settingsValue(screen.youtubeQuality)?.let { now ->
                    d.youtubeQuality?.takeIf { it != now }
                },
            ),
        )
    }
}

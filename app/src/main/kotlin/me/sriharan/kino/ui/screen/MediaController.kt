package me.sriharan.kino.ui.screen

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.media.PlayerPrefs
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.SubtitleChoices
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.media.SubtitleOptions
import me.sriharan.kino.core.media.TrackChoice
import me.sriharan.kino.core.media.TrackDesc
import me.sriharan.kino.core.media.TrackMatch
import me.sriharan.kino.core.media.TrackPart
import me.sriharan.kino.core.media.TrackRule
import me.sriharan.kino.core.media.TracksForEveryone
import me.sriharan.kino.core.SessionEvent
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.ui.refusalText
import kotlinx.coroutines.flow.first
import me.sriharan.kino.core.media.SubtitleStyle
import me.sriharan.kino.core.media.VolumeRules
import me.sriharan.kino.core.media.YouTubeQuality
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.sriharan.kino.core.media.ViewSettings
import me.sriharan.kino.core.net.TheatreException
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.SubMeta
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.data.MediaPrefs
import me.sriharan.kino.player.MediaProbe
import me.sriharan.kino.player.MpvPlayer
import me.sriharan.kino.ui.friendlyError
import java.io.File

/**
 * Subtitles, audio track, picture and sound for the screen this device is in (wiki Reference-Subtitles-View-and-Storage
 * §1–§6). Everything here stays on the device except a subtitle file the viewer chooses to share. The subtitle choice
 * per item, and this viewer's own files, are kept in memory for the screen and forgotten when it is left.
 *
 * Alone (docs §13.9, wiki Reference-Playlist-and-Media §15.3) the same options apply to what plays alone: ScreenController
 * gives it an [attachAlone] item ([ALONE_ID], a file's name and length or a link, so its picture settings are kept under
 * the same key as the resume position); sharing and tracks for everyone stay screen-only. When it becomes a screen's
 * first item ([handOverAlone]) its subtitle choice goes with it.
 */
class MediaController(
    private val context: Context,
    private val player: MpvPlayer,
    private val prefs: MediaPrefs,
    private val scope: CoroutineScope,
) {
    /** What the sheets show that isn't a preference. */
    private data class Local(
        val choices: Map<String, SubChoice> = emptyMap(),
        val own: Map<String, SubChoice.Own> = emptyMap(),
        val status: String? = null,
        val share: Boolean = false,
        val muted: Boolean = false,
        /** The volume dragged to past 100% while the boost question is open, or null. */
        val askBoostTo: Double? = null,
        /** "Volume 85%", "Volume 150% (boost)" or "Muted" over the video for a moment after a change. */
        val indicator: String? = null,
        /** The theatre's refusal of this device's last tracks-for-everyone change, per part. */
        val trackErrors: Map<TrackPart, String> = emptyMap(),
        /** The current YouTube item plays natively (libmpv), and its Quality part (ScreenController sets both). */
        val ytNative: Boolean = false,
        val ytQuality: YouTubeQualityUi? = null,
        /** The item whose file is loaded in the player, or null while none is (or it is loading). */
        val loaded: Item? = null,
    )

    private data class SessionBits(
        val subs: List<SubMeta> = emptyList(),
        val item: Item? = null,
        val self: ViewerInfo? = null,
        val inScreen: Boolean = false,
        val features: List<String> = emptyList(),
    )

    private val local = MutableStateFlow(Local())

    /** Applies the defaults and locks for everyone; the session's own picks and revs. */
    private val everyone = TracksForEveryone()
    private var tracksLoad: Pair<String, Int>? = null

    /** Timed notices for what tracks for everyone did here (ScreenController shows them). */
    var notify: (String) -> Unit = {}

    /**
     * Which of libmpv's tracks come with the video and can be chosen for everyone: by default the non-external ones;
     * natively played YouTube counts its captions and audio languages too (they are external in libmpv).
     */
    var comesWithVideo: (MediaTrack) -> Boolean = { t -> TrackMatch.fromTheFile(t) || (local.value.ytNative && t.remote) }


    /** The current item's same-named subtitle file, if one came with its file (C-17.2; ScreenController finds it). */
    private val beside = MutableStateFlow<SubChoice.Beside?>(null)

    fun setBeside(b: SubChoice.Beside?) {
        beside.value = b
    }
    private val session = MutableStateFlow<ScreenSession?>(null)
    private var watching: Job? = null

    /** What plays alone, outside a screen ([attachAlone]); null in a screen or when nothing plays alone. */
    private val alone = MutableStateFlow<Item?>(null)

    /** The subtitle choice (and own file) of what played alone, for the screen item it becomes ([handOverAlone]). */
    private var carried: Pair<SubChoice?, SubChoice.Own?>? = null

    /** The item the options apply to: the screen's current item, or what plays alone. */
    private fun currentItem(): Item? = session.value.let { s -> if (s != null) s.currentItem.value else alone.value }

    private val cacheRoot get() = File(context.cacheDir, "subs")

    init {
        // The boost needs this run's yes (Windows 0.6.0): a saved yes or a saved volume above 100% doesn't carry over.
        if (!boostThisRun) prefs.update { it.copy(boostAccepted = false).withVolume(VolumeRules.atStart(it.volume)) }
        player.setVolume(prefs.value.value.effectiveVolume)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val bits = combine(session, alone) { s, a -> s to a }.flatMapLatest { (s, a) ->
        if (s == null) flowOf(SessionBits(item = a)) else combine(s.subs, s.currentItem, s.self, s.features) { subs, item, self, f -> SessionBits(subs, item, self, true, f) }
    }

    /** The Chapters list's pictures (C-12.16). */
    private val thumbs = me.sriharan.kino.player.ChapterThumbs(context, scope)

    /** The chapters, the one playing and their pictures, for the Chapters button and list. */
    private val chapterBits = combine(player.chaptersFlow, player.chapterFlow, thumbs.thumbs) { list, now, pics -> Triple(list, now, pics) }

    /** Everything the sheets and the sync details show. */
    val ui: StateFlow<MediaUiState> = combine(base(), chapterBits) { m, (list, now, pics) ->
        val rows = me.sriharan.kino.core.media.Chapters.rows(list)
        m.copy(
            chapters = if (m.available) rows else emptyList(),
            chapterNow = now.coerceIn(-1, rows.size - 1),
            chapterThumbs = pics.mapValues { it.value.path to it.value.aspect },
            videoAspect = player.videoAspect,
        )
    }.stateIn(scope, SharingStarted.Eagerly, MediaUiState())

    private fun base() = combine(prefs.value, player.tracksFlow, local, bits, beside) { p, tracks, l, b, near ->
        val item = b.item
        val loaded = l.loaded?.takeIf { it.id == item?.id }
        val key = loaded?.let(PlayerPrefs::mediaKey)
        val subTracks = if (loaded != null) tracks else emptyList()
        val shown = SubtitleChoices.shown(item?.let { l.choices[it.id] }, subTracks)
        val canShare = item != null && b.self?.can(Permissions.SUBTITLES_SHARE) == true
        val offsetKey = SubtitleChoices.offsetKey(shown, b.subs, key)
        val picture = isPicture(shown, subTracks)
        MediaUiState(
            available = item != null && (!item.isYouTube || l.ytNative),
            youTube = item?.isYouTube == true && !l.ytNative,
            loaded = loaded != null,
            subOptions = SubtitleChoices.options(subTracks, b.subs, item?.id, item?.let { l.own[it.id] }, near.takeIf { loaded != null }),
            subShown = shown,
            canShareSubs = canShare,
            shareSubs = l.share,
            unshareName = SubtitleChoices.unshareable(shown, b.subs, b.self?.id, canShare)?.name,
            subStatus = l.status,
            subOffsetMs = p.subtitleOffset(offsetKey),
            subOffsetEnabled = offsetKey != null,
            subStyle = p.subtitles.clamped(),
            subApplies = SubtitleOptions.of(item?.isYouTube == true && !l.ytNative, shown != SubChoice.Off, picture),
            audioTracks = if (loaded != null) tracks.filter { it.type == "audio" } else emptyList(),
            view = p.viewFor(key),
            perFile = p.hasOverride(key),
            canReset = p.canResetView(key),
            syncOffsetMs = p.syncOffsetMs,
            inScreen = b.inScreen,
            showSyncDetails = p.syncDetailsShown,
            volume = p.effectiveVolume,
            boostAccepted = p.boostAccepted,
            muted = l.muted,
            askBoost = l.askBoostTo != null,
            volumeIndicator = l.indicator,
            showRemaining = p.showRemaining,
            // Alone, nothing stops a seek.
            canSeek = if (b.inScreen) b.self?.can(Permissions.PLAYBACK_SEEK) == true else item != null,
            tracksForEveryone = if (b.inScreen) tracksUi(item, loaded != null, subTracks, b, l) else TracksUiState(),
            youTubeNative = item?.isYouTube == true && l.ytNative,
            youTubeQuality = l.ytQuality.takeIf { item?.isYouTube == true && l.ytNative },
        )
    }

    // ---- The screen's life (ScreenController calls these) ---------------------------------------

    // ---- Alone (docs §13.9; ScreenController calls these) ---------------------------------------

    /**
     * What plays alone is loaded ([item]: [ALONE_ID], kind `local` with the file's name and length, or `url` with the
     * link): its picture settings, the subtitle look and its choice apply, as for a screen's item. Another file or link
     * starts with no subtitle choice; null (closed, or handed to a screen) forgets it.
     */
    fun attachAlone(item: Item?) {
        val before = alone.value
        if (item == null || before == null || PlayerPrefs.mediaKey(before) != PlayerPrefs.mediaKey(item)) {
            local.update { it.copy(choices = it.choices - ALONE_ID, own = it.own - ALONE_ID, status = null) }
            if (item != null) carried = null
        }
        alone.value = item
        if (item == null) {
            if (session.value == null) local.update { it.copy(loaded = null) }
            setBeside(null)
            return
        }
        if (session.value == null) onFileLoaded(item)
    }

    /**
     * What plays alone becomes a screen's first item (Make it a screen): it is no longer alone, and its subtitle choice
     * (an embedded track, or a file of one's own, still shown in libmpv) goes to the item it becomes, the next one loaded.
     */
    fun handOverAlone() {
        val l = local.value
        carried = (l.choices[ALONE_ID] to l.own[ALONE_ID]).takeIf { it.first != null || it.second != null }
        alone.value = null
        local.update { it.copy(choices = it.choices - ALONE_ID, own = it.own - ALONE_ID) }
    }

    fun attach(s: ScreenSession) {
        session.value = s
        s.engine.personalOffsetMs = prefs.value.value.syncOffsetMs // applied inside the drift formula
        watching = scope.launch {
            launch {
                // A shared file that left the list: anyone showing it goes back to Off (§1.3).
                s.subs.collect { subs ->
                    val before = local.value.choices
                    val after = SubtitleChoices.dropRemoved(before, subs)
                    if (after == before) return@collect
                    local.update { it.copy(choices = after) }
                    val id = local.value.loaded?.id
                    if (id != null && before[id] != after[id]) applyChoice(SubChoice.Off)
                }
            }
            launch {
                s.currentItem.collect { item ->
                    if (item?.id != local.value.loaded?.id) {
                        local.update { it.copy(loaded = null, status = null) }
                        thumbs.cancel() // another item: its pictures' work stops
                    }
                    // Tracks for everyone changed for the item playing here (a higher rev, a lock, a clear).
                    else if (item != null) applyTracks(item, load = false)
                }
            }
        }
    }

    fun detach() {
        thumbs.cancel()
        watching?.cancel()
        watching = null
        session.value = null
        carried = null
        local.update { Local(muted = it.muted) } // the choices and own files are per screen
        everyone.clear()
        tracksLoad = null
        scope.launch(Dispatchers.IO) { cacheRoot.deleteRecursively() } // the shared-file cache too (§12)
    }

    /** A file finished loading for [item]: its picture settings, the subtitle look and timing, and its choice again. */
    fun onFileLoaded(item: Item) {
        // What played alone, now this screen item: its subtitle choice comes with it (shown again without a duplicate).
        carried?.takeIf { session.value != null && item.id != ALONE_ID }?.let { (choice, own) ->
            carried = null
            local.update { l ->
                l.copy(
                    choices = if (choice != null) l.choices + (item.id to choice) else l.choices,
                    own = if (own != null) l.own + (item.id to own) else l.own,
                )
            }
        }
        local.update { it.copy(loaded = item) }
        player.applyView(prefs.value.value.viewFor(PlayerPrefs.mediaKey(item)))
        player.setMuted(local.value.muted)
        val choice = local.value.choices[item.id]
        if (choice != null) applyChoice(choice) else applyStyle() // external tracks vanish on reload
        // Tracks for everyone: a real load (libmpv loaded a file) applies the item's default; the same file again (the
        // item's other fields changed) only looks for a higher rev.
        val load = item.id to player.loadsFlow.value
        applyTracks(item, load = tracksLoad != load)
        tracksLoad = load
    }

    // ---- Tracks for everyone (docs §13.8, wiki Reference-Subtitles-View-and-Storage §3.4) ----------------

    private fun described(part: TrackPart, tracks: List<MediaTrack> = player.tracksFlow.value) = TrackMatch.describe(tracks, part.type, comesWithVideo)

    private fun holder(): Boolean = session.value?.can(Permissions.TRACKS_CONTROL) == true

    /** What plays now for [part], as a choice among the tracks that come with the video (null: a file of one's own). */
    private fun current(part: TrackPart, item: Item, d: List<Pair<MediaTrack, TrackDesc>>): TrackChoice? = when (part) {
        TrackPart.Audio -> d.firstOrNull { it.first.selected }?.let { TrackChoice.Track(it.second) }
        TrackPart.Subtitle -> when (val shown = SubtitleChoices.shown(local.value.choices[item.id], player.tracksFlow.value)) {
            SubChoice.Off -> TrackChoice.Off
            is SubChoice.Embedded -> d.firstOrNull { it.first.id == shown.trackId }?.let { TrackChoice.Track(it.second) }
            else -> null
        }
    }

    private fun applyTracks(item: Item, load: Boolean) {
        if (session.value == null || local.value.loaded?.id != item.id) return // screen-only
        if (load) player.refreshTracks() // the new file's tracks, before libmpv's change events arrive
        val holder = holder()
        for (part in TrackPart.entries) {
            val d = described(part)
            val descs = d.map { it.second }
            val rule = TrackRule.of(part.of(item.tracks))
            val now = current(part, item, d)
            val out = if (load) everyone.loaded(item.id, part, rule, descs, now, holder) else everyone.updated(item.id, part, rule, descs, now, holder)
            out ?: continue
            out.select?.let { select(part, item, it, d) }
            out.notice?.let { notify(it) }
        }
    }

    /** Selects one of this device's tracks (or Off) for everyone's sake: not the viewer's own pick. */
    private fun select(part: TrackPart, item: Item, choice: TrackChoice, d: List<Pair<MediaTrack, TrackDesc>>) {
        val id = (choice as? TrackChoice.Track)?.let { c -> d.firstOrNull { it.second.index == c.desc.index }?.first?.id }
        when (part) {
            TrackPart.Audio -> id?.let(player::selectAudio)
            TrackPart.Subtitle -> {
                val sub = if (choice == TrackChoice.Off) SubChoice.Off else SubChoice.Embedded(id ?: return)
                if (SubtitleChoices.shown(local.value.choices[item.id], player.tracksFlow.value) == sub) return
                local.update { it.copy(choices = it.choices + (item.id to sub)) }
                applyChoice(sub)
            }
        }
    }

    /** The lock as it holds this viewer for the loaded item's [part]: may they pick [choice]? */
    private fun allowedHere(part: TrackPart, item: Item, choice: TrackChoice?): Boolean =
        TracksForEveryone.view(part, TrackRule.of(part.of(item.tracks)), described(part).map { it.second }, holder()).allows(choice)

    /**
     * "Apply to everyone" ([default] and/or a lock, this device's tracks) or "Let everyone choose" (both null): sent as
     * `item.tracks`; the default is selected here at once. A refusal shows under the part.
     */
    fun setTracks(part: TrackPart, default: TrackChoice?, allowed: List<TrackChoice>?) {
        val s = session.value ?: return
        val item = local.value.loaded?.takeIf { it.id == s.currentItem.value?.id } ?: return
        local.update { it.copy(trackErrors = it.trackErrors - part) }
        everyone.sent(item.id, part)
        if (default != null) select(part, item, default, described(part))
        scope.launch {
            // The theatre answers a refusal with an error and nothing else; one within 5 s is this change's.
            val refusal = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                kotlinx.coroutines.withTimeoutOrNull(5000) {
                    val e = s.events.first { it is SessionEvent.Error } as SessionEvent.Error
                    local.update { it.copy(trackErrors = it.trackErrors + (part to refusalText(e.error.code, e.error.message))) }
                }
            }
            try {
                s.setItemTracks(item.id, part, default, allowed)
            } catch (e: Exception) {
                refusal.cancel()
                local.update { it.copy(trackErrors = it.trackErrors + (part to friendlyError(e))) }
            }
        }
    }

    /** The sheets' tracks-for-everyone state for the item playing here. */
    private fun tracksUi(item: Item?, loaded: Boolean, tracks: List<MediaTrack>, b: SessionBits, l: Local): TracksUiState {
        if (item == null || !loaded) return TracksUiState()
        val holder = b.self?.can(Permissions.TRACKS_CONTROL) == true
        val a = TrackMatch.describe(tracks, "audio", comesWithVideo)
        val sb = TrackMatch.describe(tracks, "sub", comesWithVideo)
        val ar = TrackRule.of(item.tracks?.audio)
        val sr = TrackRule.of(item.tracks?.subtitle)
        return TracksUiState(
            audio = TracksForEveryone.view(TrackPart.Audio, ar, a.map { it.second }, holder),
            subtitle = TracksForEveryone.view(TrackPart.Subtitle, sr, sb.map { it.second }, holder),
            canSet = holder && ProtocolInfo.Features.TRACKS_CONTROL in b.features,
            audioTracks = a.map { it.first.id to it.second },
            subTracks = sb.map { it.first.id to it.second },
            audioRule = ar,
            subRule = sr,
            audioError = l.trackErrors[TrackPart.Audio],
            subError = l.trackErrors[TrackPart.Subtitle],
        )
    }

    // ---- Subtitles ----------------------------------------------------------------------------

    fun chooseSubtitle(choice: SubChoice) {
        // "Next to the video": read like Load a file…, so it becomes "Your file" (and is shared if the box is ticked).
        if (choice is SubChoice.Beside) return loadSubtitle(Uri.parse(choice.ref))
        val item = currentItem() ?: return
        if (session.value != null) {
            val d = described(TrackPart.Subtitle)
            val asTrack: TrackChoice? = when (choice) {
                SubChoice.Off -> TrackChoice.Off
                is SubChoice.Embedded -> d.firstOrNull { it.first.id == choice.trackId }?.let { TrackChoice.Track(it.second) }
                else -> null
            }
            if (!allowedHere(TrackPart.Subtitle, item, asTrack)) return // locked for everyone (the sheet greys it out)
            everyone.picked(item.id, TrackPart.Subtitle, asTrack, TrackRule.of(item.tracks?.subtitle))
        }
        local.update { it.copy(choices = it.choices + (item.id to choice), status = null) }
        applyChoice(choice)
    }

    fun setShare(on: Boolean) = local.update { it.copy(share = on) }

    /** Load a file…: shown at once as "Your file", and shared too when the box is ticked (§1.3). */
    fun loadSubtitle(uri: Uri) {
        val s = session.value
        val item = currentItem() ?: return status("Open a video first.")
        // A subtitle lock for everyone rules out the viewer's own files (docs §13.8, 3). Alone there is none.
        if (s != null) TracksForEveryone.view(TrackPart.Subtitle, TrackRule.of(item.tracks?.subtitle), described(TrackPart.Subtitle).map { it.second }, holder())
            .lockedBy?.let { return status("Locked by $it.") }
        scope.launch {
            val name = withContext(Dispatchers.IO) { MediaProbe.displayName(context, uri) }?.replace(Regex("[/\\\\]"), "_") ?: "subtitles.srt"
            if (ScreenSession.subtitleFormatOf(name) == null) return@launch status("Kino reads .srt, .vtt, .ass and .ssa subtitle files.")
            val bytes = try {
                withContext(Dispatchers.IO) {
                    val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("unreadable")
                    val file = File(cacheRoot, "own/${item.id}/$name")
                    file.parentFile?.mkdirs()
                    file.writeBytes(data)
                    data
                }
            } catch (e: Exception) {
                Diag.add("media", "own subtitle unreadable: ${e.javaClass.simpleName}")
                return@launch status("Couldn't load the subtitles: ${friendlyError(e)}")
            }
            val own = SubChoice.Own(name, File(cacheRoot, "own/${item.id}/$name").path)
            local.update { it.copy(own = it.own + (item.id to own), choices = it.choices + (item.id to own), status = null) }
            applyChoice(own)
            if (s != null && local.value.share && s.can(Permissions.SUBTITLES_SHARE)) {
                status("Sharing…")
                try {
                    s.shareSubtitle(item.id, name, bytes)
                    status("Shared $name with everyone.")
                } catch (e: Exception) {
                    status("Couldn't share: ${if (e is TheatreException && e.status == 413) "the file is over 1 MB compressed" else friendlyError(e)}")
                }
            }
        }
    }

    /** Stop sharing this file: removed for everyone; anyone showing it goes back to Off. The theatre checks rank. */
    fun unshare() {
        val s = session.value ?: return
        val item = s.currentItem.value ?: return
        val meta = SubtitleChoices.unshareable(local.value.choices[item.id] ?: return, s.subs.value, s.self.value?.id, s.can(Permissions.SUBTITLES_SHARE))
            ?: return
        scope.launch {
            runCatching { s.unshareSubtitle(meta.id) }
                .onSuccess { status("Stopped sharing ${meta.name}.") }
                .onFailure { status(friendlyError(it)) }
        }
    }

    fun setSubtitleOffset(ms: Double) {
        val key = currentOffsetKey() ?: return
        prefs.update { it.withSubtitleOffset(key, ms) }
        applyStyle()
    }

    fun setSubtitleStyle(style: SubtitleStyle) {
        prefs.update { it.copy(subtitles = style.clamped()) }
        applyStyle()
    }

    private fun currentOffsetKey(): String? {
        val loaded = local.value.loaded?.takeIf { it.id == currentItem()?.id } ?: return null
        val choice = SubtitleChoices.shown(local.value.choices[loaded.id], player.tracks("sub"))
        return SubtitleChoices.offsetKey(choice, session.value?.subs?.value.orEmpty(), PlayerPrefs.mediaKey(loaded))
    }

    private fun applyStyle() {
        val loaded = local.value.loaded?.takeIf { it.id == currentItem()?.id }
        val picture = loaded != null && isPicture(SubtitleChoices.shown(local.value.choices[loaded.id], player.tracks("sub")), player.tracksFlow.value)
        player.applySubtitleStyle(prefs.value.value.subtitles, prefs.value.value.subtitleOffset(currentOffsetKey()), picture)
    }

    /** The subtitles shown are an embedded picture track (PGS, VobSub): only their size and position apply. */
    private fun isPicture(shown: SubChoice, tracks: List<me.sriharan.kino.core.media.MediaTrack>): Boolean {
        val id = (shown as? SubChoice.Embedded)?.trackId ?: return false
        return SubtitleStyle.isPictureCodec(tracks.firstOrNull { it.type == "sub" && it.id == id }?.codec)
    }

    /** Shows [choice] if the item's file is loaded (otherwise it applies once it is). */
    private fun applyChoice(choice: SubChoice) {
        val s = session.value
        val loaded = local.value.loaded ?: return
        if (loaded.id != currentItem()?.id) return
        scope.launch {
            try {
                when (choice) {
                    SubChoice.Off -> player.selectSubtitle(null)
                    is SubChoice.Embedded -> player.selectSubtitle(choice.trackId)
                    is SubChoice.Own -> player.showSubtitleFile(choice.path)
                    is SubChoice.Beside -> Unit // never kept as a choice: chosen, it is loaded as Own
                    is SubChoice.Shared -> s?.let { sharedFile(it, choice.id) }?.let { player.showSubtitleFile(it.path) }
                }
            } catch (e: Exception) {
                status("Couldn't load the subtitles: ${friendlyError(e)}")
            }
            applyStyle() // the timing offset belongs to the chosen file
        }
    }

    /** Downloads a shared file once into the cache, keeping its format as the extension for libmpv. */
    private suspend fun sharedFile(s: ScreenSession, id: String): File? {
        val meta = s.subs.value.firstOrNull { it.id == id } ?: return null
        val file = File(cacheRoot, "${s.code.value}/${meta.id}.${meta.format}")
        if (file.length() > 0) return file
        val bytes = s.downloadSubtitle(meta)
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
        return file
    }

    private fun status(text: String?) = local.update { it.copy(status = text) }

    // ---- Native YouTube (docs §15.6) ------------------------------------------------------------------

    /** Whether the current YouTube item plays natively, and what its Quality part shows (from ScreenController). */
    fun setYouTube(native: Boolean, quality: YouTubeQualityUi?) = local.update { it.copy(ytNative = native, ytQuality = quality) }

    /** The viewer's own YouTube quality, kept on the device for every screen and video until Screen default. */
    val youTubeChoice: kotlinx.coroutines.flow.Flow<YouTubeQuality.Choice> =
        prefs.value.map { YouTubeQuality.Choice.of(it.youtubeQuality) }.distinctUntilChanged()

    fun setYouTubeQuality(choice: YouTubeQuality.Choice) = prefs.update { it.copy(youtubeQuality = choice.pref) }

    // ---- Audio track ----------------------------------------------------------------------------

    /** The viewer's own pick: kept for the item (it comes back when the item plays again), within a lock. */
    fun selectAudio(id: Int) {
        val item = session.value?.currentItem?.value
        val pick = described(TrackPart.Audio).firstOrNull { it.first.id == id }?.let { TrackChoice.Track(it.second) }
        if (item != null) {
            if (!allowedHere(TrackPart.Audio, item, pick)) return
            everyone.picked(item.id, TrackPart.Audio, pick, TrackRule.of(item.tracks?.audio))
        }
        player.selectAudio(id)
    }

    // ---- Chapters and the time ------------------------------------------------------------------

    /** The Chapters list opened: its pictures are taken now (once per file) from [source], the item's file or link. */
    fun chapterPictures(source: Uri) {
        val loaded = local.value.loaded?.takeIf { it.id == currentItem()?.id } ?: return
        val rows = me.sriharan.kino.core.media.Chapters.rows(player.chaptersFlow.value)
        thumbs.ensure(PlayerPrefs.mediaKey(loaded), source, rows, player.mediaDuration)
    }

    /** A tap on the left time: elapsed or remaining, remembered (C-12.15). */
    fun toggleRemaining() = prefs.update { it.copy(showRemaining = !it.showRemaining) }

    // ---- Picture and sound ----------------------------------------------------------------------

    private fun viewKey(): String? {
        val loaded = local.value.loaded ?: return null
        return if (loaded.id == currentItem()?.id) PlayerPrefs.mediaKey(loaded) else null
    }

    fun setView(v: ViewSettings) {
        val key = viewKey()
        prefs.update { it.withView(key, v) }
        player.applyView(prefs.value.value.viewFor(key))
    }

    fun rememberForFile(on: Boolean) {
        val key = viewKey() ?: return
        prefs.update { it.rememberForFile(key, on) }
        player.applyView(prefs.value.value.viewFor(key))
    }

    fun resetView() {
        val key = viewKey()
        prefs.update { it.resetView(key) }
        player.applyView(prefs.value.value.viewFor(key))
    }

    fun setSyncOffset(ms: Double) {
        prefs.update { it.withSyncOffset(ms) }
        session.value?.engine?.personalOffsetMs = prefs.value.value.syncOffsetMs
    }

    fun setShowSyncDetails(on: Boolean) = prefs.update { it.copy(showSyncDetails = on) }

    /**
     * The slider: above 100% needs this run's yes (Windows 0.6.0, [VolumeRules]); until then it stays at 100 and the
     * question opens, remembering where it was dragged to.
     */
    fun setVolume(percent: Double) {
        val change = VolumeRules.slider(percent, prefs.value.value.boostAccepted)
        prefs.update { it.withVolume(change.volume) }
        if (change.warn) local.update { it.copy(askBoostTo = percent) }
        player.setVolume(prefs.value.value.effectiveVolume)
        showIndicator()
    }

    /** ↑ / ↓ on a keyboard: 5% steps, stopping at 100% until the boost was allowed this run (never a question). */
    fun nudgeVolume(steps: Int) {
        val p = prefs.value.value
        prefs.update { it.withVolume(VolumeRules.nudge(p.effectiveVolume, steps, p.boostAccepted)) }
        player.setVolume(prefs.value.value.effectiveVolume)
        showIndicator()
    }

    /** "Boost anyway" sets the value dragged to (105–200 on the 5% grid); "Keep at 100%" leaves it at 100. */
    fun answerBoost(allow: Boolean) {
        val to = local.value.askBoostTo
        local.update { it.copy(askBoostTo = null) }
        if (!allow) return
        boostThisRun = true
        prefs.update { it.copy(boostAccepted = true).withVolume(VolumeRules.boostTo(to ?: PlayerPrefs.BOOST_START)) }
        player.setVolume(prefs.value.value.effectiveVolume)
        showIndicator()
    }

    /** Mute is not saved (as Windows and the web). */
    fun toggleMute() {
        local.update { it.copy(muted = !it.muted) }
        player.setMuted(local.value.muted)
        showIndicator()
    }

    private var indicatorJob: Job? = null

    /** "Volume 85%", "Volume 150% (boost)" or "Muted" over the video for 1.5 s (Windows 0.6.0, C-16.9). */
    private fun showIndicator() {
        val text = VolumeRules.indicator(prefs.value.value.effectiveVolume, local.value.muted)
        local.update { it.copy(indicator = text) }
        indicatorJob?.cancel()
        indicatorJob = scope.launch {
            kotlinx.coroutines.delay(VolumeRules.INDICATOR_MS)
            local.update { it.copy(indicator = null) }
        }
    }

    companion object {
        /** The item id of what plays alone ([attachAlone]); a screen's item ids never look like it. */
        const val ALONE_ID = "alone"

        /** The boost was allowed since Kino started (the process): asked again after a restart. */
        @Volatile private var boostThisRun = false
    }
}

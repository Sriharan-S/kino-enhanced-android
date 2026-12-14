package me.sriharan.kino.ui.adaptive

import kotlin.math.min

/** How the player is laid out (wiki Reference-Android-Design §2). */
enum class PlayerMode { Stacked, Tabletop, Immersive, Supporting }

/** The side panel's tabs: Viewers, Playlist, Chat (the same order everywhere). */
enum class PanelTab(val title: String) { Viewers("Viewers"), Playlist("Playlist"), Chat("Chat") }

/** What Back does in the player, first that applies (§4). */
enum class BackStep { ClosePanel, ExitFullscreen, ShowLobby, Leave }

/**
 * The player's layout rules as plain functions of the window (unit-tested in PlayerLayoutTest): which mode, how tall
 * the video is when stacked, how wide the pane and the side sheet are.
 */
object PlayerLayout {
    /** Stacked video's share of the window's height at most, so the tabs keep the rest (§2.1). */
    const val STACKED_VIDEO_MAX = 0.45f
    const val DEFAULT_ASPECT = 16.0 / 9.0
    const val MIN_ASPECT = 4.0 / 3.0
    const val MAX_ASPECT = 21.0 / 9.0

    /** Immersive's side sheet: 360 dp at most, 40% of the window at most (0.3.3 rule). */
    const val SIDE_PANEL_MAX_DP = 360f
    const val SIDE_PANEL_SHARE = 0.4f

    fun mode(window: WindowClass, fullscreen: Boolean): PlayerMode = when {
        fullscreen || window.compactHeight -> PlayerMode.Immersive
        window.tabletop && window.hingeTopDp != null -> PlayerMode.Tabletop
        window.widthDp >= WindowClass.MEDIUM_MAX -> PlayerMode.Supporting
        else -> PlayerMode.Stacked
    }

    /** The video's shape for layout: 16:9 until known, a portrait or odd video clamped between 4:3 and 21:9. */
    fun aspect(videoAspect: Double?): Double =
        (videoAspect?.takeIf { it.isFinite() && it > 0 } ?: DEFAULT_ASPECT).coerceIn(MIN_ASPECT, MAX_ASPECT)

    /** Stacked: as wide as the window, as tall as its shape needs, at most 45% of the height. */
    fun stackedVideoHeight(widthDp: Float, heightDp: Float, videoAspect: Double?): Float =
        min((widthDp / aspect(videoAspect)).toFloat(), heightDp * STACKED_VIDEO_MAX)

    /** The supporting pane's width (§2.4). */
    fun paneWidth(widthDp: Float): Float = if (widthDp >= WindowClass.LARGE_MIN) 400f else 360f

    /** Immersive's side sheet width. */
    fun sidePanelWidth(widthDp: Float): Float = min(SIDE_PANEL_MAX_DP, widthDp * SIDE_PANEL_SHARE)

    /**
     * Back in the player once no sheet or dialog took it (those close themselves first): the side sheet, then
     * fullscreen, then alone the lobby, else leaving the screen (the host is asked).
     */
    fun back(panelOpen: Boolean, fullscreen: Boolean, alone: Boolean): BackStep = when {
        panelOpen -> BackStep.ClosePanel
        fullscreen -> BackStep.ExitFullscreen
        alone -> BackStep.ShowLobby
        else -> BackStep.Leave
    }
}

# Changelog

All notable changes to Kino for Android. Versions follow [Semantic Versioning](https://semver.org); releases will be
tagged `v<version>`, and each `## <version>` section becomes that release's notes.

## Unreleased

- **Start of the Android client:** Kotlin, Jetpack Compose and libmpv, Android 8 and later. The app has the original
  Kino's logo as its launcher icon (adaptive, with a themed-icon layer), its colours and Lexend, and follows the
  system's dark or light setting. Kino keeps nothing in backups: the device key stays on the device.
- **The screen:** joining or creating a screen from the lobby opens it: the video (libmpv, hardware decoding with a
  software fallback) with the screen's name, viewers and ping above it, a seek bar (hh:mm:ss), play or pause and ±10 s
  under it, and Viewers, Playlist and Chat tabs. **Open files…** adds files from the phone; each item plays your own
  copy, matched by name and length as on Windows, or the one you choose (**Choose…** / **Change**). Links play too;
  YouTube items say they aren't on Android yet. Leaving, being kicked or a screen closing returns to the lobby with
  the reason.
- **Fullscreen:** turn the phone (or press the fullscreen button) and the video fills the display; the controls lie
  over it and fade 3 s after the last tap while playing. The display stays awake while the screen plays.
- **Invites:** `Invite…` in the Viewers tab shows the code and link and shares them through Android's share sheet.
  `kino://` links (the invite page's "Open in the Kino app") open Kino and join the screen.
- **In the background:** while you are in a screen, Kino keeps playing and in sync with the app in the background, and
  a media notification shows what plays and in which screen, with previous, play/pause and next (through the screen,
  with your permissions). A call or another app's sound mutes Kino here and unmutes it after, without pausing anyone.
- **Fixed while porting (as in Kino for Windows and on the web):** a drop in the second after joining now reconnects; a
  refused reconnect ends the screen once; one clock-sync round at a time; leaving switches the sync engine off.
- **Core, ported from Kino for Windows with its tests:** the protocol v1 types and permissions; clock sync, the rate
  controller, the sync engine and the status reporter.

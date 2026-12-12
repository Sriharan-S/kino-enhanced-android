# Changelog

All notable changes to Kino for Android. Versions follow [Semantic Versioning](https://semver.org); releases are
tagged `v<version>`, and each `## <version>` section becomes that release's notes.

## 0.4.2 — 2026-12-12

Links named by their server (Google Drive), clearer reasons when a link won't play, and chat pop-ups at the bottom
right with a fullscreen outline. Tested in CI (unit and screenshot tests, device tests on an emulator), not yet on a
phone by hand.

- **Google Drive and other download links get their real name:** when you add a link (Add or Open now, or a link
  shared to Kino) or play one alone, Kino first asks its server ("Checking the link…", at most 4 seconds) and names
  it after the file the server gives, for example "Spider-Man 2 (2004) … .mkv" instead of "download". Otherwise the
  end of the link, else the site. Names are tidied and kept to 200 characters, so the theatre never refuses a link
  for its name, and a link longer than the theatre allows (2048 characters) says so. Kino asks the way its player does
  (the same user agent): a quick check first, then the first kilobyte of the file, so a server like Drive that
  answers the quick check with an empty web page isn't mistaken for one.
- **Why a link didn't play:** when a link fails, Kino asks its server again and says what it found instead of the
  general text: "The link answered 403 Forbidden: it may be private, expired, or blocked on your network.", "The link
  answered 404 Not Found: the video isn't there any more.", that it is a web page, or that it couldn't be reached.
  Saved diagnostics now include the player's own error for a link (without the link).
- **Chat pop-ups at the bottom right:** others' messages pop up at the bottom right of the video, newest at the
  bottom (the owner's request; the same on every Kino). In fullscreen each new pop-up has an outline in the sender's
  colour and a ring that pulses twice to catch your eye, then fades (shown for a moment without the pulse when
  "Remove animations" is on). Notices in fullscreen sit above the pop-ups, or left of a tall GIF when there is no
  room above, and never cover them. Reactions float up left of the pop-ups.

## 0.4.1 — 2026-12-09

Change your name in a screen, the invite code only for those who may share it, what's playing in the lobby, double tap
to seek, and update links that stay on Kino's site. Tested in CI (unit, screenshot and device tests on an emulator, live
tests against a local theatre), not yet on a phone by hand.

- **Change your name in a screen:** on theatres that support it, your own row in Viewers has **Change name…**. The new
  name shows to everyone at once (the chat says so), is kept for this profile and is used when you reconnect. Changing
  it too often says "Slow down a little.". Tested by unit, screenshot and live tests, not yet on a phone by hand.
- **The invite code only for those who may share it:** Invite…, the screen code and New code now show only to people
  with the permission to invite (the host, co-hosts, or a role that grants it), as on the web and Windows; losing it
  closes the invite at once. Everyone else still reconnects as before. Saved diagnostics say "screen" instead of the
  code for them. Opening an invite to the screen you are in keeps you in it. Tested by unit, screenshot and live tests,
  not yet on a phone by hand.
- **What's playing in the lobby:** hosts of public screens can turn on "Show what's playing in the lobby" in the
  screen settings (on theatres that support it; off by default). Lobby rows then show "Now playing: <title>", and the
  search finds it. Tested by unit, screenshot and live tests, not yet on a phone by hand.
- **Double tap to seek:** a double tap on the left or right third of the video jumps 10 seconds back or forward (with
  permission to seek); a double tap in the middle still switches fullscreen. Tested by unit and input tests, not yet on
  a phone by hand.
- **Updates stay on Kino's site:** "What's new" after an update shows the release notes in Kino, and "Open download
  page" (it was "Open release page") opens kino.sriharan.me/download instead of GitHub. Tested by unit and screenshot
  tests.
- **Theatre refusals in plain words:** for example "You don't have permission to do that (Seek).".
- **Contract tests:** every protocol example from the theatre is checked: each field a server example has must be one
  Kino keeps, and every client message must be one Kino sends or is listed as not sent; in CI a missing folder fails.

## 0.4.0 — 2026-12-09

Profiles, Open with and Share to Kino, subtitles next to the video, notices you can read, codecs named, update when a
theatre needs it, and device icons. Tested in CI (unit, screenshot and device tests on an emulator against a theatre, a
live theatre), not yet on a phone by hand.

- **Profiles:** one phone can now be more than one viewer. Tap your name in the lobby, then **Switch…** next to Profile, and
  pick or make a profile: each has its own identity in screens, its own name, the screens you belong to, chat choices,
  picture and sound settings and resume positions. Kino restarts in the profile you pick, and the lobby shows its name.
  Your existing identity stays as the Default profile. Tested by unit and screenshot tests, not yet on a phone by hand.
- **Files that won't play say why:** when this phone can't decode part of a file, Kino names the codec (for example
  "This file's sound uses the DTS codec, which Kino can't decode on this device") in a notice that stays, and a file
  that doesn't play at all says whether its format wasn't recognised, it couldn't be opened, or which codec failed.
  Tested by unit and screenshot tests, not yet on a phone by hand.
- **Subtitles next to the video:** a subtitle file named after the video (Film.srt or Film.en.srt for Film.mkv) is offered
  under Subtitles as "Next to the video" when it reaches Kino with the video: picked together in Open files… or Match
  my files…, or in the folder you add or match. It is never turned on by itself. Tested by unit and screenshot tests,
  not yet on a phone by hand.
- **Notices you can read:** messages in a screen now stay 6 seconds each, up to three at a time, and one no longer
  replaces another. Problems you need to act on (a codec this phone can't decode, a copy whose length differs) stay
  until you tap Dismiss or the next video starts. When the theatre refuses something (for example a missing
  permission), Kino now says so. In fullscreen the notices show over the video, bottom right. Tested by unit and
  screenshot tests, not yet on a phone by hand.
- **When a theatre needs a newer Kino:** the lobby now says "Update Kino to join" with an **Update** button that opens
  the in-app update, and it opens by itself once the new version is found. Tested by unit and screenshot tests, not
  yet on a phone by hand.
- **Open with Kino and Share to Kino:** share video files (one or several) or a link from another app to Kino, or open a
  video with Kino. In a screen they are added to the playlist, used as your copy of what's playing, or matched, as
  dropping files does on Windows; outside a screen a file or link plays alone. Shared text with an invite in it joins
  that screen. Tested by unit tests, not yet on a phone by hand.
- **Device icons:** the Viewers list shows each person's platform as a small icon before their name (Windows, Linux,
  Android or a web browser, as on the web); TalkBack reads it, and a long press names it. Tested by screenshot tests,
  not yet on a phone by hand.

## 0.3.3 — 2026-12-09

- **Viewers, Playlist and Chat in fullscreen:** the fullscreen controls now have all three at the bottom right, left of
  picture and fullscreen behind a thin divider (as on Windows and the web). Viewers and Playlist show their counts,
  Chat the unread messages. One opens it on the right, next to the video; another switches it; tapping the open one or
  the panel's ✕ closes it. On a small phone the buttons get a little tighter while the panel is open, so they all fit.
  Tested by screenshot tests, not yet on a phone by hand.

## 0.3.2 — 2026-12-08

Chat that fits a phone, chat in fullscreen, the new pop-ups, and checked https links. Tested in CI (unit, screenshot and
device tests on an emulator against a theatre, a live theatre), not yet on a phone by hand.

- **Chat that fits a phone:** the chat (and every screen) now stays above the navigation bar. While you type, the top
  line, the controls and the tabs make way: the video stays at the top, and the newest messages and the message box sit
  right above the keyboard.
- **Chat in fullscreen:** a Chat button in the fullscreen controls (with the unread count) opens the chat on the right,
  next to the video. A pop-up in fullscreen opens it too, without leaving fullscreen.
- **New chat pop-ups**, the same on Windows, the web and Android: bubbles at the bottom left of the video with the
  sender's initial on their own colour, their name in that colour, and the message or GIF below. Tap one to open the
  chat; long-press one for **Mute pop-ups from <name>**.
- **Links:** Kino now checks the certificates of https links (Mozilla's list, as browsers do), and a link that won't
  play says so as a link rather than asking for another copy of a file. Tested on an emulator: an https video link
  loads and plays, and a YouTube item gets ready. YouTube refuses to play on the test machine (a cloud server), so
  whether YouTube plays needs a phone.

## 0.3.1 — 2026-12-08

YouTube fixes. Tested in CI (unit and screenshot tests, an emulator, a live theatre), not yet on a phone by hand.

- **YouTube stays closer in sync:** YouTube can't change speed, so a drift between 0.5 and 1.5 s used to stay until it
  grew past 1.5 s. Now a drift that stays over 0.5 s for 6 s gets one seek (as on Windows and the web).
- **Fixed:** turning YouTube's controls on or off could send a seek or play before the video was back, which YouTube
  answers with an error; Kino now waits until the player has the video again.

## 0.3.0 — 2026-12-08

Taps and keyboard shortcuts, and the app tested on an emulator in a screen against a theatre. Tested in CI (unit,
screenshot and input tests, an emulator, a live theatre), not yet on a phone by hand.

- **Tested on a device against a theatre:** CI now runs the app on an emulator in a screen on a local theatre, with a
  second viewer: the viewer count, chat, Add a link… and Play reaching the other viewer.
- **Taps and keys:** tap the video to play or pause for everyone (with permission), double-tap for fullscreen; in
  fullscreen a tap first brings the controls back. With a keyboard, Kino's shortcuts work as on Windows and the web:
  Space or K, ←/→ 5 s, J/L 10 s, ↑/↓ volume, M mute, F fullscreen, Esc, N/P next and previous, Home restart (alone
  too, except N and P). Quick seeks add up.
- **Fixed:** on a narrow phone the empty video's **Open files…** and **Add a link…** wrap instead of squeezing the
  second one out; leaving or losing a screen is reported before the connection is gone (it could come a moment late).

## 0.2.0 — 2026-12-08

Add a link, folders and your own copies, watching alone with resume positions, diagnostics and About. Tested in CI (unit
and screenshot tests, an emulator, a live theatre), not yet on a phone by hand.

- **Diagnostics:** Screen settings has **Save diagnostics…**: a text log of what this phone received, sent and did in the
  screen (no chat, no file names), with the version, device and clock in its first lines, for reporting a sync problem.
- **About:** the lobby's **About** shows the version, the licence and source, what stays on this phone and what is shared,
  and the credits.
- **Watch alone:** the lobby's **Watch alone:** row opens a file or plays a link on this phone, outside any screen
  (YouTube plays only in a screen). **Lobby** pauses it; the lobby then offers **Back to video** and **Close**. A file open
  alone becomes the first item of a screen you create (or is matched as your copy in one you join).
- **Resume positions:** Kino remembers where each file or link was left (every 5 s, on this phone only, up to 500).
  Alone it picks up there ("Resumed at 12:34", with **Start over**); in a screen, near the start of an item you watched
  before, it offers **Resume from 12:34** to someone who may seek.
- **Folders and your copies:** **Add folder…** adds a folder's videos (not its subfolders), in natural order. Everyone
  can **Match my files…** or **Match a folder…** to pair the playlist with their own copies without adding anything
  ("Matched 2 of 3 items."). Files are read in name order, with "Reading 2 of 5: …" while they are.
- **Add a link:** **Add a link…** in the Playlist tab, and on the video when nothing plays, takes a YouTube video or a
  direct video link (MP4, WebM…). **Add** puts it at the end; **Open now** plays it next (as on the web). YouTube videos
  get their titles; it needs the screen's "Add YouTube / links" permission.

## 0.1.1 — 2026-12-08

YouTube on Android, and GIF search without a key of your own. Tested in CI (unit and screenshot tests, an emulator,
a live theatre), not yet on a phone by hand.

- **YouTube:** YouTube items play, in YouTube's own player (the IFrame player on kino.sriharan.me/yt, as Kino for
  Windows), kept in step with everyone. Kino's volume (up to 100%) and mute apply; the Audio track button offers
  **Show YouTube's controls (quality, captions)**. A video whose owner doesn't allow other apps, a private or removed
  one, or an invalid link says why in the video area and never holds the screen up. Needs an up-to-date Android
  System WebView.
- **GIF search needs no key of your own:** Kino comes with its own GIPHY key, so the "GIPHY API key" form is gone and a
  key you saved before is forgotten. Builds without a key (your own, say) have no GIF button; pasting a GIF link and
  seeing others' GIFs work as before.

## 0.1.0 — 2026-12-08

The first Kino for Android. It has been tested in CI (unit and screenshot tests, an emulator, a live theatre), not yet
on a phone by hand.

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
- **Chat:** messages with times and GIFs, reactions over the video, pop-ups while the chat isn't in view (with an
  unread count), GIF search with your own GIPHY key, and muting or hiding someone only for you.
- **Subtitles, audio and picture:** embedded, your own and shared subtitles (share yours, timing and look), the audio
  track, zoom, aspect and fit (for all files or one), your personal sync offset, Kino's own volume with boost, and the
  sync details over the video (off by default).
- **People and the screen:** the viewers list with what you may do to each (co-host, host, roles, permissions, mute,
  kick, ban), roles and overrides, screen settings, ready checks and "wait for everyone", and playlist row actions.
- **Releases and updates:** one APK per processor type, signed, published on GitHub with checksums. Kino checks for a
  new version at start and every 6 hours and offers it in the lobby (never in a screen); **Update now** downloads the
  file for this phone, checks it against the release's checksums and installs it (Android asks once to allow Kino to
  install updates).
- **Fixed while porting (as in Kino for Windows and on the web):** a drop in the second after joining now reconnects; a
  refused reconnect ends the screen once; one clock-sync round at a time; leaving switches the sync engine off.
- **Core, ported from Kino for Windows with its tests:** the protocol v1 types and permissions; clock sync, the rate
  controller, the sync engine and the status reporter.

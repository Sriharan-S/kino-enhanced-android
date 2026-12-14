# Release test checklist (Android)

The manual part of a release (C-21.6): what the unit, screenshot and emulator tests can't see. Run it on a real phone
with the release APK before announcing the release (the tag builds and signs it), then add a row to the record at the
end. A second device in the same screen is needed for the sync and chat checks: the web client
(<https://app.kino.sriharan.me>) is enough. A second phone, or one on Android 8–12 if the main one is newer, catches
more.

Use test media, not personal files. Tick a box only after seeing it work; write what failed in the record.

## 1. Install, update and signature

- [ ] Fresh install from <https://kino.sriharan.me/get/android/latest/Kino-arm64-v8a.apk> (or the phone's ABI): Android
      asks once to allow the browser to install apps; Kino opens; About shows the version you're releasing.
- [ ] The APK's checksum is in the release's `SHA256SUMS.txt`, and its signer is Kino's release key:
      `apksigner verify --print-certs Kino-<version>-arm64-v8a.apk` shows the SHA-256 in
      <https://kino.sriharan.me/.well-known/assetlinks.json>.
- [ ] **Update from the previous release** with the in-app updater: the lobby shows "Kino <new> is available";
      Update now asks to "Allow Kino to install updates" (Open settings, allow, come back: the download starts by
      itself); Android asks to confirm; Kino closes. Open it again: "Kino updated to <new>" once, and the name,
      profiles, screens you belong to and resume positions are still there.
- [ ] Check for updates (lobby footer) says "Kino is up to date" on the new version.
- [ ] An invite link (`https://kino.sriharan.me/join…`) tapped in a chat app opens Kino straight away, not the browser
      (`adb shell pm get-app-links me.sriharan.kino` shows `kino.sriharan.me: verified`).

## 2. Permissions

- [ ] Nothing is asked on the first start. Picking files and folders needs no storage permission (Android's picker).
- [ ] The only prompt is "Install unknown apps", and only when updating.

## 3. Screens

- [ ] Create a public screen; the lobby lists it with its theatre.
- [ ] Join it from another device with the invite link, and with the code typed in.
- [ ] A private screen asks for the password; a wrong one is refused with a reason; rejoining later doesn't ask again.
- [ ] Change your name in Viewers: the other device sees it at once.
- [ ] Leave: back to the lobby; the other device sees you go.

## 4. Files, folders and links

- [ ] Open files… (one, then several) and Add folder… (natural order, no subfolders); Match my files… and Match a
      folder… pair the playlist with your copies without adding anything.
- [ ] **Open with Kino** from the Files app, and **Share to Kino** (one file, several files, a link) from another app:
      in a screen they are added or used as your copy; outside one a file or link plays alone. Shared text with an
      invite in it joins that screen.
- [ ] Add a link… with an https MP4 plays; a link that answers 404 says so; a file with sound this phone can't decode
      (DTS) names the codec in a notice that stays until Dismiss.
- [ ] A Google Drive download link (`drive.usercontent.google.com/download?id=…&export=download&confirm=t`): "Checking
      the link…" shows briefly, the item is named after the file (not "download"), and it plays; the same link played
      alone shows the file name as its title. Save diagnostics after a link that won't play: the "link error" lines say
      why, without the link.

## 5. Playback and sync

- [ ] Play, pause, seek on the bar; a tap on the video plays or pauses for everyone, a double tap goes fullscreen: the
      other device follows within a second.
- [ ] **5-minute sync check:** both devices playing, side by side; no jumps, no audible echo, the sync readout stays
      "In sync".
- [ ] **Rotate** portrait to landscape and back while playing: no restart, still in the screen, still in step.
- [ ] **Background:** press Home while playing: the sound goes on, the media notification shows the item and the
      screen, and its play/pause and next/previous control the screen (with your permissions). A phone call mutes Kino
      and unmutes it afterwards, without pausing anyone else.
- [ ] Lock the phone for a minute and unlock it: it catches up on its own.
- [ ] Fullscreen: Viewers, Playlist and Chat at the bottom right open the panel beside the video; another switches it;
      ✕ closes it.
- [ ] Turn Wi-Fi off for 10 s while playing: "Reconnecting…", then back in step without rejoining.

## 6. Chat and notices

- [ ] While typing, the message box and the newest messages sit just above the keyboard and the video stays at the
      top; nothing is under the navigation bar (gesture and three-button navigation).
- [ ] Messages and a GIF both ways; with the chat closed or in fullscreen they pop up at the bottom right of the video,
      newest at the bottom; in fullscreen each new one has an outline in the sender's colour and a ring that pulses twice
      and fades (with "Remove animations" on: shown briefly, no pulse); notices sit above them (or left of a tall GIF),
      never on them; tapping one opens the chat; a long press offers "Mute pop-ups from <name>".
- [ ] A reaction floats up on both devices.
- [ ] Notices stay about 6 s, at most three at a time; one you need to act on stays until Dismiss.

## 7. Subtitles and YouTube

- [ ] A subtitle file named after the video, picked with it (or in its folder), is offered as "Next to the video"
      and isn't turned on by itself; sharing it reaches the other device; style and offset apply.
- [ ] A YouTube link plays on both, in step; pause and seek follow; "Show YouTube's controls" brings back its quality
      menu. (Needs an up-to-date Android System WebView.)

## 7a. Added in 0.5.0

- [ ] Fullscreen (landscape) on the phone: the bottom controls are one slim seek row and one row of buttons, about a
      fifth of the screen; the seek bar is easy to hit and drag (its dot grows); the times sit beside it; tapping the left
      time switches to the time remaining and back.
- [ ] A tap on the video never plays or pauses; in fullscreen it shows or hides the controls; double taps still seek on the
      sides and switch fullscreen in the middle.
- [ ] Audio: the tracks, the sync offset and the volume; past 100% asks ("Keep at 100%" / "Boost anyway"), and asks again
      after Kino is swiped away and opened; "Volume 150% (boost)" shows over the video.
- [ ] A file with chapters: the Chapters button names the chapter; the list shows pictures in their shape; a tap seeks.
- [ ] A link on a slow network: the spinner, then "Buffering…" or "Loading…".
- [ ] Subtitles off: timing and look greyed out; a PGS (Blu-ray) track: colour/outline/box greyed, size and position work.
- [ ] A YouTube item plays in Kino's player (Kino's controls, captions in Subtitles, other languages in Audio), in sync
      with the web; Picture's Quality changes it and reloads where everyone is; the screen setting YouTube quality works.
      A video that can't play directly (age-restricted) falls back to YouTube's player with the notice.
- [ ] Tracks for everyone: the host sets an audio track and subtitles for everyone and a limit; the other device switches
      with a notice and greys out the rest; "Let everyone choose" frees it.
- [ ] More reactions: the picker, a search, a skin tone; the quick bar puts your most used first next time.
- [ ] A Google Drive share link plays; a private one says why. "Use my own link…" plays another copy in step.
- [ ] Lobby: Join on a row shows "Joining…"; the host's Leave asks and says who takes over; tap your own viewer card to
      rename.
- [ ] Fullscreen chat pop-up: the video's edge glows in the sender's colour, the bubble has no outline.
- [ ] Save diagnostics after a crash includes the log's end (and no chat text, codes or keys).

## 7b. Added in 0.6.0 (the redesign, Open with Kino, Make it a screen)

- [ ] Open with from a file manager: long-press a video, Open with, Kino is listed; it plays at once, alone, where you
      left it last time; a .srt of the same name shared with it is under Subtitles ("Next to the video").
- [ ] Open with from a browser download (Chrome's Downloads, tap a downloaded .mp4/.mkv): Kino is offered and plays it.
      A video link in the browser offers Kino too and plays it alone.
- [ ] With Kino open in the lobby or alone, open another video with Kino: it replaces what played, no question.
- [ ] In a screen as host, open a video with Kino: it plays for everyone (Open now). As a viewer without "add to
      playlist", one that matches nothing shows the notice with **Play alone instead**, which leaves and plays it alone.
- [ ] Make it a screen while a file plays alone at, say, 5:00: Create (the last name and visibility filled in), the
      screen starts at 5:00 playing, the picture doesn't blink or restart; a second device joins and is in step. Same while
      paused: it stays paused. Turn off the network and try: it keeps playing alone and says why.
- [ ] A YouTube link opened or shared with Kino outside a screen: Make it a screen opens straight away; the screen starts
      with that video.
- [ ] Picture, Audio and Subtitles alone: zoom, an audio track, a subtitle track and your own .srt all apply.
- [ ] Phone upright: video at the top, controls, then the tabs with counts and the unread badge; typing in Chat keeps the
      video and the input above the keyboard.
- [ ] Turn the phone while playing: the video never restarts or goes black; Viewers/Playlist/Chat open beside the video;
      a chat message being typed survives the turn.
- [ ] Sheets: on a phone upright they slide up and drag down to close; on its side they open from the right with the
      video still visible; nothing is cut off at the bottom; the keyboard never covers a field (Create, Add a link).
- [ ] Back: a sheet, then the side panel, then fullscreen, then the lobby (alone) or the leave question (host); the
      predictive back animation shows on About.
- [ ] A tablet or a foldable (if one is at hand): the panel beside the video, its hide button; fullscreen in place;
      half-folded, the video above the fold.
- [ ] Lobby at the phone's smallest font and at the largest: nothing overlaps; ⋮ → Check for updates and About.

## 8. Profiles, leave and uninstall

- [ ] Lobby, your name, Switch…: make a second profile; Kino restarts in it, shows its name, and is a different viewer
      in a screen. Switching back restores the first one's name and settings.
- [ ] Swipe Kino away from Recents while in a screen: the other device sees you leave (at once, or as away and then
      gone within a minute).
- [ ] Uninstall from Settings, Apps: Kino is gone. A reinstall is a new viewer (the device key isn't backed up).

## Record

| Date | Version | Phone, Android version | ABI | Tester | Other device | Result | Notes |
|---|---|---|---|---|---|---|---|
| | | | | | | | |

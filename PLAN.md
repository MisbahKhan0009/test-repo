# Grab: plan

Grab (working name) is an Android browser with yt-dlp built in. You browse a site,
press Download, and pick which videos and images to save in full quality.

## Scope of version 1

Browser
- Tabs, address bar with search, back, forward, reload
- Bookmarks, desktop site switch
- Site logins stay in the app and are passed to downloads as cookies

Finding media
- Scan of the open page: images, videos, links to media files
- Media addresses seen while the page loads (mp4, m3u8, mpd and similar)
- The page itself, handed to yt-dlp; playlists are listed item by item

Picking
- Grid with thumbnails, filter by All, Videos, Images
- Tick items one by one, or Select all
- Small icons and tracking pixels hidden by default

Downloading
- Videos: yt-dlp, best video and audio, merged with ffmpeg
- Images and direct files: the app's own downloader, asking for the original size
- Foreground service, queue, progress, pause, resume, retry, cancel
- Files go to Download/Grab
- yt-dlp can be updated from the menu

## Not included
- DRM protected services
- iOS
- Play Store release (the APK is installed directly)

## Stack
- Kotlin, plain Android views, own theme (no Material components)
- System WebView
- youtubedl-android 0.18.1 (Python, yt-dlp, QuickJS) and its ffmpeg module
- minSdk 24, targetSdk 34
- APK built by GitHub Actions

## Look
Black background, grain and a soft glow from one corner, flat single colour
buttons with no shadows.

## Steps
1. Plan (this file)
2. Media finding and full size image rules, with unit tests
3. Browser screen
4. Picker
5. Download service and downloads screen
6. GitHub Actions build, fix until the APK builds
7. Test on a phone and fix what breaks

## Licence note
youtubedl-android is GPL-3.0, so a shared build of Grab has to be GPL-3.0 too.

## Status (14 Dec 2026)
Steps 1 to 6 are done: the APK builds on GitHub Actions and unit tests pass.
Step 7 is next: nothing has been run on a phone yet.

To check on the phone
- yt-dlp starts on first launch and a YouTube video downloads with sound
- Picker on an image heavy site, Select all, files arrive in Download/Grab
- Downloads continue with the screen off; pause, resume and retry
- A download from a site that needs sign in

## Version 0.2 (done)
1. Crash on the Download button fixed: the picker redrew itself before its `note` field was set
2. Ad block with an on/off switch: blocked host list, hidden ad boxes, YouTube ad skip
3. New interface: start page, own icons and font, floating bottom bar, new picker and downloads screens
4. Google is the default search engine
5. Emulator test on GitHub Actions (push to `grab-test`): Download, Select all and saving files pass

Still to check on a real phone: YouTube downloads, YouTube ad skip, sites that need sign in.

## Version 0.3
1. Stronger ad block: bigger host list, EasyList rules (requests and page boxes), popup and
   redirect blocking, script that runs before the page (needed for YouTube ads), service workers
2. One entry per video, 720p or the next best below it by default, quality can be changed
3. Download speed on the downloads screen and in the notification
4. Settings: downloads at the same time, parts per file (own splitter for direct files,
   aria2c and parallel fragments for yt-dlp)
5. Emulator test covers each of these

## Version 0.4
1. Saved files: real file name from the video title, always .mp4 for video, saved through
   MediaStore so they show in Files and Gallery apps (no ids or odd extensions in the name)
2. One tap bulk download: "All videos" button in the picker takes every video on the current
   page, one entry per video, no images. Quality Auto = best up to 1080p (720p if nothing
   fits). Auto is the default
3. Optional paging: off by default. If switched on (2, 3, 5 or 10 pages) the app follows the
   page's "next" link in a hidden view and collects the videos of each page too
4. Emulator test: file names, MediaStore listing, bulk button, paging off and on

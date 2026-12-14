# Grab

An Android browser with yt-dlp built in. Open a page, press **Download**, tick the
videos and images you want (or **Select all**), and they are saved in full size to
`Download/Grab`.

## Getting the APK
Open the **Actions** tab, pick the latest "Build APK" run and download `grab-apk`.
Unzip it and install `app-debug.apk`. It is built for 64-bit ARM phones, Android 7
or newer.

## Use
- **Download** scans the page you are on. **Scroll for more** loads further items on
  long pages.
- The first item from yt-dlp can take a few seconds to show up.
- The shield button turns ad block on and off. Turn it off if a site you trust breaks.
- Each video is listed once. It downloads at 720p, or the next one below. Change it in the
  picker for one batch, or in **Menu, Settings** for good.
- **Menu, Settings** also sets how many downloads run at once and how many parts each file
  is split into.
- If a video site stops working, use **Update yt-dlp** in the menu.
- DRM protected services do not work.

See [PLAN.md](PLAN.md) for scope and status.

## Credits
Ad host lists by [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (MIT) and
[HaGeZi](https://github.com/hagezi/dns-blocklists) (GPL-3.0). Page rules from
[EasyList](https://github.com/easylist/easylist) (GPL-3.0 or CC BY-SA 3.0). Font:
[Outfit](https://github.com/Outfitio/Outfit-Fonts) (OFL). Icons: [Lucide](https://lucide.dev) (ISC).

## Licence
Uses [youtubedl-android](https://github.com/yausername/youtubedl-android), which is
GPL-3.0. Share builds under GPL-3.0.

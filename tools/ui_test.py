"""Drives the app on an emulator. Writes screenshots and a report to results/."""
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

OUT = "results"
APP = "com.misbahkhan.grab"
SITE = "/tmp/site"
report = open(f"{OUT}/report.txt", "w")


def log(*parts):
    line = " ".join(str(p) for p in parts)
    print(line, flush=True)
    report.write(line + "\n")
    report.flush()


def sh(command, timeout=120):
    try:
        done = subprocess.run(command, shell=True, capture_output=True, timeout=timeout)
        return done.stdout.decode(errors="replace")
    except subprocess.TimeoutExpired:
        return "timeout: " + command


def adb(command, timeout=120):
    return sh("adb " + command, timeout)


def shot(name):
    sh(f"adb exec-out screencap -p > /tmp/shot.png")
    sh(f"ffmpeg -y -loglevel error -i /tmp/shot.png -vf scale=480:-1 {OUT}/{name}.jpg")


def nodes():
    for _ in range(5):
        adb("shell rm -f /sdcard/ui.xml")
        said = adb("shell uiautomator dump /sdcard/ui.xml 2>&1", 40)
        text = adb("shell cat /sdcard/ui.xml")
        if not text.startswith("<?xml"):
            log("screen dump failed:", said.strip()[:200])
        if text.startswith("<?xml"):
            return list(ET.fromstring(text.encode()).iter("node"))
        time.sleep(2)
    return []


def tap(pattern, wait=2):
    for node in nodes():
        name = node.get("content-desc") or node.get("text") or ""
        if re.fullmatch(pattern, name):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            adb(f"shell input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
            time.sleep(wait)
            log("tapped", repr(name))
            return True
    log("NOT FOUND", pattern)
    return False


def alive(step):
    running = adb(f"shell pidof {APP}").strip()
    log(step, "app running" if running else "APP NOT RUNNING")


def page(name, title, body):
    with open(f"{SITE}/{name}", "w") as out:
        out.write("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                  f"<title>{title}</title><style>body{{font-family:sans-serif;margin:16px}}"
                  f"img,video{{width:100%;margin:6px 0}}img.i{{width:40px}}</style><h2>{title}</h2>{body}")


def make_site():
    os.makedirs(f"{SITE}/hls", exist_ok=True)
    os.makedirs(f"{SITE}/banners", exist_ok=True)
    for name, colour in (("one", "0xE8765C"), ("two", "0x5C8FE8"), ("three", "0x6FBF73")):
        sh(f"ffmpeg -y -loglevel error -f lavfi -i color={colour}:s=900x900 -frames:v 1 {SITE}/{name}.jpg")
    sh(f"ffmpeg -y -loglevel error -f lavfi -i color=white:s=40x40 -frames:v 1 {SITE}/icon.png")
    sh(f"ffmpeg -y -loglevel error -f lavfi -i color=red:s=728x90 -frames:v 1 {SITE}/banners/promo-728x90.png")
    sh(f"ffmpeg -y -loglevel error -f lavfi -i testsrc=s=640x360:d=3 -f lavfi -i sine=d=3 "
       f"-c:v libx264 -pix_fmt yuv420p -c:a aac -shortest {SITE}/clip.mp4")

    # One video in three qualities.
    master = "#EXTM3U\n"
    for width, height, rate in ((640, 360, 400_000), (1280, 720, 1_200_000), (1920, 1080, 2_500_000)):
        os.makedirs(f"{SITE}/hls/{height}", exist_ok=True)
        sh(f"ffmpeg -y -loglevel error -f lavfi -i testsrc=s={width}x{height}:d=6:r=25 -f lavfi -i sine=d=6 "
           f"-c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -shortest -f hls -hls_time 2 "
           f"-hls_playlist_type vod {SITE}/hls/{height}/index.m3u8", 300)
        master += (f'#EXT-X-STREAM-INF:BANDWIDTH={rate},RESOLUTION={width}x{height},'
                   f'CODECS="avc1.64001f,mp4a.40.2"\n{height}/index.m3u8\n')
    with open(f"{SITE}/hls/master.m3u8", "w") as out:
        out.write(master)

    with open(f"{SITE}/big.mp4", "wb") as out:
        out.write(open(f"{SITE}/clip.mp4", "rb").read())
        out.write(os.urandom(12_000_000))

    page("page.html", "Test page", """<video src="clip.mp4" controls preload="metadata"></video>
<img src="one.jpg"><img src="two.jpg"><a href="three.jpg"><img src="two.jpg?thumb"></a><img class=i src="icon.png">""")
    page("video.html", "Quality test", '<video src="hls/master.m3u8" controls preload="metadata"></video>')
    for n in range(1, 6):
        shutil.copy(f"{SITE}/clip.mp4", f"{SITE}/film{n}.mp4")
    page("list1.html", "List one", '<video src="film1.mp4" controls></video><video src="film2.mp4" controls></video>'
         '<img src="one.jpg"><a rel="next" href="list2.html">Next</a>')
    page("list2.html", "List two", '<video src="film3.mp4" controls></video><video src="film4.mp4" controls></video>'
         '<a rel="next" href="list3.html">Next</a>')
    page("list3.html", "List three", '<video src="film5.mp4" controls></video>')
    page("big.html", "Big file", '<p><a href="big.mp4">Big video</a></p>')
    page("ads.html", "Ads test", """<p id=r>checking</p>
<div class="ad-slot" style="background:red;height:80px">AD SLOT BOX</div>
<div id="ad_banner" style="background:red;height:80px">AD BANNER BOX</div>
<ins class="adsbygoogle" style="display:block;background:red;height:80px">GOOGLE AD BOX</ins>
<img src="banners/promo-728x90.png">
<script src="https://securepubads.g.doubleclick.net/tag/js/gpt.js"></script>
<script>
document.getElementById('r').textContent =
  window.open('http://popup.example.org/') === null ? 'popup was stopped' : 'popup got through';
setTimeout(function () { location.href = 'http://redirect.example.org/'; }, 2500);
</script>""")


def texts():
    return " | ".join(filter(None, ((n.get("text") or n.get("content-desc") or "") for n in nodes())))


def check(label, good, detail=""):
    log("PASS" if good else "FAIL", label, detail)


def requests():
    try:
        return open(f"{OUT}/requests.txt").read()
    except OSError:
        return ""


def visit(path, wait=12):
    adb(f"shell am start -W -a android.intent.action.VIEW -d http://10.0.2.2:8000/{path} -n {APP}/.MainActivity")
    time.sleep(wait)


def pull(pattern):
    """Copies the newest matching download here and returns its path."""
    names = adb("shell ls -t /sdcard/Download/Grab").split("\n")
    for name in names:
        if re.search(pattern, name.strip()):
            adb(f"pull '/sdcard/Download/Grab/{name.strip()}' /tmp/pulled")
            return "/tmp/pulled"
    return None


def main():
    make_site()
    open(f"{OUT}/requests.txt", "w").close()
    server = subprocess.Popen([sys.executable, "tools/test_server.py", SITE, f"{OUT}/requests.txt"])
    log(adb("install -g app/build/outputs/apk/debug/app-debug.apk", 600).strip())
    adb("logcat -c")
    adb(f"shell pm grant {APP} android.permission.POST_NOTIFICATIONS")

    adb(f"shell am start -W -n {APP}/.MainActivity")
    time.sleep(25)
    shot("01-start")
    alive("start page:")

    log("--- ad block")
    visit("ads.html")
    shot("02-ads")
    seen = texts()
    check("ad boxes hidden", "AD SLOT BOX" not in seen and "AD BANNER BOX" not in seen and "GOOGLE AD BOX" not in seen)
    check("banner image never requested", "promo-728x90" not in requests())

    log("--- one entry per video")
    visit("video.html")
    tap("Download", wait=45)
    shot("03-video-picker")
    tap("Select all")
    shot("04-video-selected")
    check("one video listed", tap(r"Download 1", wait=45))
    clip = pull("Quality|master")
    height = sh(f"ffprobe -v error -select_streams v -show_entries stream=height -of csv=p=0 {clip}").strip() if clip else ""
    check("downloaded at 720p", height == "720", f"height={height or 'no file'}")

    log("--- parts and speed")
    visit("big.html")
    tap("Download", wait=40)
    shot("05-big-picker")
    tap("Select all")
    tap(r"Download \d+", wait=1)
    tap("Downloads", wait=5)
    shot("06-speed")
    seen = texts()
    check("speed shown", re.search(r"(KB|MB)/s", seen) is not None, seen[:300])
    time.sleep(45)
    shot("07-big-done")
    got = pull("(?i)^big.*mp4")
    check("big file complete", got is not None and sh(f"cmp {got} {SITE}/big.mp4 && echo same").strip() == "same")
    ranges = set(re.findall(r"GET /big.mp4 range=bytes=(\d+-\d+) ", requests())) - {"0-0"}
    check("big file fetched in parts", len(ranges) >= 4, str(sorted(ranges)))
    tap("Back")

    log("--- page video and pictures")
    visit("page.html")
    tap("Download", wait=45)
    shot("08-picker")
    tap("Select all")
    tap(r"Download \d+", wait=60)
    check("yt-dlp used aria2c", re.search(r"GET /clip.mp4 .*aria=yes", requests()) is not None)

    log("--- bulk download, this page only")
    visit("list1.html")
    tap("Download", wait=40)
    shot("15-bulk-picker")
    check("videos counted once", "All videos (2)" in texts(), texts()[:300])
    tap(r"All videos \(2\)", wait=30)
    names = adb("shell ls /sdcard/Download/Grab")
    check("this page videos saved", "film1.mp4" in names and "film2.mp4" in names)
    check("no pictures, no later pages", "film3.mp4" not in names and "film5.mp4" not in names)
    listing = adb("shell content query --uri content://media/external/downloads --projection _display_name")
    check("listed in media store", "film1.mp4" in listing, listing[:200])

    log("--- bulk download with next pages")
    visit("list1.html")
    tap("Download", wait=40)
    tap("Off", wait=1)
    shot("16-pages-on")
    tap(r"All videos, 2 more pages", wait=90)
    names = adb("shell ls /sdcard/Download/Grab")
    check("next pages videos saved", all(f"film{n}.mp4" in names for n in (3, 4, 5)), names.replace("\n", " ")[:300])

    log("--- settings")
    tap("Menu")
    shot("09-menu")
    tap("Settings")
    shot("10-settings")
    tap("More: Parts per file")
    tap("Less: Downloads at once")
    shot("11-settings-changed")
    adb("shell input keyevent 4")
    time.sleep(2)
    tap("Downloads", wait=4)
    shot("12-downloads")
    log("--- Download/Grab")
    log(adb("shell ls -l /sdcard/Download/Grab"))
    tap("Back")
    alive("end:")

    log("--- youtube, not asserted")
    visit("", 1)
    adb(f"shell am start -W -a android.intent.action.VIEW -d https://m.youtube.com/watch?v=jNQXAC9IVRw -n {APP}/.MainActivity")
    time.sleep(25)
    shot("13-youtube")
    tap("Download", wait=60)
    shot("14-youtube-picker")
    adb("shell input keyevent 4")

    sh(f"adb logcat -d -v time > {OUT}/full.log")
    sh(f"grep -nE 'com.misbahkhan|AndroidRuntime|FATAL|DEBUG  |lowmemory|am_kill|Killing|ANR in' {OUT}/full.log | tail -150 > {OUT}/logcat.txt")
    os.remove(f"{OUT}/full.log")
    log("--- crashes")
    log(adb("logcat -d -b crash").strip() or "none")
    log("--- app errors")
    log(sh("adb logcat -d | grep -E 'Grab|AndroidRuntime|yt-dlp|youtubedl|aria2' | grep -E ' [EF] ' | tail -40").strip() or "none")
    server.kill()


main()

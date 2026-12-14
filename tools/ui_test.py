"""Drives the app on an emulator. Writes screenshots and a report to results/."""
import os
import re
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


def make_site():
    os.makedirs(SITE, exist_ok=True)
    for name, colour in (("one", "0xE8765C"), ("two", "0x5C8FE8"), ("three", "0x6FBF73")):
        sh(f"ffmpeg -y -loglevel error -f lavfi -i color={colour}:s=900x900 -frames:v 1 {SITE}/{name}.jpg")
    sh(f"ffmpeg -y -loglevel error -f lavfi -i color=white:s=40x40 -frames:v 1 {SITE}/icon.png")
    sh(f"ffmpeg -y -loglevel error -f lavfi -i testsrc=s=640x360:d=3 -f lavfi -i sine=d=3 "
       f"-c:v libx264 -pix_fmt yuv420p -c:a aac -shortest {SITE}/clip.mp4")
    with open(f"{SITE}/page.html", "w") as page:
        page.write("""<!doctype html><meta name=viewport content="width=device-width">
<title>Test page</title><style>body{font-family:sans-serif;margin:16px}img,video{width:100%;margin:6px 0}
img.i{width:40px}</style><h2>Test page</h2><video src="clip.mp4" controls preload="metadata"></video>
<img src="one.jpg"><img src="two.jpg"><a href="three.jpg"><img src="two.jpg?thumb"></a><img class=i src="icon.png">
<img src="https://pagead2.googlesyndication.com/pagead/x.gif">
<script src="https://securepubads.g.doubleclick.net/tag/js/gpt.js"></script>""")


def main():
    make_site()
    server = subprocess.Popen([sys.executable, "-m", "http.server", "8000", "-d", SITE],
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    log(adb("install -g app/build/outputs/apk/debug/app-debug.apk", 600).strip())
    adb("logcat -c")
    adb(f"shell pm grant {APP} android.permission.POST_NOTIFICATIONS")

    adb(f"shell am start -W -n {APP}/.MainActivity")
    time.sleep(20)
    log(adb("shell dumpsys activity activities | grep -E 'mResumedActivity|topResumed'").strip())
    shot("1-start")
    alive("start page:")

    adb(f"shell am start -W -a android.intent.action.VIEW -d http://10.0.2.2:8000/page.html -n {APP}/.MainActivity")
    time.sleep(12)
    shot("2-page")

    tap("Download", wait=45)
    shot("3-picker")
    alive("picker:")
    tap("Select all")
    shot("4-selected")
    tap(r"Download \d+", wait=60)
    alive("after download:")

    tap("Downloads", wait=4)
    shot("5-downloads")
    log("--- Download/Grab")
    log(adb("shell ls -l /sdcard/Download/Grab"))
    tap("Back")
    tap("Menu")
    shot("6-menu")
    tap("Block ads", wait=8)
    shot("7-adblock-off")
    tap("Menu")
    tap("Block ads", wait=8)
    tap("Tabs")
    shot("8-tabs")
    tap("New tab", wait=4)
    tap("Home")
    shot("9-start")
    alive("end:")

    sh(f"adb logcat -d -v time > {OUT}/full.log")
    sh(f"grep -nE 'com.misbahkhan|AndroidRuntime|FATAL|DEBUG  |lowmemory|am_kill|Killing|ANR in' {OUT}/full.log | tail -150 > {OUT}/logcat.txt")
    os.remove(f"{OUT}/full.log")
    log("--- crashes")
    log(adb("logcat -d -b crash").strip() or "none")
    log("--- app errors")
    log(sh("adb logcat -d | grep -E 'Grab|AndroidRuntime|yt-dlp|youtubedl' | grep -E ' [EF] ' | tail -40").strip() or "none")
    server.kill()


main()

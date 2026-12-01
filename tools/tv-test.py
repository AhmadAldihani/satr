# سطر — end-to-end test on the Android emulator (run by CI). Talks to the app's web API through
# `adb forward`, checks the library, the encoding fix, the overlay (visible, centred, fully opaque),
# the built-in player, and saves screenshots. Usage: python3 tools/tv-test.py <label> <first-run 0/1>
import json, subprocess, sys, time, urllib.request, urllib.error, urllib.parse
from PIL import Image

LABEL, FIRST = sys.argv[1], sys.argv[2] == "1"
B = "http://127.0.0.1:8765"
fails = []

def sh(*a, check=False):
    r = subprocess.run(["adb", *a], capture_output=True, text=True)
    if check and r.returncode: raise SystemExit(f"adb {a} failed: {r.stderr}")
    return r.stdout

def call(path, body=None, raw=None, tok=None, expect=200):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(B + path, data=data, method="POST" if data is not None else "GET")
    if body is not None: req.add_header("Content-Type", "application/json")
    if tok: req.add_header("X-Token", tok)
    try:
        with urllib.request.urlopen(req, timeout=20) as r: code, txt = r.status, r.read().decode()
    except urllib.error.HTTPError as e: code, txt = e.code, e.read().decode()
    if code != expect: fails.append(f"{path} -> {code} (wanted {expect}): {txt[:200]}")
    try: return json.loads(txt)
    except Exception: return txt

def check(cond, what):
    print(("PASS " if cond else "FAIL ") + what, flush=True)
    if not cond: fails.append(what)

def shot(name):
    with open(name, "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    return Image.open(name).convert("RGB")

# wait for the web server
for _ in range(40):
    try:
        info = call("/api/info"); break
    except Exception: time.sleep(1)
check(isinstance(info, dict) and info.get("app") == "سطر", "web server answers /api/info")
pin = sh("shell", "run-as", "com.satr.tv", "cat", "files/pin.txt").strip()
call("/api/list", expect=401); check(True, "library is locked without pairing")
call("/api/pair", {"pin": "000000"}, expect=403)
tok = call("/api/pair", {"pin": pin})["token"]
check("سطر" in call("/"), "website page is served")
check("api(" in call("/common.js"), "website script is served")

srt = ("1\r\n00:00:01,000 --> 00:00:30,000\r\nمرحبا، هذي ترجمة سطر فوق تطبيق ثاني\r\n\r\n"
       "2\r\n00:00:31,000 --> 00:00:59,000\r\nThe second line, in English\r\nوسطر عربي تحته\r\n\r\n").encode("cp1256")
if FIRST:
    call("/api/mkdir", {"dir": "", "name": "أفلام أكشن"}, tok=tok)
    call("/api/mkdir", {"dir": "أفلام أكشن", "name": "الموسم الأول"}, tok=tok)
    r = call("/api/upload?dir=" + urllib.parse.quote("أفلام أكشن") + "&name=" + urllib.parse.quote("فلم تجربة.srt"), raw=srt, tok=tok)
    check(r.get("encoding") == "windows-1256" and r.get("cues") == 2, f"Windows-1256 file detected and converted ({r})")
    call("/api/upload?dir=&name=bad.srt", raw=b"not subtitles", tok=tok, expect=400)
    p = call("/api/rename", {"path": "أفلام أكشن/فلم تجربة.srt", "name": "فلم"}, tok=tok)["path"]
    p = call("/api/move", {"path": p, "to": "أفلام أكشن/الموسم الأول"}, tok=tok)["path"]
    check(p == "أفلام أكشن/الموسم الأول/فلم.srt", "rename + move")
    check(len(call("/api/search?q=" + urllib.parse.quote("فل"), tok=tok)["files"]) == 1, "search finds the file")
    lines = call("/api/file?path=" + urllib.parse.quote(p), tok=tok)["lines"]
    check(lines[0][2].startswith("مرحبا"), "Arabic text reads correctly after conversion")
PATH = "أفلام أكشن/الموسم الأول/فلم.srt"

# ----- overlay over another app -----
call("/api/style", {"color": "#FFE14A", "bg": "box", "bgOpacity": 1, "size": 6, "position": "bottom", "margin": 8}, tok=tok)
call("/api/cmd", {"cmd": "start", "path": PATH}, tok=tok)
call("/api/cmd", {"cmd": "seek", "t": 5000}, tok=tok)
# not the Settings app: Android hides other apps' layers over Settings screens on purpose
sh("shell", "input", "keyevent", "KEYCODE_HOME"); time.sleep(4)
st = call("/api/state", tok=tok)
check(st.get("text", "").startswith("مرحبا"), f"current line is right ({st.get('text')!r})")
check(st.get("sync", {}).get("granted") is True, "auto-sync permission is seen by the app")
img = shot(f"overlay-{LABEL}.png")
W, H = img.size
win = sh("shell", "dumpsys", "window", "windows")
block = win[win.find("SatrCaptions") - 200: win.find("SatrCaptions") + 1500] if "SatrCaptions" in win else ""
check("SatrCaptions" in win, "subtitle layer window exists")
print("---- layer window ----\n" + block[:1400] + "\n----")
print("screen size:", img.size)
from collections import Counter
print("bottom colours:", Counter(img.crop((0, int(H * 0.6), W, H)).resize((240, 60)).getdata()).most_common(8))
check("NOT_TOUCHABLE" not in block, "layer has no FLAG_NOT_TOUCHABLE (lesson 2)")
px = img.load()
ys, xs, exact = [], [], 0
for y in range(int(H * 0.45), H, 2):
    for x in range(0, W, 2):
        r, g, b = px[x, y]
        if r > 225 and 195 < g < 245 and b < 140:
            xs.append(x); ys.append(y)
            if abs(b - 74) < 14 and abs(g - 225) < 14: exact += 1
check(len(xs) > 300, f"yellow subtitle pixels visible on screen ({len(xs)})")
if xs:
    cx = sum(xs) / len(xs) / W
    check(0.38 < cx < 0.62, f"subtitles are centred, not pushed to an edge (lesson 3): centre at {cx:.2f}")
    check(max(ys) > H * 0.6, "subtitles sit near the bottom")
check(exact > 100, f"full colour, not washed out (lesson 2 opacity): {exact} exact pixels")
call("/api/cmd", {"cmd": "shift", "d": -500}, tok=tok)
check(call("/api/state", tok=tok)["offset"] == -500, "offset shift works")
call("/api/cmd", {"cmd": "offset", "v": 0}, tok=tok)
call("/api/cmd", {"cmd": "play"}, tok=tok); time.sleep(2)
t = call("/api/state", tok=tok)["time"]
check(6500 < t < 9000, f"clock runs after play ({t} ms)")
call("/api/cmd", {"cmd": "jump", "i": 1}, tok=tok)
check("English" in call("/api/state", tok=tok)["text"], "jump to line works")
call("/api/cmd", {"cmd": "pause"}, tok=tok)
call("/api/cmd", {"cmd": "seek", "t": 40000}, tok=tok)
st = call("/api/cmd", {"cmd": "synchere", "i": 1}, tok=tok)
check(st.get("offset") == 9000 and "English" in st.get("text", ""), f"'this line is being said now' fixes the offset ({st.get('offset')})")
check(isinstance(st.get("sync", {}).get("sessions"), list), "media sessions are reported to the remote page")
call("/api/cmd", {"cmd": "resetsync"}, tok=tok)
call("/api/cmd", {"cmd": "play"}, tok=tok)
call("/api/style", {"color": "#FFFFFF", "bg": "shadow", "bgOpacity": 0.65, "size": 5.2, "margin": 7}, tok=tok)
time.sleep(1); shot(f"overlay-real-style-{LABEL}.png")
call("/api/cmd", {"cmd": "stop"}, tok=tok); time.sleep(1)
check("SatrCaptions" not in sh("shell", "dumpsys", "window", "windows"), "layer removed after stop")

# ----- built-in player (video served from the CI machine) -----
call("/api/cmd", {"cmd": "start", "path": PATH}, tok=tok)
call("/api/cmd", {"cmd": "playUrl", "path": PATH, "url": "http://10.0.2.2:8000/test.mp4"}, tok=tok)
time.sleep(8)
st = call("/api/state", tok=tok)
check(st.get("mode") == "player" and st.get("time", 0) > 1500, f"built-in player plays and drives the subtitles ({st.get('mode')}, {st.get('time')})")
check(st.get("text", "").startswith("مرحبا"), "player shows the right line")
shot(f"player-{LABEL}.png")
call("/api/cmd", {"cmd": "stop"}, tok=tok); time.sleep(2)

# ----- TV screens -----
sh("shell", "am", "start", "-W", "-n", "com.satr.tv/.MainActivity"); time.sleep(3)
shot(f"home-{LABEL}.png")
sh("shell", "input", "keyevent", "DPAD_CENTER"); time.sleep(2)
shot(f"library-{LABEL}.png")
sh("shell", "input", "keyevent", "DPAD_CENTER"); time.sleep(2)
sh("shell", "input", "keyevent", "DPAD_CENTER"); time.sleep(2)
shot(f"library2-{LABEL}.png")
sh("shell", "input", "keyevent", "DPAD_CENTER"); time.sleep(2)
shot(f"choose-{LABEL}.png")
sh("shell", "input", "keyevent", "BACK"); sh("shell", "input", "keyevent", "BACK"); sh("shell", "input", "keyevent", "BACK")

crash = sh("logcat", "-d", "-b", "crash")
check("com.satr.tv" not in crash, "no crashes")
if "com.satr.tv" in crash: print(crash[-4000:])
print("\nRESULT:", "ALL PASSED" if not fails else "FAILED:\n - " + "\n - ".join(fails))
sys.exit(1 if fails else 0)

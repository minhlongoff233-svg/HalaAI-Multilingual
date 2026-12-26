#!/usr/bin/env python3
"""Kiểm tra tài nguyên Android không cần SDK: XML đúng cú pháp, mọi R.x.y / @x/y đều tồn tại,
manifest có quyền cần thiết, không bật cleartext ở bản release, tệp assets/content hợp lệ."""
import os, re, sys, json
import xml.etree.ElementTree as ET

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
APP = os.path.join(ROOT, "android", "app")
MAIN = os.path.join(APP, "src", "main")
RES_DIRS = [os.path.join(MAIN, "res"), os.path.join(APP, "src", "debug", "res")]
errors, warns = [], []

def err(m): errors.append(m)
def warn(m): warns.append(m)

# 1) XML hợp lệ
xml_files = []
for d in RES_DIRS + [MAIN]:
    for dp, _, fns in os.walk(d):
        for fn in fns:
            if fn.endswith(".xml"):
                xml_files.append(os.path.join(dp, fn))
xml_files = sorted(set(xml_files))
for p in xml_files:
    try:
        ET.parse(p)
    except ET.ParseError as e:
        err(f"XML lỗi cú pháp: {os.path.relpath(p, ROOT)}: {e}")

# 2) Tập tài nguyên có sẵn
have = {}  # type -> set(name)
def add(t, n): have.setdefault(t, set()).add(n.replace(".", "_"))
for rd in RES_DIRS:
    if not os.path.isdir(rd):
        continue
    for sub in os.listdir(rd):
        sp = os.path.join(rd, sub)
        if not os.path.isdir(sp):
            continue
        typ = sub.split("-")[0]
        for fn in os.listdir(sp):
            fp = os.path.join(sp, fn)
            if typ == "values":
                try:
                    root = ET.parse(fp).getroot()
                except Exception:
                    continue
                for el in root:
                    nm = el.attrib.get("name")
                    if not nm:
                        continue
                    tag = el.tag
                    if tag == "item":
                        tag = el.attrib.get("type", "item")
                    if tag == "string-array": tag = "array"
                    if tag == "integer-array": tag = "array"
                    add(tag, nm)
            else:
                add(typ, os.path.splitext(fn)[0])

# 3) R.x.y trong Kotlin
rx = re.compile(r"\bR\.(drawable|string|mipmap|xml|raw|color|style|dimen|array|plurals|integer|bool|font|layout|id)\.([A-Za-z0-9_]+)")
missing = set()
used = {}
for dp, _, fns in os.walk(os.path.join(MAIN, "java")):
    for fn in fns:
        if fn.endswith(".kt"):
            p = os.path.join(dp, fn)
            for i, line in enumerate(open(p, encoding="utf-8"), 1):
                for m in rx.finditer(line):
                    t, n = m.group(1), m.group(2)
                    used.setdefault((t, n), []).append(f"{os.path.relpath(p, ROOT)}:{i}")
for (t, n), where in sorted(used.items()):
    if n not in have.get(t, set()):
        err(f"R.{t}.{n} không tồn tại (dùng ở {where[0]})")

# 4) @type/name trong XML + manifest
ax = re.compile(r"@(drawable|string|mipmap|xml|raw|color|style|dimen|array|font|layout)/([A-Za-z0-9_.]+)")
for p in xml_files + [os.path.join(MAIN, "AndroidManifest.xml")]:
    txt = open(p, encoding="utf-8").read()
    for m in ax.finditer(txt):
        t, n = m.group(1), m.group(2).replace(".", "_")
        if n not in have.get(t, set()):
            err(f"@{t}/{m.group(2)} không tồn tại (trong {os.path.relpath(p, ROOT)})")

# 5) Manifest
man = open(os.path.join(MAIN, "AndroidManifest.xml"), encoding="utf-8").read()
for perm in ("INTERNET", "RECORD_AUDIO", "ACCESS_NETWORK_STATE"):
    if f"android.permission.{perm}" not in man:
        err(f"Manifest thiếu quyền {perm}")
if "usesCleartextTraffic=\"true\"" in man:
    err("Manifest chính bật usesCleartextTraffic=true (chỉ được bật ở bản debug)")
if "android.speech.RecognitionService" not in man:
    err("Manifest thiếu <queries> cho RecognitionService (Android 11+)")
if "TTS_SERVICE" not in man:
    err("Manifest thiếu <queries> cho TTS_SERVICE (Android 11+)")
nsc_main = os.path.join(MAIN, "res", "xml", "network_security_config.xml")
if os.path.exists(nsc_main):
    t = open(nsc_main, encoding="utf-8").read()
    if re.search(r'cleartextTrafficPermitted\s*=\s*"true"', t):
        err("network_security_config (main) cho phép cleartext")
else:
    warn("Không có network_security_config main")
nsc_dbg = os.path.join(APP, "src", "debug", "res", "xml", "network_security_config.xml")
if os.path.exists(nsc_dbg):
    t = open(nsc_dbg, encoding="utf-8").read()
    print("[info] debug network_security_config cho phép cleartext:", bool(re.search(r'cleartextTrafficPermitted\s*=\s*"true"', t)))

# 6) Sao lưu không chứa token/DataStore
for fn in ("backup_rules.xml", "data_extraction_rules.xml"):
    p = os.path.join(MAIN, "res", "xml", fn)
    if os.path.exists(p):
        t = open(p, encoding="utf-8").read()
        if "datastore" not in t.lower() and "sharedpref" not in t.lower():
            warn(f"{fn}: chưa thấy loại trừ datastore/sharedpref khỏi sao lưu")
        else:
            print(f"[info] {fn}: có quy tắc loại trừ dữ liệu cục bộ")

# 7) assets/content
cdir = os.path.join(MAIN, "assets", "content")
if os.path.isdir(cdir):
    fs = sorted(f for f in os.listdir(cdir) if f.endswith(".json"))
    print(f"[info] assets/content: {len(fs)} tệp .json: {' '.join(fs)}")
    for f in fs:
        try:
            json.load(open(os.path.join(cdir, f), encoding="utf-8"))
        except Exception as e:
            err(f"assets/content/{f} không phải JSON hợp lệ: {e}")
else:
    err("Thiếu thư mục assets/content")

print(f"[info] tài nguyên: " + ", ".join(f"{t}={len(s)}" for t, s in sorted(have.items())))
print(f"[info] số tham chiếu R.*: {len(used)}; XML đã kiểm: {len(xml_files)}")
for w in warns: print("CẢNH BÁO:", w)
for e in errors: print("LỖI:", e)
print(f"\nTổng: {len(errors)} lỗi, {len(warns)} cảnh báo")
sys.exit(1 if errors else 0)

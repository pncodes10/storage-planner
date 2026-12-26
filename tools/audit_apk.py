"""Independent audit of the built APK (does not trust any build tool).

Checks: v2 signature, manifest (package, SDKs, exact permission set, no INTERNET), zip alignment,
that the dex contains only our own classes, and every external API the code can call --
flagging network, deletion, process execution, dynamic code loading and reflection.
usage: audit_apk.py <apk> <compiled_classes_dir> [release|debug]
release (the default): the developer tools must be off in the APK; debug: they must be on.
"""
import sys, os, struct, zipfile, subprocess, re, json, logging
logging.disable(logging.CRITICAL)
from loguru import logger; logger.remove()
from androguard.core.apk import APK
from androguard.core.dex import DEX

apk_path, classes_dir = sys.argv[1:3]
kind = sys.argv[3] if len(sys.argv) > 3 else "release"
if kind not in ("release", "debug"): sys.exit("the third argument is release or debug, not " + kind)
report = {}; ok = True
def check(name, cond, detail=""):
    global ok
    report[name] = {"pass": bool(cond), "detail": detail}
    ok &= bool(cond)

# 1) signature (apksigtool = independent implementation)
v = subprocess.run(["apksigtool", "verify", apk_path], capture_output=True, text=True)
check("v2 signature verifies (apksigtool)", "v2 verified" in v.stdout + v.stderr, (v.stdout + v.stderr).strip().splitlines()[-1])

# 2) manifest
a = APK(apk_path)
perms = sorted(a.get_permissions())
expected = sorted(["android.permission.MANAGE_EXTERNAL_STORAGE", "android.permission.READ_EXTERNAL_STORAGE",
                   "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.PACKAGE_USAGE_STATS",
                   "android.permission.QUERY_ALL_PACKAGES",
                   # 1.2: background analysis (foreground service) + its notification
                   "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
                   "android.permission.POST_NOTIFICATIONS", "android.permission.WAKE_LOCK",
                   # background speed: asks the user to lift Android's battery limits for the analysis (system dialog)
                   "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                   "android.permission.ACCESS_MEDIA_LOCATION",
                   # 4.6: the daily notification's job is kept over a restart of the phone (JobInfo.setPersisted)
                   "android.permission.RECEIVE_BOOT_COMPLETED",
                   # 1.9: the update check and handing the downloaded update to Android's installer (Updater only; see below)
                   "android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"])
check("package / SDK", a.get_package() == "com.storageplanner" and a.get_min_sdk_version() == "26" and a.get_target_sdk_version() == "34",
      f"{a.get_package()} min {a.get_min_sdk_version()} target {a.get_target_sdk_version()} v{a.get_androidversion_name()}")
check("permissions exactly as declared", perms == expected, ", ".join(p.split(".")[-1] for p in perms))
# 1.9: INTERNET exists for one class only, checked against the dex below ("network code only in Updater")
ANDROID = "{http://schemas.android.com/apk/res/android}"
mx = a.get_android_manifest_xml()
app_el = mx.find("application")
def attr(el, name):
    v = el.get(ANDROID + name)
    return None if v is None else str(v)
comps = [(c.tag, attr(c, "name")) for c in app_el if isinstance(c.tag, str)]
acts = [c for c in app_el if c.tag in ("activity", "activity-alias")]
svcs = [c for c in app_el if c.tag == "service"]
launchers = [attr(c, "name") for c in acts
             if any(attr(x, "name") == "android.intent.action.MAIN" for f in c.findall("intent-filter") for x in f.findall("action"))
             and any(attr(x, "name") == "android.intent.category.LAUNCHER" for f in c.findall("intent-filter") for x in f.findall("category"))]
# 4.1: plus OAuthActivity, where the browser returns after "Sign in with Google" (Google Photos, optional): it takes only
# VIEW links of the app's own scheme (com.storageplanner:/oauth2redirect), shows nothing and hands the answer on
oauth = [c for c in acts if attr(c, "name") == "com.storageplanner.app.OAuthActivity"]
oauth_ok = len(oauth) == 1 and all(
    [attr(x, "name") for x in f.findall("action")] == ["android.intent.action.VIEW"]
    and all(attr(d, "scheme") == "com.storageplanner" and attr(d, "host") is None for d in f.findall("data")) and f.findall("data")
    for f in oauth[0].findall("intent-filter"))
check("one launcher activity, and the sign-in return (only the app's own com.storageplanner: links)",
      sorted(attr(c, "name") for c in acts) == ["com.storageplanner.app.MainActivity", "com.storageplanner.app.OAuthActivity"]
      and launchers == ["com.storageplanner.app.MainActivity"] and oauth_ok
      and sorted(a.get_activities()) == ["com.storageplanner.app.MainActivity", "com.storageplanner.app.OAuthActivity"],
      str(a.get_activities()))
# only the analysis (the compression tools have no service: nothing in the app runs them in the background)
# 4.1: and the Google Photos check (reads a Takeout export the user picked, or the photos picked in Google Photos)
# 4.6: and the daily notification's job: no foreground service, and only Android's job scheduler may start it. A receiver
# would crash a build whose base Context is wrapped for test mode (see App.java), so there is none.
JOB = "com.storageplanner.app.DailyJob"
SERVICES = ["com.storageplanner.app.AnalysisService", JOB, "com.storageplanner.app.GPhotosService"]
fgs = [attr(c, "foregroundServiceType") for c in svcs if attr(c, "name") != JOB]
jobs = [c for c in svcs if attr(c, "name") == JOB]
provs = [c for c in app_el if c.tag == "provider"]
check("only the analysis and Google Photos dataSync services and the daily job, not exported, no receivers",
      sorted(attr(c, "name") for c in svcs) == SERVICES
      and sorted(a.get_services()) == SERVICES
      and all(attr(c, "exported") in ("false", "0") for c in svcs)
      and not any(c.findall("intent-filter") for c in svcs)           # nothing else can address them implicitly
      and all(f is not None and f.lower() in ("datasync", "1", "0x1", "0x00000001") for f in fgs)
      and len(jobs) == 1 and attr(jobs[0], "permission") == "android.permission.BIND_JOB_SERVICE" and attr(jobs[0], "foregroundServiceType") is None
      and not a.get_receivers()
      and sorted(set(t for t, _ in comps)) == ["activity", "provider", "service"],
      f"services {[attr(c, 'name') for c in svcs]} exported={[attr(c, 'exported') for c in svcs]} "
      f"foregroundServiceType={fgs}; receivers {a.get_receivers()}")
# 1.3: one private, read-only file provider for "Open with" / "Share" (per-URI grants only)
check("exactly one private file provider (not exported, per-URI read grants, no permission-less paths)",
      [attr(c, "name") for c in provs] == ["com.storageplanner.app.FileAccessProvider"]
      and attr(provs[0], "authorities") == "com.storageplanner.files"
      and attr(provs[0], "exported") in ("false", "0")
      and attr(provs[0], "grantUriPermissions") in ("true", "1", "-1")
      and not provs[0].findall("intent-filter") and attr(provs[0], "readPermission") is None and attr(provs[0], "writePermission") is None,
      f"providers {[attr(c, 'name') for c in provs]} authority={attr(provs[0], 'authorities') if provs else None} "
      f"exported={attr(provs[0], 'exported') if provs else None} grantUriPermissions={attr(provs[0], 'grantUriPermissions') if provs else None}")

# 3) zip layout
with zipfile.ZipFile(apk_path) as z:
    names = sorted(z.namelist())
    raw = open(apk_path, "rb").read()
    arsc = z.getinfo("resources.arsc")
    off = arsc.header_offset + 30 + len(arsc.filename.encode()) + struct.unpack("<H", raw[arsc.header_offset + 28:arsc.header_offset + 30])[0]
# 1.6: the offline text reader's files, and nothing else, under assets/ocr/ (checked against the npm releases' hashes)
OCR_ASSETS = {"assets/ocr/ocr.html", "assets/ocr/tesseract.min.js", "assets/ocr/worker.min.js", "assets/ocr/tesseract-core-simd-lstm.wasm.js",
              "assets/ocr/tesseract-core-lstm.wasm.js", "assets/ocr/eng.traineddata", "assets/ocr/LICENSE-tesseract.js.md", "assets/ocr/LICENSE-tesseract.js-core"}
# 1.8: the face detector's weights (YuNet, converted by tools/facemodel/export_yunet.py) and its licence
FACE_ASSETS = {"assets/faces/yunet.bin", "assets/faces/LICENSE-yunet.txt"}
# 1.10: the scene network's weights (MobileNetV3-Small, written by tools/scenemodel/export_mnv3.py) and its licence
SCENE_ASSETS = {"assets/scene/scene.bin", "assets/scene/LICENSE-keras-applications.txt"}
# 1.11: Mirage (Algorithm Lab only): its licence, and the native bridge to the Cactus engine (64-bit ARM)
MIRAGE_ASSETS = {"assets/mirage/LICENSE-cactus.txt"}      # the 22 MB model itself is not packed: the app downloads it (MirageModel)
MIRAGE_GROUPS = {"assets/mirage/mirage_groups.tsv"}       # the word -> concept -> group table (tools/mirage-groups), plain text, checked against the repository's copy
NATIVE = {"lib/arm64-v8a/libmirage.so"}
# 4.5: the Open-source licences page (core/Licences): the app's own MIT licence (a copy of the root LICENSE), ZXing's licence and
# notice (copies of the files next to its source) and the WordNet licence. Checked against the repository below.
LICENCE_ASSETS = {"assets/licences/LICENSE-app.txt", "assets/licences/LICENSE-zxing.txt", "assets/licences/NOTICE-zxing.txt", "assets/licences/LICENSE-wordnet.txt"}
other = [n for n in names if n not in ("AndroidManifest.xml", "classes.dex", "resources.arsc")]
check("zip entries", set(names) >= {"AndroidManifest.xml", "classes.dex", "resources.arsc"}
      and all(n.startswith("res/") or n in OCR_ASSETS or n in FACE_ASSETS or n in SCENE_ASSETS or n in MIRAGE_ASSETS or n in MIRAGE_GROUPS or n in LICENCE_ASSETS or n in NATIVE for n in other)
      and OCR_ASSETS <= set(names) and FACE_ASSETS <= set(names) and SCENE_ASSETS <= set(names) and MIRAGE_ASSETS <= set(names) and MIRAGE_GROUPS <= set(names) and LICENCE_ASSETS <= set(names) and NATIVE <= set(names),
      ", ".join(n for n in names if not n.startswith("assets/")) + " + " + str(len([n for n in names if n.startswith("assets/ocr/")])) + " text-reader files + "
      + str(len([n for n in names if n.startswith("assets/faces/")])) + " face-detector files + "
      + str(len([n for n in names if n.startswith("assets/scene/")])) + " scene-network files + "
      + str(len([n for n in names if n.startswith("assets/mirage/")])) + " Mirage files + "
      + str(len([n for n in names if n.startswith("assets/licences/")])) + " licence files")
import hashlib
pinned = {}
pin_file = os.path.join(os.path.dirname(__file__), "ocr_assets.sha256")
for line in open(pin_file):
    h, n = line.split(); pinned["assets/ocr/" + n] = h
with zipfile.ZipFile(apk_path) as z:
    bad = [n for n in pinned if hashlib.sha256(z.read(n)).hexdigest() != pinned[n]]
check("text-reader files are the pinned, unmodified releases (tesseract.js 7.0.0, core 7.0.0, tessdata_fast eng)", not bad, "; ".join(bad))
fpinned = {}
for line in open(os.path.join(os.path.dirname(__file__), "face_assets.sha256")):
    h, n = line.split(); fpinned["assets/faces/" + n] = h
with zipfile.ZipFile(apk_path) as z:
    fbad = [n for n in fpinned if hashlib.sha256(z.read(n)).hexdigest() != fpinned[n]]
check("face-detector files are the pinned conversion of face_detection_yunet_2023mar.onnx", not fbad, "; ".join(fbad))
spinned = {}
for line in open(os.path.join(os.path.dirname(__file__), "scene_assets.sha256")):
    h, n = line.split(); spinned["assets/scene/" + n] = h
with zipfile.ZipFile(apk_path) as z:
    sbad = [n for n in spinned if hashlib.sha256(z.read(n)).hexdigest() != spinned[n]]
check("scene-network files are the pinned conversion of Keras's MobileNetV3Small ImageNet weights", not sbad, "; ".join(sbad))
mpinned = {}
for line in open(os.path.join(os.path.dirname(__file__), "mirage", "files.sha256")):
    h, n = line.split()
    if "assets/mirage/" + n in MIRAGE_ASSETS: mpinned["assets/mirage/" + n] = h
with zipfile.ZipFile(apk_path) as z:
    mbad = [n for n in MIRAGE_ASSETS if n not in mpinned or hashlib.sha256(z.read(n)).hexdigest() != mpinned[n]]
check("Mirage files are the pinned release (engine licence)", not mbad, "; ".join(mbad))
table_src = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "mirage", "mirage_groups.tsv")
with zipfile.ZipFile(apk_path) as z:
    gbad = [n for n in MIRAGE_GROUPS if hashlib.sha256(z.read(n)).hexdigest() != hashlib.sha256(open(table_src, "rb").read()).hexdigest()]
check("the Mirage groups table in the APK is the one in the repository (tools/mirage-groups)", not gbad, "; ".join(gbad))
# the licence page's texts in the APK are the repository's: the app's own licence is the root LICENSE, ZXing's are the ones beside its source
_root = os.path.join(os.path.dirname(__file__), "..")
_zx = os.path.join(_root, "app", "src", "main", "java", "com", "google", "zxing")
lic_src = {"assets/licences/LICENSE-app.txt": os.path.join(_root, "LICENSE"), "assets/licences/LICENSE-zxing.txt": os.path.join(_zx, "LICENSE"),
           "assets/licences/NOTICE-zxing.txt": os.path.join(_zx, "NOTICE"),
           "assets/licences/LICENSE-wordnet.txt": os.path.join(_root, "app", "src", "main", "assets", "licences", "LICENSE-wordnet.txt")}
with zipfile.ZipFile(apk_path) as z:
    lbad = [n for n, f in lic_src.items() if hashlib.sha256(z.read(n)).hexdigest() != hashlib.sha256(open(f, "rb").read()).hexdigest()]
check("the licence files in the APK are the repository's (root LICENSE, ZXing's LICENSE and NOTICE)", not lbad, "; ".join(lbad))
check("the Mirage model is not packed in the APK (the app downloads it once and keeps it across updates)",
      "assets/mirage/mirage.cact" not in names, "assets/mirage/mirage.cact is in the APK")
# the hash and revision the app downloads against must be the pinned ones
src = open(os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "java", "com", "storageplanner", "app", "MirageModel.java")).read()
model_pin = [h for h, n in (l.split() for l in open(os.path.join(os.path.dirname(__file__), "mirage", "files.sha256"))) if n == "mirage.cact"]
fetch_rev = re.search(r"MODEL_REV=(\w+)", open(os.path.join(os.path.dirname(__file__), "mirage", "fetch.sh")).read())
check("the app downloads the pinned Mirage model (hash and revision in MirageModel.java match tools/mirage)",
      model_pin and ('MODEL_SHA256 = "' + model_pin[0] + '"') in src and fetch_rev and ('MODEL_REV = "' + fetch_rev.group(1) + '"') in src, "")

# The native bridge: what it can call is fixed by its dynamic imports (the engine is linked in statically). It must
# import nothing that reaches the network, removes or renames files, starts processes or loads more code, and export
# only the bridge's three Java methods.
import tempfile
NATIVE_FORBIDDEN = {"socket", "connect", "bind", "listen", "accept", "accept4", "sendto", "sendmsg", "recvfrom", "recvmsg",
                    "getaddrinfo", "gethostbyname", "gethostbyname_r", "remove", "unlink", "unlinkat", "rename", "renameat",
                    "renameat2", "rmdir", "truncate", "execve", "execv", "execvp", "execl", "execlp", "execle", "fork", "vfork",
                    "posix_spawn", "posix_spawnp", "system", "popen", "dlopen", "dlsym", "android_dlopen_ext", "ptrace"}
with zipfile.ZipFile(apk_path) as z, tempfile.TemporaryDirectory() as td:
    so = os.path.join(td, "libmirage.so")
    open(so, "wb").write(z.read("lib/arm64-v8a/libmirage.so"))
    syms = subprocess.run(["readelf", "--dyn-syms", "-W", so], capture_output=True, text=True).stdout
    dyn = subprocess.run(["readelf", "-d", "-W", so], capture_output=True, text=True).stdout
    hdr = subprocess.run(["readelf", "-h", "-W", so], capture_output=True, text=True).stdout
imports, exports = set(), set()
for l in syms.splitlines():
    f = l.split()
    if len(f) >= 8 and f[0].endswith(":") and f[3] in ("FUNC", "OBJECT", "NOTYPE", "IFUNC"):
        name = f[7].split("@")[0]
        (imports if f[6] == "UND" else exports).add(name)
needed = sorted(re.findall(r"\(NEEDED\)\s+Shared library: \[([^\]]+)\]", dyn))
bad_imports = sorted(imports & NATIVE_FORBIDDEN)
check("native bridge: 64-bit ARM, only libc/libm/libdl, no network / file removal / processes / code loading",
      "AArch64" in hdr and set(needed) <= {"libc.so", "libm.so", "libdl.so"} and not bad_imports and len(imports) > 0,
      f"needs {needed}; {len(imports)} imports; forbidden: {bad_imports}; file calls: {sorted(i for i in imports if i in ('fopen', 'fwrite', 'open', 'openat', 'mmap'))}")
check("native bridge exports only MirageEngine's methods",
      exports and all(e.startswith("Java_com_storageplanner_app_MirageEngine_") for e in exports), ", ".join(sorted(exports)))
check("resources.arsc stored + 4-byte aligned", arsc.compress_type == zipfile.ZIP_STORED and off % 4 == 0, f"offset {off}")

# 4) dex: classes and every external reference
d = DEX(zipfile.ZipFile(apk_path).read("classes.dex"))
dex_classes = sorted(c.get_name()[1:-1].replace("/", ".") for c in d.get_classes())
compiled = sorted(os.path.relpath(os.path.join(r, f), classes_dir)[:-6].replace("/", ".")
                  for r, _, fs in os.walk(classes_dir) for f in fs if f.endswith(".class"))
extra = [c for c in dex_classes if c not in compiled]
check("dex contains exactly the compiled classes", not extra and set(compiled) <= set(dex_classes),
      f"{len(dex_classes)} classes; extra: {extra}")

# 4.6: the developer tools are switched by one constant, BuildConfig.DEV_TOOLS: false in every published APK. Read from the
# dex itself, so a build made with the wrong setting cannot be published as a release.
flag = [f for c in d.get_classes() if c.get_name() == "Lcom/storageplanner/BuildConfig;" for f in c.get_fields() if f.get_name() == "DEV_TOOLS"]
init = flag[0].get_init_value() if len(flag) == 1 else None
dev_on = bool(init.get_value()) if init is not None else False       # a static that starts as false may be left out of the dex
check("developer tools " + ("on (debug build)" if kind == "debug" else "off (release build)"), len(flag) == 1 and dev_on == (kind == "debug"),
      f"BuildConfig.DEV_TOOLS = {dev_on}")

refs = set()
callers = {}                    # external reference -> classes that call it
for c in d.get_classes():
    for m in c.get_methods():
        code = m.get_code()
        if not code: continue
        for ins in code.get_bc().get_instructions():
            if ins.get_name().startswith("invoke"):
                s = ins.get_output().split(",")[-1].strip()
                refs.add(s)
                callers.setdefault(s, set()).add(c.get_name().split("$")[0].rstrip(";") + ";")
# 4.6: a release build never lets the trained model add a delete: its limits are the constant ModelLimits.ALL, and no other
# class makes any (Dev.limits reads settings only in a debug build; with DEV_TOOLS false that code is not compiled in).
made = {c for s, who in callers.items() if s.startswith("Lcom/storageplanner/core/ModelLimits;-><init>") for c in who}
check("the trained model's limits " + ("can be set (debug build)" if kind == "debug" else "are the fixed ones (release build)"),
      made == ({"Lcom/storageplanner/core/ModelLimits;", "Lcom/storageplanner/app/Dev;"} if kind == "debug" else {"Lcom/storageplanner/core/ModelLimits;"}), str(sorted(made)))
ext = sorted(r for r in refs if not r.startswith("Lcom/storageplanner/"))
BAD = {
    "network": r"Ljava/net/|Ljavax/net/|okhttp|HttpURLConnection|Landroid/net/http|Landroid/net/wifi|WebView;->loadUrl\(Ljava/lang/String;Ljava/util/Map|WebView;->postUrl|WebView;->loadDataWithBaseURL",
    "deletes / renames files": r"Ljava/io/File;->delete\(|DocumentsContract;->deleteDocument|MediaStore.*->delete|->deleteOnExit|->renameTo|Ljava/nio/file/Files;->(delete|move)|ContentResolver;->delete|PackageInstaller|->uninstall",
    "runs processes": r"Ljava/lang/Runtime;->exec|ProcessBuilder",
    "loads code / reflection": r"DexClassLoader|PathClassLoader|InMemoryDexClassLoader|Ljava/lang/Class;->forName|Ljava/lang/reflect/Method;->invoke|System;->load",
}
# 1.6: the only WebView is the text reader; it may load exactly one address (the bundled page) and must answer
# every request itself (shouldInterceptRequest), so nothing is fetched from anywhere else
loads = sorted(set(r for r in ext if "WebView;->loadUrl" in r))
check("WebView only loads the bundled text-reader page", loads == ["Landroid/webkit/WebView;->loadUrl(Ljava/lang/String;)V"], "; ".join(loads))
web_users = sorted(set(c.get_name() for c in d.get_classes() for m in c.get_methods() if m.get_code()
                       for ins in m.get_code().get_bc().get_instructions() if ins.get_name().startswith("invoke") and "Landroid/webkit/WebView;" in ins.get_output()
                       and "getCurrentWebViewPackage" not in ins.get_output()))   # reading the WebView version for the Lab log is allowed
check("WebView used only by OcrEngine", all(n.startswith("Lcom/storageplanner/app/OcrEngine") for n in web_users), ", ".join(web_users))
# The compression tools (com.storageplanner.tools) are the only code that removes or renames files: ImageCompressor
# VideoCompressor, ZipCompressor and MotionPhoto delete their own work files (and the video tool its sample encodes) and rename a
# checked copy or archive into place. Today only the Algorithm Lab, the Video Lab, the Zip Lab and the Motion Photo Lab call them, writing test copies to
# Download/StoragePlanner/compressed. Originals are never deleted. Anywhere else is a failure.
COMPRESSORS = {"Lcom/storageplanner/tools/ImageCompressor;", "Lcom/storageplanner/tools/VideoCompressor;",
               "Lcom/storageplanner/tools/ZipCompressor;", "Lcom/storageplanner/tools/MotionPhoto;",
               # 2.6: scanned PDFs saved again with smaller page pictures; removes only its own work file, renames the checked copy in
               "Lcom/storageplanner/tools/PdfShrinker;"}
# 4.6: what a smaller copy left behind when the app was closed while it was made; works the names out itself and is called
# from the clean-up only (checked below)
LEFTOVERS = {"Lcom/storageplanner/tools/Leftovers;"}
# 1.9: the Updater (update check + download) is the only network code, and it manages its own downloaded file
# (removes old ones, renames the checked download into place) in the app's private cache.
# 1.12: MirageModel is the second and last: one GET of the pinned Mirage model, hash-checked, kept in the app's private files folder.
UPDATER = {"Lcom/storageplanner/app/Updater;", "Lcom/storageplanner/app/MirageModel;"}
ALLOWED = {"deletes / renames files": {
    "Ljava/io/File;->delete()Z": COMPRESSORS | UPDATER | LEFTOVERS,
    "Ljava/io/File;->renameTo(Ljava/io/File;)Z": COMPRESSORS | UPDATER,
}, "loads code / reflection": {
    # 1.11: the Mirage bridge (lib/arm64-v8a/libmirage.so, checked above), loaded by name from the APK only
    "Ljava/lang/System;->loadLibrary(Ljava/lang/String;)V": {"Lcom/storageplanner/app/MirageEngine;"},
}}
# 4.1: GoogleAccount, the optional Google sign-in (Google Photos screen): talks only to Google (the addresses are checked
# below), only after the user signs in; a local 127.0.0.1 listener receives the sign-in answer for Desktop-type clients.
# 4.6: test mode's "Clear test data" empties its own app-private folder; the code is compiled into the debug build only
if kind == "debug": ALLOWED["deletes / renames files"]["Ljava/io/File;->delete()Z"] |= {"Lcom/storageplanner/app/TestMode;"}
GOOGLE = {"Lcom/storageplanner/app/GoogleAccount;"}
ALLOWED_ANY = {"network": UPDATER | GOOGLE}        # any matching reference, from these classes only
EXCEPT = {"deletes / renames files": " (except image compression and the Updater's and Mirage model's own downloads)", "loads code / reflection": " (except the Mirage bridge library)", "network": " (except the Updater, the Mirage model download and the optional Google sign-in)"}
for k, pat in BAD.items():
    allowed = ALLOWED.get(k, {})
    anyok = ALLOWED_ANY.get(k, set())
    hits = [r for r in ext if re.search(pat, r)
            and not (r in allowed and callers.get(r, set()) <= allowed[r])
            and not (anyok and callers.get(r, set()) <= anyok)]
    check(f"no code that {k}" + EXCEPT.get(k, ""), not hits,
          "; ".join(r + " from " + ", ".join(sorted(callers.get(r, ()))) for r in hits[:5]))
net_users = sorted(set(c for r in ext if re.search(BAD["network"], r) for c in callers.get(r, ())))
check("network code exists only in Updater (the update check), MirageModel (the model download) and GoogleAccount (optional Google sign-in)",
      set(net_users) <= UPDATER | GOOGLE and net_users, ", ".join(net_users))
# the Updater may only talk to this project's GitHub releases, and MirageModel only to the pinned Mirage file (the strings are in the dex)
dex_bytes = zipfile.ZipFile(apk_path).read("classes.dex")
urls = sorted(set(m.decode() for m in re.findall(rb"https?://[A-Za-z0-9._~:/?#@!$&'()*+,;=%-]+", dex_bytes)))
mine = [u for u in urls if u.startswith("https://api.github.com/repos/pncodes10/storage-planner/") or u.startswith("https://github.com/pncodes10/storage-planner/")
        or u.startswith("https://huggingface.co/Cactus-Compute/mirage/resolve/")
        # 4.1: Google sign-in, Drive's storage figures and the Photos Picker (GoogleAccount); scope names are addresses too
        or re.match(r"https://(accounts\.google\.com/o/oauth2/v2/auth|oauth2\.googleapis\.com/(token|revoke)|www\.googleapis\.com/(drive/v3/about|auth/)|photospicker\.googleapis\.com/v1/)", u)]
others = [u for u in urls if u not in mine and not re.match(r"https?://(schemas\.android\.com|www\.w3\.org|localhost|appassets|127\.0\.0\.1)", u)]
report["web addresses in the code"] = {"pass": True, "detail": "; ".join(mine) + (" | other (not fetched by the app): " + "; ".join(others[:8]) if others else "")}
# 2.2 (owner's approval): Clean up moves files to Android's Recycle bin, so createTrashRequest is allowed, from TrashAction
# only (Android shows its own confirmation; files can be restored for 30 days). Delete and write requests stay forbidden.
TRASHERS = {"Lcom/storageplanner/app/TrashAction;"}
trash = sorted(r for r in ext if re.search(r"MediaStore;->create(Trash|Delete|Write)Request", r)
               and not ("createTrashRequest" in r and callers.get(r, set()) <= TRASHERS))
check("no MediaStore delete / write requests, and trash requests only from TrashAction (Recycle bin, restorable)", not trash,
      "; ".join(r + " from " + ", ".join(sorted(callers.get(r, ()))) for r in trash))
# 2.2.1: files that are not photos, videos, music or downloads have no Android trash request: TrashAction marks them
# trashed in the media index (IS_TRASHED, same Recycle bin, 30 days) after the user confirms, and puts files back. No other
# code may change the media index.
idx = sorted(r for r in ext if re.search(r"ContentResolver;->(update|bulkInsert|applyBatch)\(", r) and not callers.get(r, set()) <= TRASHERS)
check("the media index is changed only by TrashAction (Recycle bin and put back)", not idx,
      "; ".join(r + " from " + ", ".join(sorted(callers.get(r, ()))) for r in idx))
# 4.6: every way to the bin goes through the one question on the clean-up screen, also from a notification
starts = set().union(*[callers[r] for r in refs if r.startswith("Lcom/storageplanner/app/TrashAction;->start(")] or [set()])
yes = set().union(*[callers[r] for r in refs if r.startswith("Lcom/storageplanner/app/CleanupRun;->yes(")] or [set()])
check("files go to the bin only from CleanupRun, after a yes on the clean-up screen",
      starts == {"Lcom/storageplanner/app/CleanupRun;"} and yes == {"Lcom/storageplanner/app/CleaningScreen;"}, f"start from {sorted(starts)}, yes from {sorted(yes)}")
left = set().union(*[callers[r] for r in refs if r.startswith("Lcom/storageplanner/tools/Leftovers;->")] or [set()]) - LEFTOVERS
left = {re.sub(r"\$[^;]*;$", ";", x) for x in left}
check("leftovers of a copy are removed only by CleanupRun", left == {"Lcom/storageplanner/app/CleanupRun;"}, str(sorted(left)))
# 4.6: only test mode ends the app (its restart, and the button that ends it in the middle of a clean-up): not in a release build
ends = {r: {re.sub(r"\$[^;]*;$", ";", x) for x in callers[r]} for r in ext if re.search(r"Ljava/lang/Runtime;->(exit|halt)\(|Ljava/lang/System;->exit\(|Landroid/os/Process;->(killProcess|sendSignal)\(", r)}
check("nothing ends the app" + (" but test mode" if kind == "debug" else ""), not ends if kind != "debug" else all(v == {"Lcom/storageplanner/app/TestMode;"} for v in ends.values()), str(ends))
sched = {r: callers[r] for r in ext if "JobScheduler;->schedule(" in r or "JobScheduler;->enqueue(" in r or "AlarmManager;->set" in r}
check("only DailyJob sets a job, and nothing sets an alarm", all(v == {"Lcom/storageplanner/app/DailyJob;"} for v in sched.values()) and len(sched) == 1, str(sched))
writes = [r for r in ext if re.search(r"FileOutputStream;-><init>|RandomAccessFile;-><init>", r)]
report["file writes (expected: report export, compressed copies)"] = {"pass": True, "detail": "; ".join(writes)}
report["external API calls"] = {"pass": True, "detail": f"{len(ext)} distinct"}
json.dump({"ok": ok, "checks": report, "external_api": ext}, open(os.path.splitext(apk_path)[0] + ".audit.json", "w"), indent=1)
for k, v in report.items(): print(("PASS " if v["pass"] else "FAIL ") + k + (": " + v["detail"] if v["detail"] else ""))
print("AUDIT", "OK" if ok else "FAILED")
sys.exit(0 if ok else 1)

#!/usr/bin/env python3
"""Source-level checks for the independent Sensitivity module and retired Drag removal."""
from pathlib import Path
import re, sys
root = Path(__file__).resolve().parent
src = root / "app/src/main/java/com/gamespace/app"
cpp = root / "app/src/main/cpp/sensitivity_engine.cpp"
ui = (src / "FloatingControlBubble.kt").read_text()
service = (src / "OverlayService.kt").read_text()
client = (src / "SensitivityShizukuClient.kt").read_text()
main = (src / "SensitivityShellMain.kt").read_text()
engine = cpp.read_text()
settings = (src / "SensitivitySettings.kt").read_text()
build = (root / "app/build.gradle.kts").read_text()
checks=[]
legacy_drag_pattern = re.compile(r"Drag(Runtime|Mapping|Studio|Shizuku|Bubble|Editor|Settings|Input|Shell)|ACTION_SET_DRAG_ENABLED|TouchscreenInputMonitor")
legacy_drag_files = sorted(src.glob("Drag*.kt"))
legacy_drag_hits = []
for active_file in sorted(src.glob("*.kt")):
    contents = active_file.read_text()
    for match in legacy_drag_pattern.finditer(contents):
        legacy_drag_hits.append((active_file.name, match.group(0)))
def check(name, ok):
    checks.append((name, bool(ok)))

check("Legacy Drag source files are removed", not legacy_drag_files)
check("Legacy Drag implementation references are absent from active Kotlin", not legacy_drag_hits)
check("Floating Panel exposes Sensitivity in Advanced Tools", '"Sensitivity"' in ui and 'renderSensitivityPanel()' in ui)
check("Sensitivity is a simple Quick Toggle", 'addToggle(content, "Sensitivity"' in ui)
check("X/Y sliders use 0.50-5.00 in 0.01 steps", 'max = 450' in ui and '.5f + progress / 100f' in ui)
check("Acceleration option and help text exist", 'Touch Acceleration' in ui and 'Geser cepat = gerak lebih jauh' in ui)
check("Left/All/Right/Focus area modes exist", all(f'"{m}"' in ui for m in ["left", "all", "right", "focus"]))
check("Focus center and radius controls exist", all(x in ui for x in ["focusCx", "focusCy", "focusRadius"]))
check("Full-screen draggable and pinch-resizable focus editor exists", (src/"SensitivityFocusOverlay.kt").exists() and "OPEN FULLSCREEN FOCUS EDITOR" in ui)
check("Save and Cancel controls exist", '"SIMPAN"' in ui and '"BATAL"' in ui)
check("Sensitivity preferences are clamped and serialized", 'coerceIn(0.5f, 5f)' in settings and 'fun toJson()' in settings)
check("OverlayService applies settings through a dedicated executor", 'SensitivityControl' in service and 'SensitivityShizukuClient.apply' in service)
check("Shizuku launch uses newProcess Reflection", 'getDeclaredMethod("newProcess"' in client and 'app_process' in client)
check("No UserService or AIDL implementation/reference remains in active Kotlin", not re.search(r"UserService|IUserService|bindUserService|UserServiceArgs|IEngineService", "\n".join(p.read_text() for p in src.glob("*.kt"))))
check("RPC uses tokenized LocalSocket and verifies app peer UID", "LocalServerSocket" in main and "MessageDigest.isEqual" in main and "peerCredentials.uid" in main and "LocalSocketAddress.Namespace.ABSTRACT" in client)
check("Client verifies Shizuku shell UID 2000", "remoteUid != 2000" in client)
check("Shell process validates native library path", 'canonicalFile' in main and 'com.gamespace.app' in main and 'System.load(libraryPath)' in main)
check("Shell RPC writes config atomically and limits it to 4 KB", '4096' in main and 'renameTo' in main)
check("Pinned Android NDK and CI install NDK/CMake", "ndkVersion = \"26.1.10909125\"" in build and "ndk;26.1.10909125" in (root/".github/workflows/build-apk.yml").read_text() and "cmake;3.22.1" in (root/".github/workflows/build-apk.yml").read_text())
check("Native engine is configured as C++17 NDK library", 'externalNativeBuild' in build and 'CMakeLists.txt' in build and 'cxx_std_17' in (root/'app/src/main/cpp/CMakeLists.txt').read_text())
check("Native engine maps focus and left/right zones across display rotation", "rotation" in engine and "case 1" in engine and "case 2" in engine and "case 3" in engine)
check("Native engine selects direct multitouch devices", 'ABS_MT_POSITION_X' in engine and 'ABS_MT_POSITION_Y' in engine and 'INPUT_PROP_DIRECT' in engine)
check("Virtual uinput device is created before source grab", engine.index('createVirtual(src') < engine.index('ioctl(src,EVIOCGRAB,1)'))
check("Failure to create uinput occurs before source grab", 'if(virt<0)' in engine and engine.index('if(virt<0)') < engine.index('ioctl(src,EVIOCGRAB,1)'))
check("Original input is ungrabbed and virtual device destroyed on exit", 'ioctl(src,EVIOCGRAB,0)' in engine and 'UI_DEV_DESTROY' in engine)
check("Native event hot path uses fixed buffers rather than per-packet vectors", "std::array<input_event,512>" in engine and "std::vector" not in engine)
check("Native engine handles per-slot state and packet SYN_REPORT", 'std::array<Slot,16>' in engine and 'SYN_REPORT' in engine)
check("Touchdown captures settings per finger", 'slots[scanSlot].config=cfg' in engine and 'slots[i].config' in engine)
check("Area and acceleration transformations are implemented", 'inArea(' in engine and 'std::hypot' in engine and 'accel' in engine)
check("Config reload uses inotify with 500ms polling fallback", 'inotify_add_watch' in engine and '500000' in engine)
check("Malformed or oversized config does not replace last valid config", 's.size()>4096' in engine and 'if(loadConfig(configPath.c_str(),fresh))cfg=fresh' in engine)
check("Macro sources remain present and untouched by Sensitivity wiring", (src/'MacroShizukuClient.kt').exists() and (src/'MacroShellMain.kt').exists())

failed=0
for i,(name,ok) in enumerate(checks,1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks)} {name}")
    failed += not ok
print(f"RESULT: {len(checks)-failed}/{len(checks)} checks passed")
if legacy_drag_files:
    for path in legacy_drag_files:
        print(f"DETAIL legacy Drag source remains: {path.relative_to(root)}")
if legacy_drag_hits:
    for filename, token in legacy_drag_hits:
        print(f"DETAIL legacy Drag reference remains: {filename}: {token}")
sys.exit(1 if failed else 0)

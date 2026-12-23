#!/usr/bin/env python3
"""
Safe Repo-Wide Rebrand Script: Sonify -> OmniBeat ("Every Sound. One Place." / "כל צליל. מקום אחד.")
Run from the root of your Android project:
    python3 rebrand_repo_to_omnibeat.py

What it safely updates:
  - User-visible "Sonify" text inside Kotlin string literals & XML resources (strings.xml, widget labels, etc.)
  - Preserves package name (`com.sonify.app`), Kotlin class/object/function identifiers,
    SharedPreferences keys (`sonify_prefs`, `sonify_*`), cache directories, and `sonify://` deep links
    so existing user data & Android APK updates stay 100% intact with zero compilation errors!
"""
import os, re

ROOT = "app/src/main"

# Strings that MUST NOT be altered (storage keys, URLs/schemes, internal technical IDs)
PROTECTED_SUBSTRINGS = (
    "sonify_prefs", "sonify_", "sonify://", "sonify:", "sonify.link",
    "com.sonify", "formatSonify", "SonifyShareLinks", "SonifyNotifications",
)

def replace_in_kt_string_literal(m: re.Match) -> str:
    full = m.group(0)
    inner = m.group(1)
    if "sonify" not in inner.lower():
        return full
    # Skip pure storage/pref/cache keys or URL schemes
    low = inner.lower()
    if any(p in low for p in ("sonify_prefs", "sonify_home_cache", "sonify_comedy", "sonify_memes", "sonify_played", "sonify_saved", "sonify_")):
        return full
    if low.startswith(("sonify://", "sonify:", "https://sonify", "http://sonify")):
        return full
    if "${" in inner and "Sonify" in inner and not any(tok in inner for tok in ("via Sonify", "• Sonify", "Sonify ", "ב-Sonify", "את Sonify", "של Sonify", "ל-Sonify")):
        # Avoid touching interpolation expressions like "${formatSonifyTimestamp(pos)}"
        pass
    # Replace visible brand text outside ${...} expressions
    parts = re.split(r"(\$\{[^}]*\})", inner)
    for idx in range(0, len(parts), 2):
        seg = parts[idx]
        if any(p in seg.lower() for p in ("sonify://", "sonify:", "sonify.link", "com.sonify")):
            continue
        seg = seg.replace("SONIFY", "OMNIBEAT")
        seg = seg.replace("SonifyAndroidApp", "OmniBeatAndroidApp")
        seg = seg.replace("Sonify", "OmniBeat")
        parts[idx] = seg
    return '"' + "".join(parts) + '"'

changed_files = []
for dirpath, _, filenames in os.walk(ROOT):
    for fn in sorted(filenames):
        path = os.path.join(dirpath, fn)
        if fn.endswith(".kt"):
            src = open(path, encoding="utf-8").read()
            new = re.sub(r'"((?:\\.|[^"\\])*)"', replace_in_kt_string_literal, src)
            if new != src:
                open(path, "w", encoding="utf-8").write(new)
                changed_files.append(path)
        elif fn.endswith(".xml") and fn != "AndroidManifest.xml":
            src = open(path, encoding="utf-8").read()
            new = src.replace(">Sonify<", ">OmniBeat<").replace("Sonify ", "OmniBeat ").replace(" Sonify", " OmniBeat")
            if new != src:
                open(path, "w", encoding="utf-8").write(new)
                changed_files.append(path)

print(f"Updated {len(changed_files)} files to OmniBeat:")
for p in changed_files:
    print("  -", p)

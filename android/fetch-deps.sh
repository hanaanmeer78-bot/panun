#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPS_DIR="${SCRIPT_DIR}/deps"
mkdir -p "${DEPS_DIR}/raw" "${DEPS_DIR}/jars" "${DEPS_DIR}/res" "${DEPS_DIR}/manifests"

python3 - "${DEPS_DIR}" <<'PY'
import os, sys, zipfile, shutil, urllib.request, xml.etree.ElementTree as ET

deps_dir = sys.argv[1]
raw_dir = os.path.join(deps_dir, "raw")
jars_dir = os.path.join(deps_dir, "jars")
res_dir = os.path.join(deps_dir, "res")
man_dir = os.path.join(deps_dir, "manifests")

BASE = "https://dl.google.com/dl/android/maven2"

def parse_ver(v):
    parts = []
    for p in v.replace("-", ".").split("."):
        parts.append((0, int(p)) if p.isdigit() else (1, p))
    return tuple(parts)

selected = {}  # (g, a) -> (ver, pkg)

def resolve(g, a, v):
    v_clean = v.strip("[]()")
    if "," in v_clean:
        v_clean = v_clean.split(",")[0].strip()
    key = (g, a)
    if key in selected:
        cur_v, _ = selected[key]
        if parse_ver(v_clean) <= parse_ver(cur_v):
            return
    pom_url = f"{BASE}/{g.replace('.', '/')}/{a}/{v_clean}/{a}-{v_clean}.pom"
    data = urllib.request.urlopen(pom_url, timeout=20).read()
    root = ET.fromstring(data)
    ns = {"m": "http://maven.apache.org/POM/4.0.0"}
    pkg = root.findtext("m:packaging", "jar", ns)
    selected[key] = (v_clean, pkg)
    for d in root.findall(".//m:dependencies/m:dependency", ns):
        scope = d.findtext("m:scope", "compile", ns)
        if scope in ("test", "provided"):
            continue
        dg = d.findtext("m:groupId", "", ns)
        da = d.findtext("m:artifactId", "", ns)
        dv = d.findtext("m:version", "", ns)
        if dg and da and dv:
            resolve(dg, da, dv)

# Minimal native Google Sign-In stack (zero Kotlin, zero Maven Central)
resolve("com.google.android.gms", "play-services-auth", "20.7.0")
# Also explicitly include latest basement/tasks matching auth 20.7.0
resolve("com.google.android.gms", "play-services-basement", "18.2.0")
resolve("com.google.android.gms", "play-services-base", "18.0.1")
resolve("com.google.android.gms", "play-services-tasks", "18.0.1")
resolve("androidx.swiperefreshlayout", "swiperefreshlayout", "1.0.0")

# Clean extracted dirs
for d in (jars_dir, res_dir, man_dir):
    shutil.rmtree(d, ignore_errors=True)
    os.makedirs(d, exist_ok=True)

print(f"Fetching {len(selected)} artifacts from Google Maven...")
for (g, a), (v, pkg) in sorted(selected.items()):
    ext = "aar" if pkg == "aar" else "jar"
    fname = f"{a}-{v}.{ext}"
    out_path = os.path.join(raw_dir, fname)
    if not os.path.exists(out_path):
        url = f"{BASE}/{g.replace('.', '/')}/{a}/{v}/{fname}"
        urllib.request.urlretrieve(url, out_path)
    tag = f"{g}.{a}-{v}".replace(":", "_")
    if ext == "jar":
        shutil.copyfile(out_path, os.path.join(jars_dir, f"{tag}.jar"))
    else:
        with zipfile.ZipFile(out_path, "r") as zf:
            names = zf.namelist()
            if "classes.jar" in names:
                with open(os.path.join(jars_dir, f"{tag}.jar"), "wb") as f:
                    f.write(zf.read("classes.jar"))
            for n in names:
                if n.startswith("libs/") and n.endswith(".jar"):
                    with open(os.path.join(jars_dir, f"{tag}_{os.path.basename(n)}"), "wb") as f:
                        f.write(zf.read(n))
            if "AndroidManifest.xml" in names:
                with open(os.path.join(man_dir, f"{tag}.xml"), "wb") as f:
                    f.write(zf.read("AndroidManifest.xml"))
            # Extract resources (skip empty res/)
            res_entries = [n for n in names if n.startswith("res/") and not n.endswith("/")]
            if res_entries:
                pkg_res = os.path.join(res_dir, tag)
                os.makedirs(pkg_res, exist_ok=True)
                for n in res_entries:
                    rel = n[len("res/"):]
                    dest = os.path.join(pkg_res, rel)
                    os.makedirs(os.path.dirname(dest), exist_ok=True)
                    with open(dest, "wb") as f:
                        f.write(zf.read(n))

print("Done! Extracted JARs:", len(os.listdir(jars_dir)), "Res packs:", len(os.listdir(res_dir)))
PY

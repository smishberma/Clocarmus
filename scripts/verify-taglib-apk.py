#!/usr/bin/env python3
"""Verify the default TagLib reader in the manifest and packaged DEX.

Uses SDK build-tools only. Run against the final signed APK, then exercise the
same APK with TagLibReaderTest#testInstalledReaderMatchesApkIdentity on Android.
"""

import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile


def verify(apk, build_tools, version_code, version_name="0.2-beta"):
    metadata = subprocess.check_output([build_tools / "aapt", "dump", "badging", apk], text=True)
    expected = (f"package: name='com.smishberma.clocarmus' versionCode='{version_code}' "
                f"versionName='{version_name}'")
    if expected not in metadata:
        raise ValueError("APK manifest does not identify the expected application/version")
    if "sdkVersion:'23'" not in metadata or "targetSdkVersion:'35'" not in metadata:
        raise ValueError("APK API levels changed")
    for forbidden in ("application-debuggable", "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"):
        if forbidden in metadata:
            raise ValueError(f"Unexpected permission: {forbidden}")

    wanted = {"BuildConfig", "DocumentAudioKt", "ScanTimings"}
    classes = {}
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory() as directory:
        if archive.testzip() is not None:
            raise ValueError("Corrupt APK ZIP entry")
        abis = {name.split("/")[1] for name in archive.namelist()
                if name.startswith("lib/") and name.endswith("/libclocarmus_tags.so")}
        if abis != {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}:
            raise ValueError(f"Missing native reader ABIs: {abis}")
        for name in archive.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            dex = Path(directory) / name
            dex.write_bytes(archive.read(name))
            # Stream the disassembly: Compose DEX dumps can be hundreds of MB.
            with subprocess.Popen([build_tools / "dexdump", "-d", dex], stdout=subprocess.PIPE,
                                  text=True, encoding="utf-8", errors="replace") as process:
                active = None
                for line in process.stdout:
                    if "Class descriptor" in line:
                        match = re.search(r"'Lcom/example/clocarmus/(?:library/)?(\w+);'", line)
                        active = match.group(1) if match and match.group(1) in wanted else None
                        if active:
                            if active in classes:
                                raise ValueError(f"Duplicate class: {active}")
                            classes[active] = []
                    if active:
                        classes[active].append(line)
                if process.wait() != 0:
                    raise ValueError(f"Cannot inspect {name}")

    if classes.keys() != wanted:
        raise ValueError(f"Missing application classes: {wanted - classes.keys()}")
    config = "".join(classes["BuildConfig"])
    fields = {}
    for block in re.split(r"\n    #\d+", config.split("Instance fields")[0]):
        name = re.search(r"name\s+: '([^']+)'", block)
        value = re.search(r"value\s+: ([^\n]+)", block)
        if name and value:
            fields[name.group(1)] = value.group(1).strip()
    if "TAGLIB_PROTOTYPE" in fields:
        raise ValueError("Obsolete prototype build flag remains packaged")
    if fields.get("VERSION_NAME") != f'"{version_name}"' or fields.get("VERSION_CODE") != str(version_code):
        raise ValueError("Packaged BuildConfig version disagrees with APK manifest")
    reader = "".join(classes["DocumentAudioKt"])
    if not re.search(r"invoke-virtual[^\n]*Lcom/example/clocarmus/library/TagLibReader;\.read:", reader):
        raise ValueError("Compiled scanner does not call the native reader")
    timings = "".join(classes["ScanTimings"])
    if '"metadataReader=TagLib nativeReads=' not in timings or 'taglibPrototype=' in timings:
        raise ValueError("Compiled scan diagnostics do not identify the default TagLib reader")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--version-name", default="0.2-beta")
    parser.add_argument("--build-tools", type=Path, default=Path(os.environ.get("ANDROID_HOME", "")) / "build-tools/35.0.0")
    args = parser.parse_args()
    try:
        verify(args.apk, args.build_tools, args.version_code, args.version_name)
    except (ValueError, subprocess.CalledProcessError, OSError) as error:
        parser.exit(1, f"TagLib APK verification failed: {error}\n")
    print("TagLib APK verified: manifest, packaged version, native reader call, "
          "default reader diagnostics, four ABIs, API levels, offline permissions and ZIP integrity.")


if __name__ == "__main__":
    main()

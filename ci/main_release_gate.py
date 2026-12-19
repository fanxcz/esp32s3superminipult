"""Verify exact-main companion checks and retrieve its Android build artifact."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import shutil
import tomllib
import time

REQUIRED = ("Pult Android", "Pult Portable", "Pult Desktop tests", "Pult native N++ ESP-IDF", "Pult Flasher")

def api(path):
    return json.loads(subprocess.check_output(["gh", "api", path], text=True))

def main():
    repo = os.environ["GITHUB_REPOSITORY"]
    sha = os.environ["GITHUB_SHA"]
    if os.environ["GITHUB_REF"] != "refs/heads/main":
        raise SystemExit("Release must originate from main")
    if api(f"repos/{repo}/branches/main")["commit"]["sha"] != sha:
        raise SystemExit("main has moved")
    deadline = time.monotonic() + 1800
    while True:
        if api(f"repos/{repo}/branches/main")["commit"]["sha"] != sha:
            raise SystemExit("main moved while checking release")
        runs = api(f"repos/{repo}/actions/runs?head_sha={sha}&branch=main&event=push&per_page=100")["workflow_runs"]
        verified = {}
        waiting = []
        for name in REQUIRED:
            matching = [r for r in runs if r["name"] == name and r["head_sha"] == sha
                        and r.get("head_branch") == "main" and r.get("event") == "push"]
            newest = max(matching, key=lambda r: r["id"], default=None)
            if newest and newest["status"] == "completed" and newest["conclusion"] == "success":
                verified[name] = newest["id"]
            elif newest and newest["status"] == "completed" and newest["conclusion"] not in ("cancelled",):
                raise SystemExit("Release blocked by check: " + name)
            else:
                waiting.append(name)
        if not waiting:
            break
        if time.monotonic() >= deadline:
            raise SystemExit("Missing or incomplete checks: " + ", ".join(waiting))
        print("Waiting for exact-main checks: " + ", ".join(waiting), flush=True)
        time.sleep(45)
    with Path("firmware/native/pult.toml").open("rb") as stream:
        metadata = tomllib.load(stream)
    pin = metadata["compiler_commit"]
    if pin != metadata["sdk_commit"]:
        raise SystemExit("Compiler and SDK must use the same release revision")
    compiler = "fanxcz/npp"
    # N++ and Pult are built by separate repositories. Their jobs can finish
    # in either order. Wait for the prerequisite only, without bypassing CI.
    deadline = time.monotonic() + 1800
    while True:
        if api(f"repos/{repo}/branches/main")["commit"]["sha"] != sha:
            raise SystemExit("main moved while checking N++ release")
        # A successful list response with no matching published tag is the only
        # retryable state; authorization, API and network errors fail closed.
        releases = api(f"repos/{compiler}/releases?per_page=100")
        release = next((entry for entry in releases
                        if entry["tag_name"] == "v4.0.0-dev.3"
                        and not entry["draft"]), None)
        if release is not None:
            if not release["prerelease"]:
                raise SystemExit("Expected N++ development prerelease")
            break
        if time.monotonic() >= deadline:
            raise SystemExit("N++ prerequisite not published; rerun failed release job after N++ succeeds")
        print("Waiting for published N++ development prerelease", flush=True)
        time.sleep(45)
    # Compare against the actual release tag, not a mutable branch name.
    comparison = api(f"repos/{compiler}/compare/{pin}...v4.0.0-dev.3")
    if comparison["status"] != "identical":
        raise SystemExit("N++ release differs from the pinned SDK revision")
    subprocess.run(["gh", "run", "download", str(verified["Pult Android"]),
                    "--repo", repo, "--name", "Pult-Android-6.0.0-dev-unsigned",
                    "--dir", "release-files"], check=True)
    apk = Path("release-files/Pult-Android-6.0.0-dev-unsigned.apk")
    if not apk.is_file() or apk.stat().st_size == 0:
        raise SystemExit("Android artifact missing")
    subprocess.run(["gh", "run", "download", str(verified["Pult Desktop tests"]),
                    "--repo", repo, "--name", "Pult-PC-Windows",
                    "--dir", "release-files"], check=True)
    desktop = Path("release-files/Pult-PC.exe")
    if not desktop.is_file() or desktop.stat().st_size == 0:
        raise SystemExit("Windows desktop executable missing")
    for platform, source, destination in (
            ("Windows", "Pult-Flasher.exe", "Pult-Flasher-windows.exe"),
            ("Linux", "Pult-Flasher", "Pult-Flasher-linux"),
            ("macOS", "Pult-Flasher", "Pult-Flasher-macos")):
        with tempfile.TemporaryDirectory() as directory:
            subprocess.run(["gh", "run", "download", str(verified["Pult Flasher"]),
                            "--repo", repo, "--name", "Pult-Flasher-" + platform,
                            "--dir", directory], check=True)
            file = Path(directory) / source
            if not file.is_file() or file.stat().st_size == 0:
                raise SystemExit("Flasher artifact missing: " + platform)
            shutil.copyfile(file, Path("release-files") / destination)
    print("Verified exact-main checks, pinned N++ release, unsigned APK and three flasher executables.")

if __name__ == "__main__":
    main()

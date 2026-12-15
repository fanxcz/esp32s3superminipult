"""Verify exact-main companion checks and retrieve its Android build artifact."""
import json
import os
from pathlib import Path
import subprocess
import tomllib

REQUIRED = ("Pult Android", "Pult Portable", "Pult Desktop tests", "Pult native N++ ESP-IDF")

def api(path):
    return json.loads(subprocess.check_output(["gh", "api", path], text=True))

def main():
    repo = os.environ["GITHUB_REPOSITORY"]
    sha = os.environ["GITHUB_SHA"]
    if os.environ["GITHUB_REF"] != "refs/heads/main":
        raise SystemExit("Release must originate from main")
    if api(f"repos/{repo}/branches/main")["commit"]["sha"] != sha:
        raise SystemExit("main has moved")
    runs = api(f"repos/{repo}/actions/runs?head_sha={sha}&event=push&per_page=100")["workflow_runs"]
    verified = {}
    for name in REQUIRED:
        matching = [r for r in runs if r["name"] == name and r["head_sha"] == sha]
        newest = max(matching, key=lambda r: r["id"], default=None)
        if not newest or newest["status"] != "completed" or newest["conclusion"] != "success":
            raise SystemExit("Release blocked by check: " + name)
        verified[name] = newest["id"]
    with Path("firmware/native/pult.toml").open("rb") as stream:
        metadata = tomllib.load(stream)
    pin = metadata["compiler_commit"]
    if pin != metadata["sdk_commit"]:
        raise SystemExit("Compiler and SDK must use the same release revision")
    compiler = "fanxcz/nplusplus"
    release = api(f"repos/{compiler}/releases/tags/v4.0.0-dev.1")
    if not release["prerelease"] or release["draft"]:
        raise SystemExit("Expected published N++ development prerelease")
    # Compare against the actual release tag, not a mutable branch name.
    comparison = api(f"repos/{compiler}/compare/{pin}...v4.0.0-dev.1")
    if comparison["status"] not in ("ahead", "identical"):
        raise SystemExit("N++ release does not contain the pinned SDK revision")
    subprocess.run(["gh", "run", "download", str(verified["Pult Android"]),
                    "--repo", repo, "--name", "Pult-Android-6.0.0-dev-unsigned",
                    "--dir", "release-files"], check=True)
    apk = Path("release-files/Pult-Android-6.0.0-dev-unsigned.apk")
    if not apk.is_file() or apk.stat().st_size == 0:
        raise SystemExit("Android artifact missing")
    print("Verified exact-main checks, pinned N++ release and unsigned Android artifact.")

if __name__ == "__main__":
    main()

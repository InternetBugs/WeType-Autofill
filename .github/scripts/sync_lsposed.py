"""Mirror a published WeType-Autofill release using gh and Android SDK Build Tools."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
from urllib.parse import quote


SOURCE = "InternetBugs/WeType-Autofill"
PACKAGE = "io.github.internetbugs.wetype_autofill"
TARGET = f"Xposed-Modules-Repo/{PACKAGE}"
SIGNER = "3d1e5675fec3e1c332e9b4174c44b25fc7519f8f6711389bab604bd49132c51c"
APK_TYPE = "application/vnd.android.package-archive"
TARGET_TOKEN = os.environ.pop("LSPOSED_TOKEN", "")


def github_json(*args, env=None):
    return json.loads(subprocess.check_output(["gh", *args], env=env))


def releases(repo):
    env = target_env() if repo == TARGET else None
    pages = github_json("api", f"repos/{repo}/releases?per_page=100", "--paginate", "--slurp", env=env)
    return [release for page in pages for release in page]


def target_env():
    return {**os.environ, "GH_TOKEN": TARGET_TOKEN} if TARGET_TOKEN else None


def pending_tags(since):
    # Match by file digest because the two repositories use different tag formats.
    published = {
        asset["digest"]
        for release in releases(TARGET) if not release["draft"] and not release["prerelease"]
        for asset in release["assets"] if asset["content_type"] == APK_TYPE and asset.get("digest")
    }
    stable = [r for r in releases(SOURCE) if not r["draft"] and not r["prerelease"]]
    for release in sorted(stable, key=lambda r: r["published_at"]):
        if release["published_at"] < since:
            continue
        apks = [a for a in release["assets"] if a["name"].lower().endswith(".apk")]
        if len(apks) != 1 or apks[0].get("digest") not in published:
            yield release["tag_name"]


def download_apk(tag, folder):
    # Some release clients publish before uploading the assets.
    for attempt in range(7):
        if attempt:
            time.sleep(15)
        release = github_json("api", f"repos/{SOURCE}/releases/tags/{quote(tag, safe='')}")
        if release["draft"] or release["prerelease"]:
            raise SystemExit("Only published stable releases can be mirrored.")
        apks = [asset for asset in release["assets"] if asset["name"].lower().endswith(".apk")]
        if len(apks) > 1:
            raise SystemExit("Multiple APKs on the source release.")
        if apks and apks[0]["state"] == "uploaded" and apks[0].get("digest"):
            break
    else:
        raise SystemExit("Expected exactly one uploaded APK on the source release.")

    asset = apks[0]
    if not re.fullmatch(r"[A-Za-z0-9_][A-Za-z0-9_.+-]*\.apk", asset["name"]):
        raise SystemExit("Unexpected APK filename.")
    apk = folder / asset["name"]
    with apk.open("wb") as output:
        subprocess.run([
            "gh", "api", f"repos/{SOURCE}/releases/assets/{asset['id']}",
            "-H", "Accept: application/octet-stream",
        ], stdout=output, check=True)
    digest = "sha256:" + hashlib.sha256(apk.read_bytes()).hexdigest()
    if digest != asset["digest"]:
        raise SystemExit("Downloaded APK differs from the GitHub release.")
    return apk, digest, release["body"] or release["html_url"]


def apk_version(apk):
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
    certificates = subprocess.check_output([
        "java", "-jar", tools / "lib/apksigner.jar", "verify", "--print-certs", apk,
    ], encoding="utf-8")
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", certificates, re.M)
    if signers != [SIGNER]:
        raise SystemExit("Unexpected signing certificate.")
    manifest = subprocess.check_output([tools / "aapt2", "dump", "badging", apk], encoding="utf-8")
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", manifest, re.M)
    if not package or package[1] != PACKAGE:
        raise SystemExit("Unexpected APK package.")
    return int(package[2]), package[3]


def mirror(apk, digest, notes, code, version):
    tag = f"{code}-{version}"
    print(f"Verified {apk.name} ({tag}), {digest}", flush=True)
    by_tag = {release["tag_name"]: release for release in releases(TARGET)}
    existing = by_tag.get(tag)
    if any(other != tag and other.startswith(f"{code}-") for other in by_tag):
        raise SystemExit("This version code already belongs to another release.")

    if existing and not existing["draft"]:
        matches = [a for a in existing["assets"] if a["content_type"] == APK_TYPE]
        if not existing["prerelease"] and len(matches) == 1 and matches[0]["digest"] == digest:
            print(f"Already synced: {existing['html_url']}")
            return
        raise SystemExit("Published release conflicts with this APK.")

    if os.getenv("GITHUB_ACTIONS") and not TARGET_TOKEN:
        print("::notice::APK verified. Publishing is handled by the local sync task.")
        return
    env = target_env()
    if not github_json("api", f"repos/{TARGET}", env=env).get("permissions", {}).get("push"):
        raise SystemExit("LSPOSED_TOKEN needs write access to the module repository.")

    # A retry resumes the same draft. Never replace an existing public asset.
    if not existing:
        subprocess.run([
            "gh", "release", "create", tag, "--repo", TARGET, "--draft",
            "--title", version, "--notes-file", "-",
        ], input=notes.encode(), check=True, env=env)
    elif (existing["prerelease"] or existing["name"] != version
          or (existing["body"] or "").strip() != notes.strip()):
        raise SystemExit("Conflicting draft release.")

    pending = existing["assets"] if existing else []
    if len(pending) == 1 and pending[0]["state"] == "starter" and pending[0]["name"] == apk.name:
        # GitHub can leave an empty asset after an interrupted upload.
        asset_url = f"repos/{TARGET}/releases/assets/{pending[0]['id']}"
        subprocess.run(["gh", "api", "-X", "DELETE", asset_url], check=True, env=env)
        pending = []
    if not pending:
        subprocess.run(["gh", "release", "upload", tag, apk, "--repo", TARGET], check=True, env=env)
    draft = github_json("release", "view", tag, "--repo", TARGET, "--json", "assets,isDraft", env=env)
    assets = draft["assets"]
    if not draft["isDraft"] or len(assets) != 1 or assets[0]["digest"] != digest:
        raise SystemExit("Target APK verification failed.")
    if assets[0]["contentType"] != APK_TYPE:
        raise SystemExit("Incorrect APK content type.")
    subprocess.run(["gh", "release", "edit", tag, "--repo", TARGET, "--draft=false"], check=True, env=env)


def sync(tag):
    with tempfile.TemporaryDirectory() as directory:
        path, checksum, changelog = download_apk(tag, Path(directory))
        version_code, version_name = apk_version(path)
        mirror(path, checksum, changelog, version_code, version_name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    selection = parser.add_mutually_exclusive_group(required=True)
    selection.add_argument("tag", nargs="?", help="Source release tag, e.g. v1.2")
    selection.add_argument("--since", help="Catch up on stable releases since a UTC timestamp")
    options = parser.parse_args()
    if options.tag:
        sync(options.tag)
    else:
        failed = []
        for tag in pending_tags(options.since):
            try:
                sync(tag)
            except (subprocess.CalledProcessError, SystemExit) as error:
                print(f"{tag}: {error}", file=sys.stderr)
                failed.append(tag)
        if failed:
            raise SystemExit(f"Could not sync {', '.join(failed)}")
        print("All stable releases are synced.")

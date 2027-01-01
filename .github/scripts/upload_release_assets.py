"""Upload only the plugin JARs that are not on the release yet.

Published JARs are left alone, so a failed upload can't take existing plugins offline.
"""
import hashlib
import http.client
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

from prune_release_assets import API_URL, list_release_assets, parse_asset_name

ATTEMPTS = 5
RETRY_DELAY_SECONDS = 2
REPLACEMENT_SUFFIX = ".replacement"


def sha256_digest(path):
    return "sha256:" + hashlib.sha256(Path(path).read_bytes()).hexdigest()


def is_uploaded(asset):
    return asset["state"] == "uploaded"


def plan_uploads(assets, jars):
    """Split the JARs into (new, changed). Changed pairs each JAR with the published asset it replaces."""
    # Download URLs are lowercase, so names are compared ignoring case.
    published = {asset["name"].lower(): asset for asset in assets if is_uploaded(asset)}
    new, changed = [], []
    for jar in jars:
        asset = published.get(jar.name.lower())
        if asset is None:
            new.append(jar)
        elif asset.get("digest") != sha256_digest(jar):
            changed.append((jar, asset))
    return new, changed


def find_leftovers(assets):
    """Assets that an interrupted run left behind and that no download URL points at."""
    return [asset for asset in assets if not is_uploaded(asset) or asset["name"].endswith(REPLACEMENT_SUFFIX)]


def is_transient(error):
    if isinstance(error, urllib.error.HTTPError):
        return error.code >= 500 or error.code == 429
    return isinstance(error, (OSError, http.client.HTTPException))


class ReleaseUploader:
    def __init__(self, repo, release, token):
        self.repo = repo
        self.release_id = release["id"]
        self.upload_url = release["upload_url"].split("{")[0]
        self.token = token

    def send(self, method, url, data=None, content_type="application/json"):
        headers = {
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {self.token}",
            "X-GitHub-Api-Version": "2022-11-28",
        }
        if data is not None:
            headers["Content-Type"] = content_type
        request = urllib.request.Request(url, data=data, method=method, headers=headers)
        with urllib.request.urlopen(request, timeout=300) as response:
            response.read()

    def retry(self, description, action):
        for attempt in range(1, ATTEMPTS + 1):
            try:
                return action()
            except Exception as error:
                if attempt == ATTEMPTS or not is_transient(error):
                    raise
                print(f"{description} failed ({error}), retrying")
                time.sleep(RETRY_DELAY_SECONDS * 2 ** (attempt - 1))

    def list_assets(self):
        return self.retry("Listing assets", lambda: list_release_assets(self.repo, self.release_id, self.token))

    def delete(self, asset):
        def action():
            try:
                self.send("DELETE", f"{API_URL}/repos/{self.repo}/releases/assets/{asset['id']}")
            except urllib.error.HTTPError as error:
                if error.code != 404:
                    raise

        self.retry(f"Deleting {asset['name']}", action)

    def rename(self, asset, name):
        body = json.dumps({"name": name}).encode()
        url = f"{API_URL}/repos/{self.repo}/releases/assets/{asset['id']}"
        self.retry(f"Renaming {asset['name']}", lambda: self.send("PATCH", url, body))

    def find(self, name):
        return next((asset for asset in self.list_assets() if asset["name"].lower() == name.lower()), None)

    def upload(self, jar, name):
        data = jar.read_bytes()
        url = f"{self.upload_url}?{urllib.parse.urlencode({'name': name})}"
        failed_before = False

        def action():
            nonlocal failed_before
            if failed_before:
                # A failed upload can still have stored the file, or left a broken asset that blocks its name.
                asset = self.find(name)
                if asset and is_uploaded(asset) and asset.get("digest") == sha256_digest(jar):
                    return
                if asset:
                    self.delete(asset)
            failed_before = True
            self.send("POST", url, data, "application/java-archive")

        self.retry(f"Uploading {name}", action)

    def replace(self, jar, asset):
        """Upload under a temporary name first, so the published JAR is only missing during the rename."""
        temporary_name = jar.name + REPLACEMENT_SUFFIX
        self.upload(jar, temporary_name)
        replacement = self.find(temporary_name)
        if replacement is None:
            raise RuntimeError(f"{temporary_name} is missing after its upload")
        self.delete(asset)
        self.rename(replacement, jar.name)


def main(argv):
    if len(argv) < 3:
        print("usage: upload_release_assets.py <tag> <jar> [<jar> ...]", file=sys.stderr)
        return 2

    tag = argv[1]
    jars = [Path(path) for path in argv[2:] if Path(path).is_file()]
    if not jars:
        print("No plugin JARs found to upload", file=sys.stderr)
        return 1

    repo = os.environ["GITHUB_REPOSITORY"]
    token = os.environ["GITHUB_TOKEN"]
    request = urllib.request.Request(
        f"{API_URL}/repos/{repo}/releases/tags/{tag}",
        headers={"Accept": "application/vnd.github+json", "Authorization": f"Bearer {token}"},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        release = json.load(response)

    uploader = ReleaseUploader(repo, release, token)
    assets = uploader.list_assets()
    for asset in find_leftovers(assets):
        uploader.delete(asset)
        print(f"Deleted leftover {asset['name']}")

    new, changed = plan_uploads(assets, jars)
    for jar in new:
        uploader.upload(jar, jar.name)
        print(f"Uploaded {jar.name}")

    # Last, because the published plugins.json has the old hash until the docs are deployed.
    for jar, asset in changed:
        if parse_asset_name(jar.name):
            print(f"::warning::{jar.name} changed without a new version, replacing the published JAR")
        uploader.replace(jar, asset)
        print(f"Replaced {jar.name}")

    unchanged = len(jars) - len(new) - len(changed)
    print(f"Release {tag}: uploaded {len(new)}, replaced {len(changed)}, left {unchanged} unchanged")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

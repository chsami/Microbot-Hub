import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

# GitHub allows 1000. One slot stays free for the temporary asset in upload_release_assets.py.
MAX_RELEASE_ASSETS = 999
API_URL = "https://api.github.com"
ASSET_PATTERN = re.compile(r"^(?P<plugin>.+)-(?P<version>\d[^/]*)\.jar$", re.IGNORECASE)


def parse_asset_name(name):
    match = ASSET_PATTERN.match(name)
    if not match:
        return None
    return match.group("plugin").lower(), match.group("version")


def version_key(version):
    parts = re.split(r"[.\-+_]", version)
    return tuple((1, int(part), "") if part.isdigit() else (0, 0, part) for part in parts)


def select_assets_to_delete(assets, upload_names, max_assets=MAX_RELEASE_ASSETS):
    uploads = {name.lower() for name in upload_names}
    fixed = len(uploads)
    groups = {}
    for asset in assets:
        name = asset["name"]
        if name.lower() in uploads:
            continue
        parsed = parse_asset_name(name)
        if parsed is None:
            fixed += 1
            continue
        groups.setdefault(parsed[0], []).append((parsed[1], asset))

    budget = max_assets - fixed
    if budget < 0:
        raise ValueError(f"{fixed} assets must stay on the release, more than the {max_assets} asset limit")

    ordered = [
        [asset for _, asset in sorted(group, key=lambda item: version_key(item[0]), reverse=True)]
        for group in groups.values()
    ]
    largest = max((len(group) for group in ordered), default=0)
    keep = 0
    while keep < largest and sum(min(keep + 1, len(group)) for group in ordered) <= budget:
        keep += 1

    return [asset for group in ordered for asset in group[keep:]]


def github_request(method, path, token):
    request = urllib.request.Request(
        API_URL + path,
        method=method,
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        body = response.read()
        return json.loads(body) if body else None


def list_release_assets(repo, release_id, token):
    assets = []
    page = 1
    while True:
        batch = github_request("GET", f"/repos/{repo}/releases/{release_id}/assets?per_page=100&page={page}", token)
        if not batch:
            return assets
        assets.extend(batch)
        page += 1


def main(argv):
    if len(argv) < 3:
        print("usage: prune_release_assets.py <tag> <jar> [<jar> ...]", file=sys.stderr)
        return 2

    tag = argv[1]
    upload_names = [Path(path).name for path in argv[2:] if Path(path).is_file()]
    if not upload_names:
        print("No plugin JARs found to upload", file=sys.stderr)
        return 1

    repo = os.environ["GITHUB_REPOSITORY"]
    token = os.environ["GITHUB_TOKEN"]

    try:
        release = github_request("GET", f"/repos/{repo}/releases/tags/{tag}", token)
    except urllib.error.HTTPError as error:
        if error.code == 404:
            print(f"Release {tag} does not exist yet, nothing to prune")
            return 0
        raise

    assets = list_release_assets(repo, release["id"], token)
    to_delete = select_assets_to_delete(assets, upload_names)
    for asset in to_delete:
        github_request("DELETE", f"/repos/{repo}/releases/assets/{asset['id']}", token)
        print(f"Deleted {asset['name']}")

    print(f"Release {tag}: {len(assets)} assets, deleted {len(to_delete)}, uploading {len(upload_names)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

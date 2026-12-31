"""Checks that only a plugin's owner changes its agentFixes setting or its entry in plugin-owners.json.

The pull request is read as git data and never checked out or run. Who owns what is read from the base branch,
so a pull request cannot make its author an owner and use that in the same change.
"""
import argparse
import json
import re
import subprocess
import sys

OWNERS_FILE = "plugin-owners.json"
PLUGINS_ROOT = "src/main/java/net/runelite/client/plugins/microbot/"
COMMENTS = re.compile(r"/\*.*?\*/|(?<!:)//[^\n]*", re.DOTALL)
SETTING = re.compile(r"\bstatic\s+final\s+boolean\s+agentFixes\s*=\s*(true|false)\s*;")


class Repo:
    def __init__(self, path="."):
        self.path = path

    def git(self, *args, check=True):
        result = subprocess.run(["git", "-C", self.path, *args], capture_output=True, text=True, errors="replace")
        if check and result.returncode != 0:
            raise RuntimeError(f"git {' '.join(args)}: {result.stderr.strip()}")
        return result.stdout if result.returncode == 0 else None

    def merge_base(self, base, head):
        return self.git("merge-base", base, head).strip()

    def read(self, commit, path):
        return self.git("show", f"{commit}:{path}", check=False)

    def plugin_files(self, commit):
        files = {}
        for path in self.git("ls-tree", "-r", "-z", "--name-only", commit, "--", PLUGINS_ROOT).split("\0"):
            relative = path[len(PLUGINS_ROOT):]
            if "/" in relative and path.endswith("Plugin.java"):
                files.setdefault(relative.split("/")[0], []).append(path)
        return files

    def changed_folders(self, before, after):
        changed = self.git("diff", "-z", "--no-renames", "--name-only", before, after, "--", PLUGINS_ROOT)
        relative = [path[len(PLUGINS_ROOT):] for path in changed.split("\0") if path]
        return sorted({path.split("/")[0] for path in relative if "/" in path})


def reject_duplicates(pairs):
    seen = {}
    for key, value in pairs:
        if key in seen:
            raise ValueError(f"'{key}' is listed twice")
        seen[key] = value
    return seen


def parse_owners(text):
    if text is None:
        return {}
    owners = json.loads(text, object_pairs_hook=reject_duplicates)
    if not isinstance(owners, dict):
        raise ValueError("the file must be a JSON object")
    for folder, entries in owners.items():
        if not isinstance(entries, list) or not entries:
            raise ValueError(f"'{folder}' needs at least one owner; remove the entry if it has none")
        for entry in entries:
            valid = (isinstance(entry, dict) and set(entry) == {"login", "id"}
                     and isinstance(entry["login"], str) and entry["login"]
                     and type(entry["id"]) is int and entry["id"] > 0)
            if not valid:
                raise ValueError(f"every owner of '{folder}' needs a GitHub \"login\" and a numeric \"id\"")
    return owners


def agent_fixes(repo, commit, paths):
    """False when any plugin class in the folder turns agent fixes off. Raises when the setting can't be read."""
    enabled = True
    for path in paths:
        source = COMMENTS.sub(" ", repo.read(commit, path) or "")
        if "agentFixes" not in source:
            continue
        match = SETTING.search(source)
        if match is None:
            raise ValueError(f"{path}: write the setting as 'static final boolean agentFixes = false;'")
        enabled = enabled and match.group(1) == "true"
    return enabled


def is_owner(entries, user_id):
    return any(entry["id"] == user_id for entry in entries or [])


def describe(entries):
    return ", ".join(entry["login"] for entry in entries) if entries else "nobody yet"


def check(repo, base, head, author_id, maintainer_id):
    start = repo.merge_base(base, head)
    trusted = parse_owners(repo.read(base, OWNERS_FILE))
    before_owners = parse_owners(repo.read(start, OWNERS_FILE))
    head_text = repo.read(head, OWNERS_FILE)
    try:
        after_owners = parse_owners(head_text)
    except ValueError as error:
        return [f"{OWNERS_FILE}: {error}"]

    before_files = repo.plugin_files(start)
    base_files = repo.plugin_files(base)
    after_files = repo.plugin_files(head)
    problems = []

    if head_text is not None:
        for folder in after_owners:
            if folder not in after_files:
                problems.append(f"{OWNERS_FILE}: there is no plugin folder '{folder}'")

    def may_change(folder):
        if author_id == maintainer_id or is_owner(trusted.get(folder), author_id):
            return True
        is_new = folder not in before_files and folder not in base_files and folder not in trusted
        return is_new and is_owner(after_owners.get(folder), author_id)

    for folder in sorted(set(before_owners) | set(after_owners)):
        if before_owners.get(folder) != after_owners.get(folder) and not may_change(folder):
            problems.append(f"{OWNERS_FILE}: only the owner of '{folder}' ({describe(trusted.get(folder))}) "
                            "or the Hub maintainer can change who owns it")

    for folder in repo.changed_folders(start, head):
        if folder not in after_files:
            continue
        try:
            after = agent_fixes(repo, head, after_files[folder])
        except ValueError as error:
            problems.append(str(error))
            continue
        try:
            before = agent_fixes(repo, start, before_files.get(folder, []))
        except ValueError:
            before = None
        if before != after and not may_change(folder):
            problems.append(f"{folder}: only its owner ({describe(trusted.get(folder))}) or the Hub maintainer "
                            "can change agentFixes")
    return problems


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True)
    parser.add_argument("--head", required=True)
    parser.add_argument("--author-id", required=True, type=int)
    parser.add_argument("--maintainer-id", required=True, type=int)
    args = parser.parse_args()

    problems = check(Repo(), args.base, args.head, args.author_id, args.maintainer_id)
    for problem in problems:
        print("::error::" + problem.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A"))
    if problems:
        return 1
    print("Plugin ownership is fine.")
    return 0


if __name__ == "__main__":
    sys.exit(main())

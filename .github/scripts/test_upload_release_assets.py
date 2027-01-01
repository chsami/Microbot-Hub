import contextlib
import hashlib
import io
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

import prune_release_assets
import upload_release_assets


class FakeGitHub(BaseHTTPRequestHandler):
    """The parts of the GitHub release API that the upload uses, including its asset rules."""

    def log_message(self, *args):
        pass

    def reply(self, status, body=None):
        data = b"" if body is None else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def handle_request(self):
        state = self.server.state
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        url = urllib.parse.urlparse(self.path)
        query = urllib.parse.parse_qs(url.query)
        name = query.get("name", [""])[0]
        state.requests.append((self.command, name or url.path))

        if self.command == "GET" and url.path.endswith("/releases/tags/latest-release"):
            return self.reply(200, {"id": 1, "upload_url": f"{state.url}/upload{{?name,label}}"})
        if self.command == "GET":
            start = (int(query["page"][0]) - 1) * 100
            return self.reply(200, state.assets[start:start + 100])
        if self.command == "POST":
            failure = state.upload_failures.pop(0) if state.upload_failures else None
            if failure == "rejected":
                return self.reply(500)
            if any(asset["name"].lower() == name.lower() for asset in state.assets):
                return self.reply(422)
            if len(state.assets) >= 1000:
                return self.reply(422)
            state.add(name, body, "starter" if failure == "broken" else "uploaded")
            return self.reply(500 if failure else 201, {})

        asset = next((a for a in state.assets if url.path.endswith(f"/assets/{a['id']}")), None)
        if asset is None:
            return self.reply(404)
        if self.command == "DELETE":
            state.assets.remove(asset)
            return self.reply(204)
        asset["name"] = json.loads(body)["name"]
        return self.reply(200, asset)

    do_GET = do_POST = do_DELETE = do_PATCH = handle_request


class FakeRelease:
    def __init__(self):
        self.assets = []
        self.requests = []
        self.upload_failures = []
        self.next_id = 1
        self.url = None

    def add(self, name, content, state="uploaded"):
        digest = "sha256:" + hashlib.sha256(content).hexdigest() if state == "uploaded" else None
        self.assets.append({"id": self.next_id, "name": name, "state": state, "digest": digest})
        self.next_id += 1

    def published(self):
        return {asset["name"]: asset["digest"] for asset in self.assets}

    def writes(self):
        return [request for request in self.requests if request[0] != "GET"]


class UploadReleaseAssetsTest(unittest.TestCase):

    def setUp(self):
        self.release = FakeRelease()
        server = ThreadingHTTPServer(("127.0.0.1", 0), FakeGitHub)
        server.state = self.release
        self.release.url = f"http://127.0.0.1:{server.server_port}"
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)

        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name)

        environment = {"GITHUB_REPOSITORY": "owner/hub", "GITHUB_TOKEN": "token", "no_proxy": "127.0.0.1"}
        for patch in (
            mock.patch.dict(os.environ, environment),
            mock.patch.object(prune_release_assets, "API_URL", self.release.url),
            mock.patch.object(upload_release_assets, "API_URL", self.release.url),
            mock.patch.object(upload_release_assets, "RETRY_DELAY_SECONDS", 0),
        ):
            patch.start()
            self.addCleanup(patch.stop)

    def publish(self, jars):
        paths = []
        for name, content in jars.items():
            path = self.directory / name
            path.write_bytes(content)
            paths.append(str(path))
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertEqual(upload_release_assets.main(["upload", "latest-release", *paths]), 0)
        return output.getvalue()

    def assert_published(self, jars):
        expected = {name: "sha256:" + hashlib.sha256(content).hexdigest() for name, content in jars.items()}
        self.assertEqual(self.release.published(), expected)

    def test_uploads_only_new_versions(self):
        self.release.add("APlugin-1.0.0.jar", b"a1")
        self.release.add("BPlugin-1.0.0.jar", b"b1")

        self.publish({"APlugin-1.0.1.jar": b"a2", "BPlugin-1.0.0.jar": b"b1"})

        self.assertEqual(self.release.writes(), [("POST", "APlugin-1.0.1.jar")])
        self.assert_published({"APlugin-1.0.0.jar": b"a1", "BPlugin-1.0.0.jar": b"b1", "APlugin-1.0.1.jar": b"a2"})

    def test_matches_published_names_ignoring_case(self):
        self.release.add("aplugin-1.0.0.jar", b"a1")

        self.publish({"APlugin-1.0.0.jar": b"a1"})

        self.assertEqual(self.release.writes(), [])

    def test_permanent_failure_keeps_every_published_jar(self):
        before = {f"Plugin{index}-1.0.0.jar": b"old" for index in range(150)}
        for name, content in before.items():
            self.release.add(name, content)
        self.release.upload_failures = ["rejected"] * upload_release_assets.ATTEMPTS

        with self.assertRaises(urllib.error.HTTPError):
            self.publish({**before, "Plugin0-1.0.1.jar": b"new", "Plugin1-1.0.0.jar": b"changed"})

        self.assert_published(before)

    def test_retries_after_a_server_error(self):
        for failure in ("rejected", "broken", "stored"):
            with self.subTest(failure):
                self.release.assets.clear()
                self.release.upload_failures = [failure]
                self.publish({"APlugin-1.0.0.jar": b"a1"})
                self.assert_published({"APlugin-1.0.0.jar": b"a1"})

    def test_changed_jar_with_the_same_version_is_replaced_after_the_new_ones(self):
        self.release.add("APlugin-1.0.0.jar", b"a1")

        output = self.publish({"APlugin-1.0.0.jar": b"a2", "BPlugin-1.0.0.jar": b"b1"})

        self.assertIn("::warning::APlugin-1.0.0.jar changed without a new version", output)
        self.assertEqual(
            [method for method, _ in self.release.writes()],
            ["POST", "POST", "DELETE", "PATCH"],
        )
        self.assertEqual(self.release.writes()[0], ("POST", "BPlugin-1.0.0.jar"))
        self.assert_published({"APlugin-1.0.0.jar": b"a2", "BPlugin-1.0.0.jar": b"b1"})

    def test_unversioned_bundle_is_replaced_without_a_warning(self):
        self.release.add("Microbot-Hub-all.jar", b"old")

        output = self.publish({"Microbot-Hub-all.jar": b"new"})

        self.assertNotIn("::warning::", output)
        self.assert_published({"Microbot-Hub-all.jar": b"new"})

    def test_rerun_repairs_an_interrupted_replacement(self):
        self.release.add("APlugin-1.0.0.jar.replacement", b"a2")
        self.release.add("BPlugin-1.0.0.jar", b"", state="starter")

        self.publish({"APlugin-1.0.0.jar": b"a2", "BPlugin-1.0.0.jar": b"b1"})

        self.assert_published({"APlugin-1.0.0.jar": b"a2", "BPlugin-1.0.0.jar": b"b1"})

    def test_pruning_leaves_room_for_a_replacement(self):
        for index in range(1000):
            self.release.add(f"Plugin{index % 200}-1.0.{index // 200}.jar", b"old")
        jars = {f"Plugin{index}-1.0.4.jar": b"old" for index in range(200)}
        jars["Plugin0-1.0.4.jar"] = b"changed"
        jars["Plugin1-1.0.5.jar"] = b"new"
        for asset in prune_release_assets.select_assets_to_delete(self.release.assets, jars):
            self.release.assets.remove(asset)

        self.publish(jars)

        digest = "sha256:" + hashlib.sha256(b"changed").hexdigest()
        self.assertEqual(self.release.published()["Plugin0-1.0.4.jar"], digest)


if __name__ == "__main__":
    unittest.main()

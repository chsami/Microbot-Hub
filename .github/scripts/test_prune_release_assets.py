import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from prune_release_assets import parse_asset_name, select_assets_to_delete, version_key


def assets(*names):
    return [{"id": index, "name": name} for index, name in enumerate(names)]


def names(selected):
    return sorted(asset["name"] for asset in selected)


class PruneReleaseAssetsTest(unittest.TestCase):

    def test_parses_plugin_and_version(self):
        self.assertEqual(parse_asset_name("AIOFighterPlugin-2.2.23.jar"), ("aiofighterplugin", "2.2.23"))
        self.assertEqual(parse_asset_name("My-Plugin-1.0.0-beta.jar"), ("my-plugin", "1.0.0-beta"))
        self.assertIsNone(parse_asset_name("plugins.json"))

    def test_orders_versions_numerically(self):
        self.assertGreater(version_key("2.2.23"), version_key("2.2.9"))
        self.assertGreater(version_key("1.10.0"), version_key("1.9.99"))

    def test_nothing_deleted_when_uploads_fit(self):
        existing = assets("APlugin-1.0.0.jar", "APlugin-1.0.1.jar", "BPlugin-2.0.0.jar")
        self.assertEqual(select_assets_to_delete(existing, ["APlugin-1.0.2.jar", "BPlugin-2.0.0.jar"], 10), [])

    def test_full_release_makes_room_for_new_jars_by_dropping_oldest_versions(self):
        existing = assets(
            "AIOFighterPlugin-2.2.9.jar",
            "AIOFighterPlugin-2.2.19.jar",
            "AIOFighterPlugin-2.2.21.jar",
            "AIOMagicPlugin-1.2.8.jar",
            "AIOMagicPlugin-1.2.9.jar",
            "AIOMagicPlugin-1.2.10.jar",
        )
        uploads = ["AIOFighterPlugin-2.2.23.jar", "AIOMagicPlugin-1.2.10.jar"]

        deleted = select_assets_to_delete(existing, uploads, 5)

        self.assertEqual(names(deleted), ["AIOFighterPlugin-2.2.19.jar", "AIOFighterPlugin-2.2.9.jar", "AIOMagicPlugin-1.2.8.jar"])
        self.assertLessEqual(len(existing) - len(deleted) + 1, 5)

    def test_never_deletes_jars_being_uploaded(self):
        existing = assets("APlugin-1.0.0.jar", "APlugin-1.0.1.jar", "BPlugin-1.0.0.jar", "BPlugin-0.9.0.jar")
        uploads = ["aplugin-1.0.1.jar", "BPlugin-1.0.0.jar"]

        deleted = select_assets_to_delete(existing, uploads, 2)

        self.assertEqual(names(deleted), ["APlugin-1.0.0.jar", "BPlugin-0.9.0.jar"])

    def test_result_stays_within_limit_for_a_release_at_the_cap(self):
        existing = assets(*[f"Plugin{plugin}-1.0.{patch}.jar" for plugin in range(200) for patch in range(5)])
        uploads = [f"Plugin{plugin}-1.0.4.jar" for plugin in range(196)] + [f"Plugin{plugin}-1.0.5.jar" for plugin in range(196, 200)]

        deleted = select_assets_to_delete(existing, uploads, 1000)

        remaining = {asset["name"].lower() for asset in existing} - {asset["name"].lower() for asset in deleted}
        self.assertLessEqual(len(remaining | {name.lower() for name in uploads}), 1000)
        self.assertTrue({name.lower() for name in uploads[:196]} <= remaining)

    def test_keeps_assets_that_are_not_plugin_jars(self):
        existing = assets("notes.txt", "APlugin-1.0.0.jar", "APlugin-1.0.1.jar")

        deleted = select_assets_to_delete(existing, ["APlugin-1.0.2.jar"], 3)

        self.assertEqual(names(deleted), ["APlugin-1.0.0.jar"])

    def test_fails_when_current_jars_alone_exceed_the_limit(self):
        with self.assertRaises(ValueError):
            select_assets_to_delete([], ["APlugin-1.0.0.jar", "BPlugin-1.0.0.jar"], 1)


if __name__ == "__main__":
    unittest.main()

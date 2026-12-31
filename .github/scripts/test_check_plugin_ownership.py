import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_plugin_ownership import OWNERS_FILE, PLUGINS_ROOT, Repo, check

MAINTAINER, ALICE, BOB, STRANGER = 1, 10, 20, 99
ON = "class P { }"
OFF = "class P { static final boolean agentFixes = false; }"


def owner(login, user_id):
    return {"login": login, "id": user_id}


class PluginOwnershipTest(unittest.TestCase):

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.repo = Repo(directory.name)
        self.repo.git("init", "-q", "-b", "development")
        self.repo.git("config", "user.email", "test@example.com")
        self.repo.git("config", "user.name", "Test")
        self.repo.git("config", "commit.gpgsign", "false")
        self.plugin("alpha", ON)
        self.plugin("beta", ON)
        self.plugin("orphan", ON)
        self.owners(alpha=[owner("alice", ALICE)], beta=[owner("bob", BOB)])
        self.base = self.commit()

    def plugin(self, folder, source, name="ThePlugin.java"):
        path = self.root / PLUGINS_ROOT / folder / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)

    def owners(self, **entries):
        (self.root / OWNERS_FILE).write_text(json.dumps(entries))

    def commit(self):
        self.repo.git("add", "-A")
        self.repo.git("commit", "-q", "--allow-empty", "-m", "change")
        return self.repo.git("rev-parse", "HEAD").strip()

    def problems(self, author):
        return check(self.repo, self.base, self.commit(), author, MAINTAINER)

    def test_owner_turns_agents_off(self):
        self.plugin("alpha", OFF)
        self.assertEqual(self.problems(ALICE), [])

    def test_maintainer_turns_agents_off(self):
        self.plugin("alpha", OFF)
        self.assertEqual(self.problems(MAINTAINER), [])

    def test_stranger_and_other_owner_cannot_turn_agents_off(self):
        self.plugin("alpha", OFF)
        head = self.commit()
        for author in (STRANGER, BOB):
            found = check(self.repo, self.base, head, author, MAINTAINER)
            self.assertEqual(len(found), 1)
            self.assertIn("alice", found[0])

    def test_stranger_cannot_turn_agents_back_on(self):
        self.plugin("alpha", OFF)
        self.base = self.commit()
        self.plugin("alpha", ON)
        self.assertEqual(len(self.problems(STRANGER)), 1)

    def test_plugin_without_owner_waits_for_the_maintainer(self):
        self.plugin("orphan", OFF)
        self.assertIn("nobody yet", self.problems(STRANGER)[0])

    def test_stranger_cannot_become_owner_in_the_same_pull_request(self):
        self.plugin("alpha", OFF)
        self.owners(alpha=[owner("stranger", STRANGER)], beta=[owner("bob", BOB)])
        self.assertEqual(len(self.problems(STRANGER)), 2)

    def test_stranger_can_still_fix_a_plugin(self):
        self.plugin("alpha", "class P { int fixed; }")
        self.assertEqual(self.problems(STRANGER), [])

    def test_owner_hands_over_only_their_own_plugin(self):
        self.owners(alpha=[owner("carol", 30)], beta=[owner("bob", BOB)])
        self.assertEqual(self.problems(ALICE), [])
        self.owners(alpha=[owner("carol", 30)], beta=[owner("alice", ALICE)])
        self.assertEqual(len(self.problems(ALICE)), 1)

    def test_deleting_the_owners_file_needs_the_maintainer(self):
        (self.root / OWNERS_FILE).unlink()
        self.assertEqual(len(self.problems(STRANGER)), 2)

    def test_new_plugin_can_name_its_author(self):
        self.plugin("gamma", OFF)
        self.owners(alpha=[owner("alice", ALICE)], beta=[owner("bob", BOB)], gamma=[owner("stranger", STRANGER)])
        self.assertEqual(self.problems(STRANGER), [])

    def test_old_branch_does_not_undo_a_later_handover(self):
        self.plugin("alpha", OFF)
        head = self.commit()
        self.repo.git("checkout", "-q", "-b", "later", self.base)
        self.owners(alpha=[owner("carol", 30)], beta=[owner("bob", BOB)])
        base = self.commit()
        self.assertEqual(len(check(self.repo, base, head, ALICE, MAINTAINER)), 1)
        self.assertEqual(check(self.repo, base, head, 30, MAINTAINER), [])

    def test_commented_out_setting_is_ignored(self):
        self.plugin("alpha", "class P { // static final boolean agentFixes = false;\n }")
        self.assertEqual(self.problems(STRANGER), [])

    def test_unreadable_setting_is_reported(self):
        self.plugin("alpha", "class P { static final boolean agentFixes = !true; }")
        self.assertIn("static final boolean agentFixes = false;", self.problems(ALICE)[0])

    def test_broken_owners_file_is_reported(self):
        for text in ("[]", '{"alpha": []}', '{"alpha": [{"login": "alice"}]}', "{", '{"alpha": [], "alpha": []}'):
            (self.root / OWNERS_FILE).write_text(text)
            self.assertEqual(len(self.problems(MAINTAINER)), 1, text)

    def test_unknown_folder_is_reported(self):
        self.owners(alpha=[owner("alice", ALICE)], beta=[owner("bob", BOB)], typo=[owner("bob", BOB)])
        self.assertIn("typo", self.problems(MAINTAINER)[0])


if __name__ == "__main__":
    unittest.main()

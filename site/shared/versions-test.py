#!/usr/bin/env python3
"""Tests of versions.py. Each builds a small site in a git repository of its own, in a temporary directory, and runs the
script there as the workflow does. check.sh runs them; by hand: shared/versions-test.py"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "versions.py"
CONFIG = """\
# versions:begin
# versions:end
module:
  mounts:
    # version-mounts:begin
    # version-mounts:end
"""


class VersionsTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.repository = Path(work.name)
        self.site = self.repository / "site"
        (self.site / "shared").mkdir(parents=True)
        shutil.copy(SCRIPT, self.site / "shared")
        (self.site / "content").mkdir()
        (self.site / "content" / "_index.md").write_text("first\n")
        (self.site / "hugo.yaml").write_text(CONFIG)
        self.git("init", "--quiet", "--initial-branch=main")

    def git(self, *arguments):
        # Nothing of the user's own git configuration: no signing, no hooks, no identity.
        environment = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
        environment |= {"GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_SYSTEM": os.devnull}
        identity = ["-c", "user.name=test", "-c", "user.email=test@example.invalid"]
        subprocess.run(["git", "-C", self.repository, *identity, *arguments], check=True, capture_output=True, env=environment)

    def commit(self, *tags):
        self.git("add", "--all")
        self.git("commit", "--quiet", "--allow-empty", "--message=x")
        for tag in tags:
            self.git("tag", tag)

    def run_script(self, *arguments, ref=""):
        environment = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")} | {"GITHUB_REF": ref}
        command = [sys.executable, self.site / "shared" / "versions.py", *arguments]
        return subprocess.run(command, capture_output=True, text=True, env=environment)

    def passes(self, *arguments, ref=""):
        done = self.run_script(*arguments, ref=ref)
        self.assertEqual(done.returncode, 0, done.stderr)

    def fails(self, expected, *arguments, ref=""):
        done = self.run_script(*arguments, ref=ref)
        self.assertNotEqual(done.returncode, 0, done.stdout)
        self.assertIn(expected, done.stderr)

    def patches(self):
        return {v["name"]: v["patch"] for v in json.loads((self.site / "versions" / "versions.json").read_text())}

    def test_a_release_deploys_on_its_tag(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        self.passes("labels", ref="refs/tags/v1.0.0")
        self.passes("check")
        self.assertEqual(self.patches(), {"v1.0": "1.0.0"})

    def test_a_patch_needs_no_cut(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        self.commit("v1.0.1")
        self.passes("labels", ref="refs/tags/v1.0.1")
        self.assertEqual(self.patches(), {"v1.0": "1.0.1"})

    def test_a_new_minor_keeps_the_older_one(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        (self.site / "content" / "_index.md").write_text("second\n")
        self.passes("cut", "1.1.0")
        self.commit("v1.1.0")
        self.passes("labels", ref="refs/tags/v1.1.0")
        self.assertEqual(self.patches(), {"v1.1": "1.1.0", "v1.0": "1.0.0"})
        self.assertEqual((self.site / "versions" / "v1.0" / "content" / "_index.md").read_text(), "first\n")

    def test_a_prerelease_tag_after_a_release_is_not_the_newest(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        self.commit("v1.1.0-rc1")
        self.passes("labels", ref="refs/heads/main")
        self.assertEqual(self.patches(), {"v1.0": "1.0.0"})

    def test_a_run_for_a_prerelease_tag_stops(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        self.commit("v1.1.0-rc1")
        self.fails("v1.1.0-rc1 is a prerelease", "labels", ref="refs/tags/v1.1.0-rc1")

    def test_a_prerelease_of_the_first_release_is_not_that_release(self):
        self.passes("cut", "1.0.0")
        self.commit("v0.9.0", "v1.0.0-rc1")
        self.fails("there is no tag v1.0.0 yet", "labels", ref="refs/heads/main")
        self.fails("v1.0.0-rc1 is a prerelease", "labels", ref="refs/tags/v1.0.0-rc1")

    def test_a_prerelease_is_never_cut(self):
        self.fails("is not a release X.Y.Z", "cut", "1.0.0-rc1")

    def test_a_tag_without_its_docs_stops(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        self.commit("v1.1.0")
        self.fails("the docs do not know v1.1.0", "labels", ref="refs/tags/v1.1.0")

    def test_a_patch_of_an_older_minor_stops(self):
        self.passes("cut", "1.0.0")
        self.commit("v1.0.0")
        self.git("branch", "older")
        self.passes("cut", "1.1.0")
        self.commit("v1.1.0")
        self.git("checkout", "--quiet", "older")
        self.commit("v1.0.1")
        self.fails("v1.0.1 is a patch of an older minor", "labels", ref="refs/tags/v1.0.1")


if __name__ == "__main__":
    unittest.main()

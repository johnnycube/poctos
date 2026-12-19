#!/usr/bin/env python3
"""Tests of check-release.py on repositories made for them. By hand: tools/check_release_test.py"""
import importlib.util
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in the checkout
SPEC = importlib.util.spec_from_file_location("check_release", Path(__file__).with_name("check-release.py"))
check = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check)


class CheckReleaseTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.repo, self.library = Path(folder.name, "poctos"), Path(folder.name, "talos-kmp")
        self.commit(self.library, {"build.gradle.kts": 'version = "0.5.0"\n'})
        self.git(self.library, "tag", "v0.5.0")
        self.commit(self.repo, {check.BUILD_FILE: self.build("0.9.0", 9)})
        self.git(self.repo, "tag", "v0.9.0")
        self.commit(self.repo, {
            check.BUILD_FILE: self.build("1.0.0", 10),
            "docs/releases/v1.0.0.md": "poctos 1.0.0\n",
            ".github/talos-kmp-ref": "v0.5.0\n",
            "gradle/libs.versions.toml": '[versions]\ntalos-kmp = "0.5.0" # the tag\n',
        })

    @staticmethod
    def build(name, code):
        return f'android {{\n        versionCode = {code}\n        versionName = "{name}"\n}}\n'

    @staticmethod
    def git(repo, *arguments):
        subprocess.run(
            ["git", "-C", str(repo), "-c", "user.name=Test", "-c", "user.email=test@example.org", "-c", "commit.gpgSign=false",
             "-c", "tag.gpgSign=false", "-c", "core.hooksPath=/dev/null", *arguments],
            check=True, capture_output=True,
        )

    def commit(self, repo, files):
        if not repo.exists():
            repo.mkdir()
            self.git(repo, "init", "-q")
        for name, text in files.items():
            file = repo / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(text, encoding="utf-8")
        self.git(repo, "add", "-A")
        self.git(repo, "commit", "-q", "-m", "A step")

    def wrong(self, tag="v1.0.0"):
        return check.problems(self.repo, self.library, tag)[0]

    def assert_wrong(self, part, tag="v1.0.0"):
        wrong = self.wrong(tag)
        self.assertEqual(1, len(wrong), wrong)
        self.assertIn(part, wrong[0])

    def test_a_commit_that_fits_passes(self):
        self.assertEqual([], self.wrong())

    def test_the_tag_has_three_numbers(self):
        for tag in ("1.0.0", "v1.0", "v1.0.0-rc1", "v1.0.0\n", ""):
            self.assert_wrong("looks like v1.2.3", tag)

    def test_a_tag_that_exists_is_not_made_again(self):
        self.git(self.repo, "tag", "v1.0.0")
        self.assert_wrong("exists already")

    def test_the_notes_are_there_in_the_commit(self):
        self.commit(self.repo, {"docs/releases/v1.0.0.md": " \n"})
        (self.repo / "docs/releases/v1.0.0.md").write_text("written, not committed", encoding="utf-8")
        self.assert_wrong("docs/releases/v1.0.0.md is missing or empty")

    def test_the_name_is_the_tags(self):
        self.commit(self.repo, {check.BUILD_FILE: self.build("1.0.1", 10)})
        self.assert_wrong("versionName in app-android/build.gradle.kts is 1.0.1, not 1.0.0")

    def test_the_code_is_higher_than_the_last(self):
        for code in (9, 8):
            self.commit(self.repo, {check.BUILD_FILE: self.build("1.0.0", code)})
            self.assert_wrong("is not higher than 9, the one of v0.9.0")

    def test_the_highest_code_counts_not_the_newest_tag(self):
        self.commit(self.repo, {check.BUILD_FILE: self.build("0.10.0", 12)})
        self.git(self.repo, "tag", "v0.10.0")
        self.commit(self.repo, {check.BUILD_FILE: self.build("1.0.0", 11)})
        self.assert_wrong("is not higher than 12, the one of v0.10.0")

    def test_a_clone_without_tags_says_so(self):
        self.git(self.repo, "tag", "-d", "v0.9.0")
        wrong, found = check.problems(self.repo, self.library, "v1.0.0")
        self.assertEqual([], wrong)
        self.assertIn("no release tag in this clone", found[0])

    def test_the_library_is_named_by_one_release_tag(self):
        for text in ("main\n", "v0.5.0\nv0.4.0\n", ""):
            self.commit(self.repo, {".github/talos-kmp-ref": text})
            self.assert_wrong("must hold one talos-kmp release tag")

    def test_an_unreleased_library_is_refused(self):
        self.commit(self.repo, {".github/talos-kmp-dev-ref": "0" * 40 + "\n"})
        self.assert_wrong("talos-kmp-dev-ref names an unreleased talos-kmp")

    def test_the_catalog_names_the_same_library(self):
        self.commit(self.repo, {"gradle/libs.versions.toml": '[versions]\ntalos-kmp = "0.4.0"\n'})
        self.assert_wrong("gradle/libs.versions.toml is 0.4.0, not 0.5.0")

    def test_the_library_stands_at_its_tag(self):
        self.commit(self.library, {"more.txt": "after the tag"})
        self.assert_wrong("does not stand at its tag v0.5.0")

    def test_the_library_says_the_version_of_its_tag(self):
        self.commit(self.library, {"build.gradle.kts": 'version = "0.6.0-dev"\n'})
        self.git(self.library, "tag", "-f", "v0.5.0")
        self.assert_wrong("does not say version 0.5.0")


if __name__ == "__main__":
    unittest.main()

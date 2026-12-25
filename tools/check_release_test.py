#!/usr/bin/env python3
"""Tests of check-release.py on repositories made for them. By hand: tools/check_release_test.py"""
import importlib.util
import struct
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in the checkout
SPEC = importlib.util.spec_from_file_location("check_release", Path(__file__).with_name("check-release.py"))
check = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check)


LISTING = "fastlane/metadata/android/en-US"


def png(width, height):
    """The start of a PNG of that size, as far as the check reads it."""
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sII", 13, b"IHDR", width, height) + b"\x08\x02\0\0\0"


class CheckReleaseTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.repo = Path(folder.name, "poctos")
        self.commit(self.repo, {check.BUILD_FILE: self.build("0.9.0", 9)})
        self.git(self.repo, "tag", "v0.9.0")
        self.commit(self.repo, {
            check.BUILD_FILE: self.build("1.0.0", 10),
            "docs/releases/v1.0.0.md": "poctos 1.0.0\n",
            "gradle/libs.versions.toml": '[versions]\ntalos-kmp = "0.5.0" # from Maven Central\n',
            "gradle.properties": "org.gradle.caching=true\n",
            "fastlane/metadata/android/en-US/changelogs/10.txt": "What 1.0.0 changes.\n",
            f"{LISTING}/title.txt": "poctos\n",
            f"{LISTING}/short_description.txt": "Talos Linux on your phone\n",
            f"{LISTING}/full_description.txt": "What the app does.\n",
            f"{LISTING}/images/featureGraphic.png": png(1024, 500),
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
            file.write_bytes(text if isinstance(text, bytes) else text.encode("utf-8"))
        self.git(repo, "add", "-A")
        self.git(repo, "commit", "-q", "-m", "A step")

    def wrong(self, tag="v1.0.0"):
        return check.problems(self.repo, tag)[0]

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
        wrong, found = check.problems(self.repo, "v1.0.0")
        self.assertEqual([], wrong)
        self.assertIn("no release tag in this clone", found[0])

    def test_the_library_is_a_release(self):
        for text in ('talos-kmp = "0.6.0-SNAPSHOT"\n', 'talos-kmp = "0.5"\n', 'talos-kmp = "0.5.0"\ntalos-kmp = "0.4.0"\n', ""):
            self.commit(self.repo, {"gradle/libs.versions.toml": "[versions]\n" + text})
            self.assert_wrong("not one release like 1.2.3")

    def test_the_library_is_not_taken_from_a_checkout(self):
        for text in (
            "taloskmp.local=../talos-kmp\n",
            "org.gradle.caching=true\n  taloskmp.local : ../talos-kmp\n",
            "taloskmp.local ../talos-kmp\n",
            "taloskmp.local:../talos-kmp\n",
            "\ttaloskmp.local\n",
        ):
            self.commit(self.repo, {"gradle.properties": text})
            self.assert_wrong("gradle.properties sets taloskmp.local")

    def test_a_commented_switch_or_another_key_is_no_switch(self):
        for text in ("# taloskmp.local=../talos-kmp\n", "! taloskmp.local=../talos-kmp\n", "taloskmp.localx=1\n"):
            self.commit(self.repo, {"gradle.properties": text})
            self.assertEqual([], self.wrong())

    def test_the_changelog_of_the_code_is_written(self):
        changelog = "fastlane/metadata/android/en-US/changelogs/10.txt"
        for text, part in ((" \n", "is missing or empty"), ("PLACEHOLDER for 1.0.0\n", "is still the placeholder"),
                           ("x" * 501, "has 501 characters")):
            self.commit(self.repo, {changelog: text})
            self.assert_wrong(f"{changelog} {part}")
        self.commit(self.repo, {changelog: "x" * 500 + "\n"})
        self.assertEqual([], self.wrong())

    def test_the_messages_name_no_single_store(self):
        self.git(self.repo, "rm", "-q", "fastlane/metadata/android/en-US/changelogs/10.txt")
        self.git(self.repo, "commit", "-q", "-m", "A step")
        self.assert_wrong("the stores show it")

    def test_the_texts_of_the_listing_fit_the_stores(self):
        for name, most in (("title", 30), ("short_description", 80), ("full_description", 4000)):
            path = f"{LISTING}/{name}.txt"
            for text, part in (("\u00e4" * (most + 1), f"has {most + 1} characters; the stores take {most}"), (" \n", "is missing or empty")):
                self.commit(self.repo, {path: text})
                self.assert_wrong(f"{path} {part}")
            self.commit(self.repo, {path: "\u00e4" * most + "\n"})
            self.assertEqual([], self.wrong())

    def test_the_feature_graphic_has_the_size_google_play_asks_for(self):
        path = f"{LISTING}/images/featureGraphic.png"
        for data, part in ((png(500, 1024), "is 500 x 1024, not 1024 x 500"), (b"\xff\xd8\xff\xe0 a JPEG", "is no PNG"), (b"", "is no PNG")):
            self.commit(self.repo, {path: data})
            self.assert_wrong(f"{path} {part}")
        self.git(self.repo, "rm", "-q", path)
        self.git(self.repo, "commit", "-q", "-m", "A step")
        self.assert_wrong(f"{path} is missing")

    def test_fdroid_deletes_no_line_outside_the_signing_block(self):
        kept = (
            "android {\n    versionCode = 10\n    versionName = \"1.0.0\"\n"
            "    signingConfigs {\n        create(\"release\") {\n            keyAlias = \"poctos\"\n        }\n    }\n"
            "    buildTypes {\n        release {\n            if (key != null) signingConfig = signingConfigs.getByName(\"release\")\n"
            "        }\n        create(\"minified\") {\n            this.signingConfig = signingConfigs.getByName(\"debug\")\n"
            "            // signingConfig = signingConfigs.getByName(\"debug\")\n        }\n    }\n}\n"
        )
        self.commit(self.repo, {check.BUILD_FILE: kept})
        self.assertEqual([], self.wrong())
        for line in ('signingConfig = signingConfigs.getByName("debug")', "signingConfig signingConfigs.debug",
                     "buildTypes.release.signingConfig = null", "x = android.signingConfigs.debug"):
            self.commit(self.repo, {check.BUILD_FILE: kept.replace("    buildTypes {\n", f"    {line}\n    buildTypes {{\n")})
            self.assert_wrong("F-Droid's build server deletes line 9 of app-android/build.gradle.kts")

    def test_fdroid_deletes_no_line_in_any_build_file(self):
        for path in ("build.gradle.kts", "data-db/build.gradle.kts", "legacy/build.gradle"):
            self.commit(self.repo, {path: "android {\n    signingConfig = signingConfigs.debug\n}\n"})
            self.assert_wrong(f"F-Droid's build server deletes line 2 of {path}")
            self.commit(self.repo, {path: "// none\n"})
        self.commit(self.repo, {"docs/build.gradle.kts.md": "    signingConfig = signingConfigs.debug\n"})
        self.assertEqual([], self.wrong())


if __name__ == "__main__":
    unittest.main()

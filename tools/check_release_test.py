#!/usr/bin/env python3
"""Tests of check-release.py on repositories and keys made for them. By hand: tools/check_release_test.py"""
import contextlib
import importlib.util
import io
import re
import struct
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.dont_write_bytecode = True  # no __pycache__ in the checkout
SPEC = importlib.util.spec_from_file_location("check_release", Path(__file__).with_name("check-release.py"))
check = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check)
KNOWN_PLAY = check.PLAY_SIGNERS_SHA256  # what this repository knows; the tests put others in its place


PRINT = ":".join(["AB"] * 32)
PLAY, SECOND_PLAY = ":".join(["12"] * 32), ":".join(["34"] * 32)
LISTING = "fastlane/metadata/android/en-US"


def png(width, height):
    """The start of a PNG of that size, as far as the check reads it."""
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sII", 13, b"IHDR", width, height) + b"\x08\x02\0\0\0"


class CheckReleaseTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.know_play()  # whatever this repository knows
        self.repo = Path(folder.name, "poctos")
        self.key = self.make_key(Path(folder.name, "key"))
        self.commit(self.repo, {check.BUILD_FILE: self.build("0.9.0", 9)})
        self.git(self.repo, "tag", "v0.9.0")
        self.commit(self.repo, {
            check.BUILD_FILE: self.build("1.0.0", 10),
            "docs/releases/v1.0.0.md": "poctos 1.0.0\n",
            check.CATALOG: '[versions]\ntalos-kmp = "1.0.0"   # from Maven Central\n',
            check.SUMS: self.sums("1.0.0"),
            check.PROPERTIES: "org.gradle.caching=true\n",
            check.SIGNERS: self.signer(self.key),
            **{path: f"The certificate is {PRINT}.\n" for path in check.FINGERPRINT_FILES},
            "fastlane/metadata/android/en-US/changelogs/10.txt": "What 1.0.0 changes.\n",
            f"{LISTING}/title.txt": "poctos\n",
            f"{LISTING}/short_description.txt": "Talos Linux on your phone\n",
            f"{LISTING}/full_description.txt": "What the app does.\n",
            f"{LISTING}/images/featureGraphic.png": png(1024, 500),
        })

    @staticmethod
    def make_key(file):
        subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "test", "-f", str(file)], check=True)
        return file

    @staticmethod
    def signer(key):
        return 'maintainer namespaces="git" ' + key.with_suffix(".pub").read_text(encoding="utf-8")

    @staticmethod
    def sums(version):
        return f'<component group="io.github.johnnycube" name="talos-kmp-client-jvm" version="{version}">\n'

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
        self.git(repo, "update-ref", check.MAIN, "HEAD")

    def tag(self, name="v1.0.0", key=None):
        self.git(self.repo, "-c", "gpg.format=ssh", "-c", f"user.signingKey={key or self.key}", "tag", "-s", name, "-m", name)

    def wrong(self, tag="v1.0.0", tagged=False):
        return check.problems(self.repo, tag, tagged)[0]

    def assert_wrong(self, part, tag="v1.0.0", tagged=False):
        wrong = self.wrong(tag, tagged)
        self.assertEqual(1, len(wrong), wrong)
        self.assertIn(part, wrong[0])

    def run_main(self, *arguments):
        """(the exit code, what it prints)"""
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            return check.main(list(arguments), self.repo), out.getvalue()

    def test_the_exit_code_says_whether_it_fits(self):
        code, said = self.run_main("v1.0.0")
        self.assertEqual(0, code)
        self.assertIn("OK: HEAD can be tagged v1.0.0.", said)
        code, said = self.run_main("--tagged", "v1.0.0")
        self.assertEqual(1, code)
        self.assertIn("WRONG: The tag v1.0.0 does not exist", said)
        self.git(self.repo, "tag", "-a", "v1.0.0", "-m", "annotated, not signed")
        code, said = self.run_main("--tagged", "v1.0.0")
        self.assertEqual(1, code)
        self.assertNotIn("OK:", said)
        self.git(self.repo, "tag", "-d", "v1.0.0")
        self.tag()
        code, said = self.run_main("--tagged", "v1.0.0")
        self.assertEqual(0, code)
        self.assertIn("OK: v1.0.0 can be released.", said)

    def test_other_arguments_are_refused(self):
        self.tag()
        for arguments in ((), ("--tagged",), ("v1.0.0", "--tagged"), ("--tagged", "v1.0.0", "v1.0.0"), ("--Tagged", "v1.0.0")):
            code, said = self.run_main(*arguments)
            self.assertEqual(1, code, arguments)
            self.assertNotIn("OK:", said)

    def test_a_commit_that_fits_passes(self):
        self.assertEqual([], self.wrong())

    def test_the_tag_has_three_numbers(self):
        for tag in ("1.0.0", "v1.0", "v1.0.0-rc1", "v1.0.0\n", "v\u0661.\u0662.\u0663", ""):
            self.assert_wrong("looks like v1.2.3", tag)

    def test_a_tag_that_exists_is_not_made_again(self):
        self.git(self.repo, "tag", "v1.0.0")
        self.assert_wrong("exists already")

    def test_a_signed_tag_of_head_passes(self):
        self.tag()
        self.assertEqual([], self.wrong(tagged=True))

    def test_a_tagged_release_needs_its_tag(self):
        self.assert_wrong("does not exist in this clone", tagged=True)

    def test_a_tag_without_a_signature_is_refused(self):
        self.git(self.repo, "tag", "v1.0.0")
        self.assert_wrong("bare name of a commit", tagged=True)
        self.git(self.repo, "tag", "-f", "-a", "v1.0.0", "-m", "annotated, not signed")
        self.assert_wrong("no good signature", tagged=True)

    def test_a_tag_signed_by_another_key_is_refused(self):
        self.tag(key=self.make_key(self.key.with_name("other")))
        self.assert_wrong("no good signature", tagged=True)

    def test_a_key_that_only_the_tagged_commit_lists_is_refused(self):
        other = self.make_key(self.key.with_name("other"))
        self.commit(self.repo, {check.SIGNERS: self.signer(other)})
        self.git(self.repo, "update-ref", check.MAIN, "HEAD~1")
        self.tag(key=other)
        wrong = self.wrong(tagged=True)
        self.assertTrue(any("no good signature" in line for line in wrong), wrong)

    def test_a_key_taken_out_on_main_signs_no_older_commit(self):
        self.tag()
        self.commit(self.repo, {check.SIGNERS: self.signer(self.make_key(self.key.with_name("other")))})
        self.git(self.repo, "checkout", "-q", "v1.0.0")
        self.assert_wrong("no good signature", tagged=True)

    def test_without_signers_on_main_no_tag_is_good(self):
        (self.repo / check.SIGNERS).unlink()
        self.commit(self.repo, {})
        self.tag()
        self.assert_wrong("is missing on origin/main", tagged=True)

    def test_a_signed_tag_under_another_name_is_refused(self):
        self.tag("v0.9.9")
        self.git(self.repo, "update-ref", "refs/tags/v1.0.0", "refs/tags/v0.9.9")
        self.git(self.repo, "tag", "-d", "v0.9.9")
        self.assertIn("The tag v1.0.0 is named v0.9.9 inside.", self.wrong(tagged=True))

    def test_the_tag_names_head(self):
        self.tag()
        self.commit(self.repo, {"README.md": "later\n"})
        self.assert_wrong("does not name HEAD", tagged=True)

    def test_the_commit_is_on_main(self):
        self.git(self.repo, "update-ref", check.MAIN, "HEAD~1")
        self.assert_wrong("no commit of origin/main")
        self.git(self.repo, "update-ref", "-d", check.MAIN)
        self.assert_wrong("no commit of origin/main")

    def test_a_release_can_be_an_older_commit_of_main(self):
        self.tag()
        self.commit(self.repo, {"README.md": "later\n"})
        self.git(self.repo, "checkout", "-q", "v1.0.0")
        self.assertEqual([], self.wrong(tagged=True))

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
        for versions in (["main"], ["1.0"], ["1.0.0", "0.5.0"], ["1.1.0-SNAPSHOT"], ["v1.0.0"], ["\u0661.\u0662.\u0663"], []):
            self.commit(self.repo, {check.CATALOG: "[versions]\n" + "".join(f'talos-kmp = "{it}"\n' for it in versions)})
            self.assert_wrong("not one release like 1.2.3")

    def test_the_library_has_sums_in_its_version(self):
        for text in (self.sums("0.5.0"), self.sums("1x0.0"), ""):
            self.commit(self.repo, {check.SUMS: text})
            self.assert_wrong("has no sum of talos-kmp 1.0.0")

    def test_the_library_is_not_taken_from_a_checkout(self):
        for text in ("taloskmp.local=../talos-kmp\n", "org.gradle.caching=true\n  taloskmp.local : ../talos-kmp\n",
                     "taloskmp.local ../talos-kmp\n", "\ttaloskmp.local\t../talos-kmp\n", "taloskmp.local\n", "taloskmp.local",
                     "taloskmp.local=x\\", "taloskmp.local\\", "a=b\ntaloskmp.\\\nlocal=x\\",
                     "taloskmp\\.local=../talos-kmp\n", "taloskmp.loc\\u0061l=../talos-kmp\n", "taloskmp.\\\n  local=../talos-kmp\n",
                     "# a comment \\\ntaloskmp.local=../talos-kmp\n", "a=b\r\ntaloskmp.local=../talos-kmp\r\n",
                     "systemProp.org.gradle.project.taloskmp.local=../talos-kmp\n"):
            self.commit(self.repo, {check.PROPERTIES: text})
            self.assert_wrong("gradle.properties sets taloskmp.local")
        for text in ("# taloskmp.local=../talos-kmp\n", "! taloskmp.local ../talos-kmp\n", "taloskmp.locality=1\n",
                     "a=taloskmp.local=../talos-kmp\n", "a=b \\\n  taloskmp.local=../talos-kmp\n"):
            self.commit(self.repo, {check.PROPERTIES: text})
            self.assertEqual([], self.wrong(), text)

    def test_the_fingerprint_is_the_same_everywhere(self):
        for path in check.FINGERPRINT_FILES:
            self.commit(self.repo, {path: f"The certificate is CD:{PRINT[3:]}.\n"})
            self.assert_wrong("not the same everywhere: AB:AB:AB:AB... in")
            self.commit(self.repo, {path: "It is not said here.\n"})
            self.assert_wrong(f"{path} does not give the fingerprint")
            self.commit(self.repo, {path: f"In small letters {PRINT.lower()}.\n"})
            self.assertEqual([], self.wrong())

    def test_the_fingerprint_without_colons_is_the_same_too(self):
        """As apksigner prints it and F-Droid wants it, beside the form with colons or alone."""
        plain = PRINT.replace(":", "").lower()
        for path in check.FINGERPRINT_FILES:
            for text in (f"AllowedAPKSigningKeys: cd{plain[2:]}\n", f"{PRINT}, or `cd{plain[2:]}`\n"):
                self.commit(self.repo, {path: text})
                self.assert_wrong("not the same everywhere: AB:AB:AB:AB... in")
            for text in (f"AllowedAPKSigningKeys: {plain} # a comment\n", f"sha256: cd{plain[2:]}\ncertificate: {PRINT}\n"):
                self.commit(self.repo, {path: text})
                self.assertEqual([], self.wrong(), text)
        self.assertIn("docs/fdroid/io.github.johnnycube.poctos.yml", check.FINGERPRINT_FILES)

    def know_play(self, *certificates):
        known = mock.patch.object(check, "PLAY_SIGNERS_SHA256", certificates)
        known.start()
        self.addCleanup(known.stop)

    def test_a_certificate_of_google_play_is_refused_while_none_is_known(self):
        for path in check.CHANNEL_FILES:
            self.commit(self.repo, {path: f"{PRINT}, and from Google Play {PLAY}.\n"})
            self.assert_wrong("not the same everywhere: 12:12:12:12... in")
            self.commit(self.repo, {path: f"{PRINT}\n"})

    def test_the_known_certificates_of_google_play_are_in_every_document(self):
        self.know_play(PLAY, SECOND_PLAY.replace(":", "").lower())
        both = f"{PRINT}, and from Google Play {PLAY.replace(':', '').lower()} or {SECOND_PLAY}.\n"
        self.commit(self.repo, {path: both for path in check.CHANNEL_FILES})
        self.assertEqual([], self.wrong())
        for path in check.CHANNEL_FILES:
            for text, part in ((f"{PRINT} and {PLAY}\n", f"{path} does not give the certificate 34:34:34:34... of Google Play"),
                               (f"{PLAY} and {SECOND_PLAY}\n", f"{path} does not give the fingerprint of the release certificate"),
                               (f"{both} CD:{PRINT[3:]}\n", "not the same everywhere: AB:AB:AB:AB... in")):
                self.commit(self.repo, {path: text})
                self.assert_wrong(part)
            self.commit(self.repo, {path: both})

    def test_what_is_about_the_release_key_names_no_certificate_of_google_play(self):
        self.know_play(PLAY)
        self.commit(self.repo, {path: f"{PRINT} and {PLAY}\n" for path in check.CHANNEL_FILES})
        for path in check.RELEASE_KEY_FILES:
            for text in (f"{PRINT} and {PLAY}\n", f"{PLAY}\n"):
                self.commit(self.repo, {path: text})
                self.assert_wrong(f"{path} gives a certificate of Google Play")
            self.commit(self.repo, {path: f"{PRINT}\n"})

    def test_the_certificates_of_google_play_are_those_of_no_other_key(self):
        self.know_play(PLAY)
        self.commit(self.repo, {path: f"{PRINT} and {PLAY}\n" for path in check.CHANNEL_FILES})
        self.commit(self.repo, {check.UPLOAD_KEY_FILE: f'UPLOAD_SIGNER_SHA256 = "{SECOND_PLAY}"\n'})
        self.assertEqual([], self.wrong())
        self.commit(self.repo, {check.UPLOAD_KEY_FILE: f'UPLOAD_SIGNER_SHA256 = "{PLAY}"\n'})
        self.assert_wrong("names the upload certificate")
        self.commit(self.repo, {check.UPLOAD_KEY_FILE: 'UPLOAD_SIGNER_SHA256 = ""\n'})
        self.know_play(PLAY, PRINT)
        self.assertIn("tools/sign-release.py gives a certificate of Google Play; it is about the release key alone.", self.wrong())

    def test_a_certificate_of_google_play_is_a_fingerprint(self):
        for certificates in ((PLAY[:-3],), (PLAY, ""), PLAY):
            self.know_play(*certificates)
            self.assert_wrong("is no SHA-256 fingerprint")

    def test_this_repository_has_the_places_that_are_looked_at(self):
        root = Path(__file__).resolve().parent.parent
        self.assertEqual([], [path for path in (*check.FINGERPRINT_FILES, check.UPLOAD_KEY_FILE) if not (root / path).is_file()])

    def test_this_repository_gives_the_certificates_it_knows(self):
        """In the working tree, so before the commit that changes one of them."""
        root = Path(__file__).resolve().parent.parent
        texts = {path: (root / path).read_text(encoding="utf-8") for path in (*check.FINGERPRINT_FILES, check.UPLOAD_KEY_FILE)}
        play = check.fingerprints(" ".join(KNOWN_PLAY))
        self.assertEqual(len(KNOWN_PLAY), len(play))
        release = check.fingerprints(texts["tools/sign-release.py"])
        self.assertEqual(1, len(release))
        for path in check.CHANNEL_FILES:
            self.assertEqual(release | play, check.fingerprints(texts[path]), path)
        self.assertFalse(check.fingerprints(texts[check.UPLOAD_KEY_FILE]) & (release | play))
        # The home page shows the first one of the install page that has neither colons nor capitals.
        shown = re.search(r"\b[0-9a-f]{64}\b", texts["site/content/docs/install.md"])
        self.assertEqual(release, check.fingerprints(shown[0]))

    def test_the_changelog_of_the_code_is_written(self):
        changelog = "fastlane/metadata/android/en-US/changelogs/10.txt"
        for text, part in ((" \n", "is missing or empty"), ("PLACEHOLDER for 1.0.0\n", "is still the placeholder"),
                           ("x" * 501, "has 501 characters")):
            self.commit(self.repo, {changelog: text})
            self.assert_wrong(f"{changelog} {part}")
        self.commit(self.repo, {changelog: "x" * 500 + "\n"})
        self.assertEqual([], self.wrong())

    def test_the_messages_name_no_single_store(self):
        (self.repo / "fastlane/metadata/android/en-US/changelogs/10.txt").unlink()
        self.commit(self.repo, {})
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
        (self.repo / path).unlink()
        self.commit(self.repo, {})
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

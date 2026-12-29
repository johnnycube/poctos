#!/usr/bin/env python3
"""Tests of scripts/release.sh with the tools of this checkout, and with keys, a repository, a GitHub, an OpenBao and a Google Play made here.

  scripts/release_scripts_test.py    they need what tools/sign_bundle_test.py needs, bash, and /dev/shm in memory

The scripts and tools run as copies in the test's repository, in which only the two certificates are other ones. In the place of bao stands
this file itself, in the place of gh and mise the files of tools/. No test has a setting, a home folder or a key of whoever runs it.
"""
import json
import os
import resource
import sys
import time
from pathlib import Path


def fake_bao(folder, arguments):
    """What bao says, from bao.json. It notes what it was asked, and what lay in memory then."""
    with (folder / "bao.txt").open("a", encoding="utf-8") as calls:
        calls.write(json.dumps([arguments, sorted(file.name for file in Path(os.environ["XDG_RUNTIME_DIR"]).rglob("*") if file.is_file())]) + "\n")
    state = json.loads((folder / "bao.json").read_text(encoding="utf-8"))
    assert os.environ["BAO_ADDR"] == "https://bao.example.org"
    # A crash leaves no memory in a file.
    assert resource.getrlimit(resource.RLIMIT_CORE) == (0, 0)
    if arguments == ["token", "lookup"]:
        print(f"id    {state['token']}")
        return 0 if state["login"] else 2
    assert arguments[:2] == ["kv", "get"] and arguments[3] == "-format=json" and arguments[2].startswith("-mount="), arguments
    path = f"{arguments[2].removeprefix('-mount=')}/{arguments[4]}"
    if (folder / "wait-fetch").exists():
        (folder / "waiting").touch()
        while (folder / "wait-fetch").exists():
            time.sleep(0.05)
    if path in state["denied"]:
        print("Code: 403. Errors:\n\n* 1 error occurred:\n\t* permission denied", file=sys.stderr)
        return 2
    if path not in state["entries"]:
        print(f"No value found at {path.replace('/', '/data/', 1)}", file=sys.stderr)
        return 2
    print(json.dumps({"data": {"data": state["entries"][path], "metadata": {}}}))
    return 0


if Path(sys.argv[0]).name == "bao":
    sys.exit(fake_bao(Path(sys.argv[0]).resolve().parent, sys.argv[1:]))

import base64  # noqa: E402
import fcntl  # noqa: E402
import re  # noqa: E402
import shutil  # noqa: E402
import signal  # noqa: E402
import subprocess  # noqa: E402
import tempfile  # noqa: E402
import unittest  # noqa: E402

sys.dont_write_bytecode = True  # no __pycache__ in the checkout
ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
import sign_bundle_test as bundles  # noqa: E402

base = bundles.base
RELEASE, UPLOAD, ACCOUNT = "kv/projects/poctos/android", "kv/projects/poctos/play-upload-key", "kv/projects/poctos/play-service-account"
TOKEN, PRIVATE = "a token for nothing", "a private key for nothing"
SIGNED = "build/signing/v1.0.0/poctos-1.0.0.apk"
BUNDLE = "build/play/v1.0.0/poctos-1.0.0.aab"


class ScriptFixture(bundles.BundleFixture):
    pinned = True

    def add_files(self):
        super().add_files()
        for folder in ("scripts", "tools"):
            shutil.copytree(ROOT / folder, self.repo / folder, ignore=shutil.ignore_patterns("__pycache__", "*_test.py"))
        self.replace("tools/sign-release.py", base.sign.EXPECTED_SIGNER_SHA256, self.certificate)
        self.set_constant("tools/sign-release.py", "NO_PLAY_BUNDLE", self.no_play_bundle)
        self.set_constant("tools/sign-bundle.py", "UPLOAD_SIGNER_SHA256", self.upload if self.pinned else "")
        # What these two look at has tests of its own.
        self.replace("tools/check-release.py", "def main(", "def problems(repo, tag, tagged=False):\n    return [], ['not looked at here']\n\n\ndef main(")
        (self.repo / "tools/check-library-signatures.py").write_text("#!/bin/sh\n", encoding="utf-8")
        changelog = self.repo / "fastlane/metadata/android/en-US/changelogs/10.txt"
        changelog.parent.mkdir(parents=True)
        changelog.write_text("What is new\n", encoding="utf-8")
        listing = changelog.parent.parent
        (listing / "images/phoneScreenshots").mkdir(parents=True)
        for name in ("title.txt", "images/icon.png", "images/phoneScreenshots/1.png", "images/alt-texts.txt"):
            (listing / name).write_text("What the store shows\n", encoding="utf-8")

    def replace(self, name, old, new):
        file = self.repo / name
        text = file.read_text(encoding="utf-8")
        self.assertIn(old, text)
        file.write_text(text.replace(old, new), encoding="utf-8")

    def set_constant(self, name, constant, value):
        """Whatever this repository has there."""
        file = self.repo / name
        text, count = re.subn(f'^{constant} = ".*"$', f'{constant} = "{value}"', file.read_text(encoding="utf-8"), flags=re.MULTILINE)
        self.assertEqual(1, count, constant)
        file.write_text(text, encoding="utf-8")

    def setUp(self):
        super().setUp()
        bao = self.folder / "bao"
        shutil.copy(__file__, bao)
        bao.chmod(0o700)
        memory = tempfile.TemporaryDirectory(dir="/dev/shm")
        self.addCleanup(memory.cleanup)
        self.memory = Path(memory.name)
        self.home = self.folder / "home"
        self.home.mkdir()
        self.environment = {
            "PATH": os.environ["PATH"], "HOME": str(self.home), "XDG_RUNTIME_DIR": str(self.memory), "BAO_ADDR": "https://bao.example.org",
            "ANDROID_HOME": str(base.SDK), "JAVA_HOME": os.environ.get("JAVA_HOME", ""), "FAKE_GITHUB": str(self.github),
            "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1", "POCTOS_WAIT_SECONDS": "0",
        }
        self.bao = {"login": True, "token": TOKEN, "denied": [], "entries": {
            RELEASE: self.entry("test.jks", self.certificate, "poctos"), UPLOAD: self.entry("upload.p12", self.upload, "poctos-upload")}}

    def entry(self, keystore, certificate, alias):
        return {"keystore_p12_base64": base64.b64encode((self.shared / keystore).read_bytes()).decode(), "keystore_password": base.PASSWORD,
                "keystore_type": "PKCS12", "key_alias": alias, "certificate_sha256": certificate}

    def add_account(self):
        self.bao["entries"][ACCOUNT] = {"json": json.dumps({"type": "service_account", "private_key": PRIVATE})}

    def start(self, *arguments, command=("scripts/release.sh",)):
        (self.folder / "bao.json").write_text(json.dumps(self.bao), encoding="utf-8")
        return subprocess.Popen([*command, *arguments], cwd=self.repo, env=self.environment, text=True, stdin=subprocess.PIPE,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT)

    def end(self, process, answer=""):
        said, _ = process.communicate(answer, timeout=120)
        self.assertEqual([], list(self.memory.iterdir()), said)
        for secret in (base.PASSWORD, TOKEN, PRIVATE, self.bao["entries"][RELEASE]["keystore_p12_base64"][:40]):
            self.assertNotIn(secret, said)
        return process.returncode, said

    def release(self, *arguments, answer="", command=("scripts/release.sh",)):
        code, said = self.end(self.start(*arguments, command=command), answer)
        self.assertEqual(0, code, said)
        return said

    def assert_stops(self, part, *arguments, answer="", command=("scripts/release.sh",)):
        code, said = self.end(self.start(*arguments, command=command), answer)
        self.assertNotEqual(0, code, said)
        self.assertIn(part, said)
        return said

    def lines(self, name):
        file = self.folder / name
        return [json.loads(line) for line in file.read_text(encoding="utf-8").splitlines()] if file.exists() else []

    def loaded(self):
        """The entries that were read, in their order. Nothing else lay in memory at any of these times."""
        self.assertEqual([[]] * len(self.lines("bao.txt")), [files for _, files in self.lines("bao.txt")])
        return [call[4] for call, _ in self.lines("bao.txt") if call[0] == "kv"]

    def assert_public(self, public=True):
        self.assertEqual(public, not self.load()["draft"])
        if public:
            self.assertEqual({base.SIGNED, base.CHECKSUM, base.SBOM}, set(self.remote()))


class ReleaseScriptTest(ScriptFixture):
    def test_signs_both_and_stops(self):
        said = self.release("v1.0.0")
        self.assertIn("nothing is public", said)
        # The hint names both ways, so that nobody copies the draft and means production.
        self.assertIn("With --production the bundle goes straight to production, for everybody once Google has reviewed it:\n"
                      "  scripts/release.sh publish v1.0.0 --production\n", said)
        self.assertIn("only a draft on the track internal, or uploaded by hand:\n  scripts/release.sh publish v1.0.0\n", said)
        self.assertTrue((self.repo / SIGNED).is_file())
        self.assertTrue((self.repo / BUNDLE).is_file())
        self.assert_public(False)
        self.assertNotIn("STOPPED", said)
        self.assertEqual(2, said.count("Not signed yet: "))
        self.assertEqual(["projects/poctos/android", "projects/poctos/play-upload-key"], self.loaded())
        # Once more loads no key.
        kept = (self.repo / SIGNED).read_bytes(), (self.repo / BUNDLE).read_bytes()
        self.release("v1.0.0")
        self.assertEqual(2, len(self.loaded()))
        self.assertEqual(kept, ((self.repo / SIGNED).read_bytes(), (self.repo / BUNDLE).read_bytes()))

    def test_publishes_by_hand_without_a_service_account(self):
        self.release("sign", "v1.0.0")
        said = self.assert_stops("Nothing was published", "publish", "v1.0.0", answer="no\n")
        self.assertIn(str(self.repo / BUNDLE), said)
        self.assert_public(False)
        self.release("publish", "v1.0.0", answer="yes\n")
        self.assert_public()
        self.assertEqual([], self.lines("fastlane.txt"))
        # Neither signing key was needed for it.
        self.assertNotIn("projects/poctos/android", self.loaded()[2:])
        # Once more asks nothing and changes nothing.
        self.assertIn("Uploaded before: by hand", self.release("v1.0.0", "--publish"))

    def test_publishes_through_the_service_account(self):
        self.add_account()
        self.environment.update(BAO_TOKEN=TOKEN, VAULT_TOKEN=TOKEN, GH_TOKEN="x", MISE_GITHUB_TOKEN="x", ANY_SECRET="x",
                                POCTOS_RELEASE_KEYSTORE="/nowhere", LANG="C.UTF-8")
        said = self.release("v1.0.0", "--publish")
        self.assertLess(said.index("== Google Play"), said.index("== GitHub"))
        self.assert_public()
        install, supply = self.lines("fastlane.txt")
        self.assertEqual({}, install["secrets"])
        self.assertEqual(["bundle", "install", "--quiet"], install["command"])
        for step in (install, supply):
            self.assertEqual([], [name for name in step["environment"] if re.search("BAO|VAULT|TOKEN|SECRET|POCTOS|GH_|ANDROID|FAKE", name)])
            self.assertLessEqual({"HOME", "PATH", "LANG", "BUNDLE_GEMFILE", "FASTLANE_OPT_OUT_USAGE"}, set(step["environment"]))
        # The account alone: neither signing key is there.
        self.assertEqual(["account.json"], list(supply["secrets"]))
        self.assertIn(PRIVATE, supply["secrets"]["account.json"])
        self.assertEqual(["en-US/changelogs/10.txt", "en-US/images/alt-texts.txt", "en-US/title.txt"], supply["listing"])
        options = self.options(supply)
        self.assertFalse([name for name in options if name.startswith("--skip")])
        self.assertEqual(("internal", "draft", str(self.repo / BUNDLE), "1.0.0", base.sign.APPLICATION),
                         tuple(options[f"--{name}"] for name in ("track", "release_status", "aab", "version_name", "package_name")))
        self.assertIn("Uploaded before: as a draft, track internal", self.release("publish", "v1.0.0"))
        self.assertEqual(2, len(self.lines("fastlane.txt")))

    @staticmethod
    def options(supply):
        return dict(zip(supply["command"][4::2], supply["command"][5::2]))

    def test_the_listing_alone(self):
        self.add_account()
        # The listing is that of the tag, whatever main has by now.
        title = self.repo / "fastlane/metadata/android/en-US/title.txt"
        title.write_text("Later\n", encoding="utf-8")
        self.git("commit", "-q", "-a", "-m", "Another title")
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        said = self.release("v1.0.0", "--listing")
        self.assertIn("  en-US/images/icon.png\n  en-US/images/phoneScreenshots/1.png\n  en-US/title.txt\nNothing was sent.", said)
        self.assertIn("scripts/release.sh publish v1.0.0 --listing --track internal", said)
        self.assertEqual([], self.lines("fastlane.txt") + self.lines("bao.txt"))
        for answer in ("", "y\n"):
            self.assert_stops("Nothing was sent", "publish", "v1.0.0", "--listing", answer=answer)
        self.assertEqual([], self.lines("fastlane.txt"))

        said = self.release("publish", "v1.0.0", "--listing", "--track", "production", answer="yes\n")
        self.assertIn("No bundle was sent, and no release was changed", said)
        _, supply = self.lines("fastlane.txt")
        listing = self.repo / "build/play/v1.0.0/listing/fastlane/metadata/android"
        account = self.options(supply).pop("--json_key")
        self.assertEqual({
            "--package_name": base.sign.APPLICATION, "--json_key": account, "--track": "production", "--metadata_path": str(listing),
            "--sync_image_upload": "true", "--version_code": "10", "--skip_upload_aab": "true", "--skip_upload_apk": "true",
            "--skip_upload_changelogs": "true"}, self.options(supply))
        self.assertEqual("What the store shows\n", (listing / "en-US/title.txt").read_text(encoding="utf-8"))
        # The service account alone was loaded, and the release is as it was.
        self.assertEqual(["account.json"], list(supply["secrets"]))
        self.assertEqual({"projects/poctos/play-service-account"}, set(self.loaded()))
        self.assertFalse((self.repo / BUNDLE).with_name("uploaded").exists())
        self.assertFalse((self.repo / SIGNED).exists())
        self.assert_public(False)

    def test_the_listing_goes_through_the_service_account_only(self):
        self.assert_stops("no service account for Google Play, so nothing was sent", "publish", "v1.0.0", "--listing", answer="yes\n")
        self.add_account()
        (self.folder / "refuse").touch()
        self.assert_stops("Google Play did not take the listing", "v1.0.0", "--publish", "--listing", answer="yes\n")
        self.save(tag_object="0" * 40)
        self.assert_stops("is another tag on GitHub", "publish", "v1.0.0", "--listing", answer="yes\n")
        self.assertEqual(2, len(self.lines("fastlane.txt")))

    def test_what_google_refuses_is_not_published_on_github(self):
        self.add_account()
        (self.folder / "refuse").touch()
        self.assert_stops("The upload failed", "v1.0.0", "--publish")
        self.assert_public(False)
        # It goes on from there, or by hand.
        self.assertIn("by hand", self.release("publish", "v1.0.0", "--by-hand", answer="yes\n") + (self.repo / BUNDLE).with_name("uploaded").read_text())
        self.assert_public()

    def test_production_is_asked_for(self):
        self.add_account()
        self.release("sign", "v1.0.0")
        for track in ("production", "Production"):
            self.assert_stops("Nothing was published", "publish", "v1.0.0", "--track", track, answer="y\n")
        self.assertEqual([], self.lines("fastlane.txt"))
        self.release("publish", "v1.0.0", "--track", "production", answer="yes\n")
        supply = self.lines("fastlane.txt")[1]
        self.assertIn("production", supply["command"])
        self.assertEqual("draft", self.options(supply)["--release_status"])
        self.assertIn("as a draft, track production", (self.repo / BUNDLE).with_name("uploaded").read_text(encoding="utf-8"))

    def test_a_full_release_on_production(self):
        self.add_account()
        self.release("sign", "v1.0.0")
        for answer in ("", "y\n", "no\n"):
            said = self.assert_stops("STOPPED: Nothing was published.", "publish", "v1.0.0", "--production", answer=answer)
            self.assertIn("This is no draft: the bundle goes to production as a full release. Google reviews it, and after the review shows it to "
                          "everybody without another click, unless managed publishing is on in the Play Console. Type yes: ", said)
        self.assertEqual([], self.lines("fastlane.txt"))
        self.assertFalse((self.repo / BUNDLE).with_name("uploaded").exists())
        self.assert_public(False)

        said = self.release("publish", "v1.0.0", "--production", answer="yes\n")
        self.assertEqual(1, said.count("Type yes: "))
        self.assertLess(said.index("as a full release on the track production"), said.index("== GitHub"))
        self.assertNotIn("as a draft", said)
        self.assert_public()
        _, supply = self.lines("fastlane.txt")
        options = self.options(supply)
        account = options.pop("--json_key")
        self.assertEqual({
            "--package_name": base.sign.APPLICATION, "--track": "production", "--sync_image_upload": "true",
            "--metadata_path": str(self.repo / "build/play/v1.0.0/listing/fastlane/metadata/android"), "--aab": str(self.repo / BUNDLE),
            "--version_name": "1.0.0", "--release_status": "completed"}, options)
        self.assertTrue(account.endswith("/account.json"))
        self.assertEqual(["account.json"], list(supply["secrets"]))
        # Once more asks nothing, sends nothing, and has nothing to say about a promotion.
        said = self.release("publish", "v1.0.0", "--production")
        self.assertIn("Uploaded before: as a full release, track production", said)
        self.assertNotIn("changed nothing", said)
        self.assertEqual(2, len(self.lines("fastlane.txt")))

    def test_a_full_release_in_one_go(self):
        self.add_account()
        (self.folder / "refuse").touch()
        self.assert_stops("The upload failed", "v1.0.0", "--publish", "--production", answer="yes\n")
        self.assertFalse((self.repo / BUNDLE).with_name("uploaded").exists())
        self.assert_public(False)
        (self.folder / "refuse").unlink()
        self.release("v1.0.0", "--publish", "--production", "--only", "play", answer="yes\n")
        self.assertEqual("completed", self.options(self.lines("fastlane.txt")[-1])["--release_status"])
        self.assert_public(False)

    def test_production_comes_too_late_for_a_bundle_that_is_there(self):
        self.add_account()
        self.release("sign", "v1.0.0")
        self.release("publish", "v1.0.0", "--only", "play")
        note = (self.repo / BUNDLE).with_name("uploaded")
        kept = note.read_text(encoding="utf-8")
        said = self.release("publish", "v1.0.0", "--production")
        self.assertIn("Uploaded before: as a draft, track internal", said)
        self.assertIn("--production changed nothing on Google Play", said)
        self.assertIn("Promote release, Production", said)
        self.assertNotIn("Type yes", said)
        self.assertEqual(2, len(self.lines("fastlane.txt")))
        self.assertEqual(kept, note.read_text(encoding="utf-8"))
        self.assert_public()
        # Without the flag nothing is said of it.
        self.assertNotIn("--production", self.release("publish", "v1.0.0"))

    def test_a_full_release_needs_the_service_account(self):
        self.release("sign", "v1.0.0")
        said = self.assert_stops("--production needs it. Nothing was published.", "publish", "v1.0.0", "--production", answer="yes\n")
        self.assertNotIn("Type yes", said)
        self.assert_public(False)

    def test_an_account_that_cannot_be_read_is_not_a_missing_one(self):
        self.release("sign", "v1.0.0")
        self.bao["denied"] = [ACCOUNT]
        self.assert_stops("did not say whether there is a service account", "publish", "v1.0.0", answer="yes\n")
        self.bao.update(denied=[])
        self.bao["entries"][ACCOUNT] = {"json": f'{{"type": "other", "private_key": "{PRIVATE}"}}'}
        self.assert_stops("is not the JSON file of a service account", "publish", "v1.0.0")
        self.assert_public(False)

    def test_nothing_is_published_before_both_are_signed(self):
        self.release("sign", "v1.0.0", "--only", "github")
        self.assert_stops("The bundle is not ready", "publish", "v1.0.0", answer="yes\n")
        self.assert_public(False)
        shutil.rmtree(self.repo / "build")
        self.release("sign", "v1.0.0", "--only", "play")
        self.assert_stops("The APK is not ready", "publish", "v1.0.0", answer="yes\n")
        self.assert_public(False)

    def test_one_module_alone(self):
        self.release("v1.0.0", "--only", "github", "--publish")
        self.assert_public()
        self.assertEqual(["projects/poctos/android"], self.loaded())
        self.assertFalse((self.repo / "build/play").exists())
        # The bundle is gone from the release, and comes from the workflow run.
        self.make_draft()
        self.publish()
        self.assertIn("come from the workflow run", self.release("sign", "v1.0.0", "--only", "play"))
        self.assertTrue((self.repo / BUNDLE).is_file())

    def test_no_login(self):
        self.bao["login"] = False
        self.assertIn("bao login -method=oidc", self.assert_stops("no valid login", "v1.0.0"))
        self.assertNotIn("example.org", self.assert_stops("no valid login", "v1.0.0"))
        for name in ("BAO_SKIP_VERIFY", "VAULT_SKIP_VERIFY", "BAO_AGENT_ADDR", "VAULT_AGENT_ADDR"):
            self.environment[name] = "1"
            self.assert_stops(f"{name} is set", "v1.0.0")
            del self.environment[name]
        self.environment["BAO_ADDR"] = "http://bao.example.org"
        self.assert_stops("does not begin with https", "v1.0.0")
        del self.environment["BAO_ADDR"]
        self.assert_stops("BAO_ADDR is not set", "v1.0.0")
        self.assertFalse((self.repo / SIGNED).exists())

    def test_the_entry_and_the_key_belong_together(self):
        entries = self.bao["entries"]
        good = dict(entries[RELEASE])
        for changes, part in (({"certificate_sha256": "00" * 32}, "does not have the certificate that the entry names"),
                              (self.entry("other.jks", self.other_certificate, "poctos"), "is not the release key that this repository names"),
                              ({"keystore_password": "another"}, "does not open"), ({"keystore_p12_base64": "%"}, "is no base64"),
                              ({"key_alias": ""}, "lacks key_alias"), ({"key_alias": "-x"}, "is no plain name"),
                              ({"keystore_type": "JKS"}, "is not PKCS12")):
            entries[RELEASE] = {**good, **changes}
            self.assert_stops(part, "sign", "v1.0.0")
        entries[RELEASE] = good
        other = bundles.make_upload_keystore(self.shared / "second.p12")
        entries[UPLOAD] = self.entry("second.p12", other, "poctos-upload")
        self.assert_stops("is not the upload key that this repository names", "sign", "v1.0.0")
        del entries[UPLOAD]
        self.assert_stops("No value found", "sign", "v1.0.0")
        self.assertFalse((self.repo / BUNDLE).exists())

    def interrupt(self, where, number, held, *arguments):
        """Sends a signal while a program stands still at [where], with the files [held] in memory."""
        (self.folder / where).touch()
        process = self.start(*arguments)
        end = time.monotonic() + 60
        while not (self.folder / "waiting").exists() and process.poll() is None and time.monotonic() < end:
            time.sleep(0.05)
        self.assertEqual(held, sorted(file.name for file in self.memory.rglob("*") if file.is_file()))
        self.assertEqual([0o700], [folder.stat().st_mode & 0o777 for folder in self.memory.iterdir()])
        process.send_signal(number)
        (self.folder / "waiting").unlink()
        (self.folder / where).unlink()
        code, _ = self.end(process)
        self.assertEqual(128 + number, code)
        self.assert_public(False)

    def test_a_signal_takes_the_secret_away(self):
        self.add_account()
        # While the key comes, and while a key lies there.
        self.interrupt("wait-fetch", signal.SIGTERM, [], "sign", "v1.0.0")
        self.assertFalse((self.repo / SIGNED).exists())
        self.interrupt("wait-check", signal.SIGTERM, ["key.p12", "key.p12.password"], "sign", "v1.0.0", "--only", "play")
        self.release("sign", "v1.0.0")
        for number in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP):
            with self.subTest(signal=number):
                self.interrupt("wait-upload", number, ["account.json"], "publish", "v1.0.0")

    def test_one_run_at_a_time(self):
        lock = self.repo / "build/release.lock"
        lock.parent.mkdir()
        with lock.open("w", encoding="utf-8") as held:
            fcntl.flock(held, fcntl.LOCK_EX)
            self.assert_stops("Another run", "v1.0.0")
        self.assertFalse((self.github / "calls.txt").exists())
        self.release("check", "v1.0.0")

    def test_a_disk_is_refused(self):
        disk = tempfile.TemporaryDirectory(dir=ROOT)
        self.addCleanup(disk.cleanup)
        kind = subprocess.run(["stat", "-f", "-c", "%T", disk.name], check=True, capture_output=True, text=True).stdout.strip()
        if kind == "tmpfs":
            self.skipTest("The checkout is in memory.")
        self.environment["XDG_RUNTIME_DIR"] = disk.name
        self.assert_stops("--allow-disk", "sign", "v1.0.0")
        self.release("sign", "v1.0.0", "--allow-disk")
        self.assertEqual([], list(Path(disk.name).iterdir()))

    def test_keys_of_this_computer(self):
        self.environment.update(POCTOS_RELEASE_KEYSTORE=str(self.shared / "test.jks"))
        settings = self.home / ".config/poctos/release.env"
        settings.parent.mkdir(parents=True)
        settings.write_text(f"# Where they are\nPOCTOS_PLAY_UPLOAD_KEYSTORE={self.shared / 'upload.p12'}\n", encoding="utf-8")
        self.release("v1.0.0", "--local", "--publish", answer="yes\n")
        self.assert_public()
        self.assertEqual([], self.lines("bao.txt"))
        self.assertTrue((self.shared / "test.jks").is_file())

    def test_the_settings_file(self):
        settings = self.home / ".config/poctos/release.env"
        settings.parent.mkdir(parents=True)
        address = self.environment.pop("BAO_ADDR")
        settings.write_text(f"BAO_ADDR=\"{address}\"\r\nPOCTOS_BAO_MOUNT='other'\nPOCTOS_BAO_RELEASE_PATH=a/b", encoding="utf-8", newline="")
        self.bao["entries"]["other/a/b"] = self.bao["entries"][RELEASE]
        self.release("sign", "v1.0.0", "--only", "github")
        self.assertEqual(["a/b"], self.loaded())
        settings.write_text(f"\nPOCTOS_RELEASE_KEYSTORE_PASSWORD={base.PASSWORD}\n", encoding="utf-8")
        self.assert_stops("Line 2 of", "v1.0.0")

    def test_waits_for_the_build(self):
        releases = self.state["releases"]
        self.save(releases=[], run="77", after_run=releases)
        self.assertIn("Waiting for GitHub to build v1.0.0, run 77", self.release("check", "v1.0.0"))
        self.assertEqual([], self.lines("bao.txt"))
        self.save(releases=[], run="77", after_run=[])
        self.assert_stops("The run 77 did not succeed", "v1.0.0")
        self.save(run=None)
        self.assert_stops("Is the tag pushed?", "v1.0.0")
        self.save(releases=releases, secrets=["ANY"])
        self.assert_stops("GitHub holds a secret", "v1.0.0")

    def test_makes_the_tag_after_a_yes(self):
        for name, value in (("user.name", "Test"), ("user.email", "test@example.org"), ("gpg.format", "ssh"), ("user.signingKey", str(self.shared / "ssh"))):
            self.git("config", name, value)
        self.git("branch", "-M", "main")
        self.git("tag", "-d", self.tag)
        self.assert_stops("Not tagged", "v1.0.0", "--tag", answer="\n")
        self.assertEqual("", self.git("tag", "--list"))
        self.assertEqual("", self.git("ls-remote", "origin", "refs/tags/*"))
        # The tag that GitHub is asked for is another object than the new one, so it stops there: after the push.
        said = self.assert_stops("is another tag on GitHub", "v1.0.0", "--tag", answer="yes\n")
        self.assertIn("A step", said)
        self.assertIn("refs/tags/v1.0.0", self.git("ls-remote", "origin", "refs/tags/*"))

    def test_a_rehearsal(self):
        self.assert_stops("The tag v1.0.0 exists", "v1.0.0", "--head")
        self.gradlew()
        self.assertIn("NOT A RELEASE", self.release("v1.0.0", "--head"))
        self.assertEqual(1, len(list((self.repo / "build/play/rehearsal").glob("*-rehearsal-*.aab"))))

    def test_a_trace_is_refused(self):
        self.assert_stops("Not with set -x", "v1.0.0", command=("bash", "-x", "scripts/release.sh"))
        self.assertEqual([], self.lines("bao.txt"))

    def test_other_arguments_are_refused(self):
        for arguments, part in (((), "Which version?"), (("1.0.0",), "looks like v1.2.3"), (("v1.0.0-rc1",), "looks like v1.2.3"),
                                (("v1.0.0", "v1.0.1"), "One version at a time"), (("v1.0.0", "--no"), "There is no option --no"),
                                (("v1.0.0", "--only", "all"), "--only takes"), (("v1.0.0", "--only"), "--only takes"),
                                (("v1.0.0", "--track", "a b"), "--track takes"), (("check", "sign", "v1.0.0"), "One stage at a time"),
                                (("sign", "v1.0.0", "--publish"), "go without a stage"), (("v1.0.0", "--head", "--publish"), "goes alone"),
                                *(((*more, "v1.0.0", "--listing"), "--listing goes alone or with publish") for more in (
                                    ("--tag",), ("--only", "github"), ("--only", "play"), ("--by-hand",), ("--local",), ("sign",), ("check",))),
                                *((("publish", "v1.0.0", "--production", *more), "--production goes without --track") for more in (
                                    ("--track", "internal"), ("--track", "production"), ("--by-hand",), ("--local",), ("--listing",),
                                    ("--only", "github"))),
                                *(((*more, "--production"), "--production goes with publish") for more in (
                                    ("v1.0.0",), ("check", "v1.0.0"), ("sign", "v1.0.0"), ("v1.0.0", "--head"))),
                                (("v1.0.0", "--listing", "--head"), "--listing goes alone or with publish")):
            self.assert_stops(part, *arguments)
        self.assertIn("Stages:", self.release("--help"))
        # Not one of them got as far as the lock, or to GitHub.
        self.assertFalse((self.repo / "build").exists())
        self.assertFalse((self.github / "calls.txt").exists())
        self.environment["OSTYPE"] = "darwin25"
        self.assert_stops("runs on Linux", "v1.0.0")


class NoPlayBundleTest(ScriptFixture):
    """While release.yml builds no bundle for Google Play."""

    no_play_bundle = "The bundle comes later."

    def test_google_play_is_left_out(self):
        said = self.release("v1.0.0")
        self.assertIn("Google Play is left out: The bundle comes later.", said)
        self.assertIn("built poctos-1.0.0.cdx.json too", said.replace("It ", ""))
        self.assertFalse((self.repo / "build/play").exists())
        self.assertEqual(["projects/poctos/android"], self.loaded())
        self.assertIn("is left out", self.release("publish", "v1.0.0"))
        self.assert_public()
        self.assertEqual([], self.lines("fastlane.txt"))

    def test_the_play_half_alone_stops(self):
        for arguments in (("v1.0.0", "--only", "play"), ("publish", "v1.0.0", "--only", "play"), ("v1.0.0", "--head"),
                          ("publish", "v1.0.0", "--listing"), ("publish", "v1.0.0", "--production")):
            self.assert_stops("STOPPED: The bundle comes later.", *arguments)
        self.assertEqual([], self.lines("bao.txt"))

    def test_a_bundle_does_not_belong_there(self):
        self.add(base.BUNDLE, b"a bundle")
        self.save()
        self.assert_stops(f"what does not belong there: {base.BUNDLE}", "v1.0.0")


class ThisRepositoryTest(unittest.TestCase):
    def test_the_workflow_builds_the_bundle_or_the_tools_know_that_it_does_not(self):
        workflow, build = ((ROOT / name).read_text(encoding="utf-8") for name in (".github/workflows/release.yml", "app-android/build.gradle.kts"))
        said = bundles.tool.release.NO_PLAY_BUNDLE
        self.assertEqual(not said, "-unsigned.aab" in workflow)
        self.assertEqual(not said, '"playBundle"' in build)


class FirstUploadTest(ScriptFixture):
    """While the repository names no upload certificate."""

    pinned = False

    def test_the_upload_key_is_confirmed(self):
        said = self.assert_stops("was not confirmed", "sign", "v1.0.0", "--only", "play", answer="no\n")
        self.assertIn(bundles.tool.colons(self.upload), said)
        self.release("sign", "v1.0.0", "--only", "play", answer="yes\n")
        self.assertIn("that you confirmed when it was signed", self.release("publish", "v1.0.0", "--only", "play", answer="yes\n"))


if __name__ == "__main__":
    unittest.main()

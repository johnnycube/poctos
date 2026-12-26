#!/usr/bin/env python3
"""Tests of sign-release.py with a key, a small APK, a repository and a folder in the place of GitHub's release, all made here.

  tools/sign_release_test.py                                 all tests; they need git, ssh-keygen, a JDK and ANDROID_HOME
  POCTOS_UNSIGNED_APK=<file> tools/sign_release_test.py      the same with a real unsigned APK, built with assembleRelease

In the place of gh stands this file itself: called as gh, it answers from the folder and never asks GitHub. The tests name it by its
whole path, so the real gh is never found in its place, and no test knows the release key or a setting that names it. Nor does git
read the settings of whoever runs the tests. sign_bundle_test.py and scripts/release_scripts_test.py use the same repository and GitHub.
"""
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

NOT_REACHED = 7


def fake_gh(folder, arguments):
    """What gh does with these arguments, on state.json and the files of [folder]."""
    state_file = folder / "state.json"
    state = json.loads(state_file.read_text(encoding="utf-8"))
    with (folder / "calls.txt").open("a", encoding="utf-8") as calls:
        calls.write(json.dumps(arguments) + "\n")
    before, after = state["fail_before"], state["fail_after"]
    draft = state["releases"][0] if state["releases"] else None

    def change(name, action):
        """Changes the release, unless the test wants the connection to break before it or behind it."""
        if name == before:
            return NOT_REACHED
        action()
        for step, what, value in state["meanwhile"]:
            if step == name:
                somebody_else(what, value)
        state_file.write_text(json.dumps(state), encoding="utf-8")
        return NOT_REACHED if name == after else 0

    def somebody_else(what, value):
        """What another person does on GitHub right behind that change."""
        if what == "adds":
            draft["assets"].append({"id": 99, "name": value, "state": "uploaded"})
        elif what == "publishes":
            draft["draft"] = False
        else:
            assert what == "moves the tag", what
            state["tag_object"] = value

    def answer(value):
        print(json.dumps(value))
        return 0

    if arguments == ["--version"]:
        print(f"gh version {state['gh']} (2026-01-01)\nhttps://github.com/cli/cli/releases/tag/v{state['gh']}")
        return 0
    if arguments[:2] == ["release", "view"]:
        return 0 if draft else 1
    if arguments[:2] == ["run", "list"]:
        assert arguments[arguments.index("--branch") + 1] == state["tag"], arguments
        if state["run"]:
            print(state["run"])
        return 0
    if arguments[:2] == ["run", "watch"]:
        assert arguments[2] == state["run"] and "--exit-status" in arguments, arguments
        # The run ends, and has made the draft or has failed.
        state["releases"] = state["after_run"]
        state_file.write_text(json.dumps(state), encoding="utf-8")
        return 0 if state["releases"] else 1
    if arguments[:2] == ["release", "upload"]:
        _, _, tag, file, *rest = arguments
        assert rest == ["--repo", "johnnycube/poctos"] and tag == draft["tag_name"], arguments
        assert all(asset["name"] != Path(file).name for asset in draft["assets"]), f"{file} is there already"

        def add():
            identity = max((asset["id"] for asset in draft["assets"]), default=0) + 1
            shutil.copy(file, folder / str(identity))
            draft["assets"].append({"id": identity, "name": Path(file).name, "state": "uploaded"})
        return change(f"upload {Path(file).name}", add)
    if arguments[:2] == ["release", "edit"]:
        assert arguments[2:] == [draft["tag_name"], "--repo", "johnnycube/poctos", "--draft=false", "--verify-tag"], arguments
        return change("publish", lambda: draft.update(draft=False))
    if arguments[:2] == ["attestation", "verify"]:
        options = dict(zip(arguments[3:-1:2], arguments[4:-1:2]))
        assert arguments[-1] == "--deny-self-hosted-runners", arguments
        assert options["--repo"] == "johnnycube/poctos", arguments
        assert options["--signer-workflow"] == "johnnycube/poctos/.github/workflows/release.yml", arguments
        attested = [hashlib.sha256(Path(arguments[2]).read_bytes()).hexdigest(), options["--source-ref"], options["--source-digest"]]
        return 0 if attested in state["attested"] else 1
    assert arguments[0] == "api", arguments
    path = arguments[-1].removeprefix("repos/johnnycube/poctos/")
    if path.startswith("actions/artifacts/"):
        sys.stdout.buffer.write((folder / f"{path.split('/')[2]}.zip").read_bytes())
        return 0
    if path.startswith("releases/assets/"):
        asset = next(it for it in draft["assets"] if str(it["id"]) == path.rsplit("/", 1)[1])
        if "DELETE" in arguments:
            return change(f"delete {asset['name']}", lambda: draft["assets"].remove(asset))
        assert "Accept: application/octet-stream" in arguments and asset["state"] == "uploaded", arguments
        sys.stdout.buffer.write((folder / str(asset["id"])).read_bytes())
        return 0
    if path == f"git/ref/tags/{state['tag']}":
        return answer({"object": {"sha": state["tag_object"]}})
    assert arguments[1:3] == ["--paginate", "--slurp"], arguments
    # Two pages, as GitHub gives a long list.
    if path == "releases?per_page=100":
        return answer([[{"tag_name": "v0.4.0", "draft": False, "assets": []}], state["releases"]])
    if path == "actions/artifacts?name=unsigned&per_page=100":
        return answer([{"artifacts": state["artifacts"][:1]}, {"artifacts": state["artifacts"][1:]}])
    if path == "environments?per_page=100":
        return answer([{"environments": [{"name": name} for name in state["environments"]]}])
    if path == "actions/secrets?per_page=100":
        return answer([{"secrets": [{"name": name} for name in state["secrets"]]}])
    for name, secrets in state["environments"].items():
        if path == f"environments/{name.replace('/', '%2F')}/secrets?per_page=100":
            return answer([{"secrets": [{"name": secret} for secret in secrets]}])
    raise AssertionError(arguments)


if Path(sys.argv[0]).name == "gh":
    sys.exit(fake_gh(Path(os.environ["FAKE_GITHUB"]), sys.argv[1:]))

import contextlib  # noqa: E402
import importlib.util  # noqa: E402
import io  # noqa: E402
from unittest import mock  # noqa: E402

os.environ.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1")
sys.dont_write_bytecode = True  # no __pycache__ in the checkout
SPEC = importlib.util.spec_from_file_location("sign_release", Path(__file__).with_name("sign-release.py"))
sign = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(sign)

PASSWORD = "a password for nothing"
KEYSTORE, PASSWORD_FILE = "POCTOS_RELEASE_KEYSTORE", "POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE"
PASSWORD_ITSELF, KEY_ALIAS = "POCTOS_RELEASE_KEYSTORE_PASSWORD", "POCTOS_RELEASE_KEY_ALIAS"
BUNDLE = "poctos-1.0.0-unsigned.aab"
UNSIGNED, SUMS, SBOM = "poctos-1.0.0-unsigned.apk", "poctos-1.0.0-unsigned.sha256", "poctos-1.0.0.cdx.json"
SIGNED, CHECKSUM = "poctos-1.0.0.apk", "poctos-1.0.0.apk.sha256"
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/nowhere")
KEYTOOL = str(Path(os.environ["JAVA_HOME"], "bin", "keytool")) if os.environ.get("JAVA_HOME") else "keytool"


CODE = b"code" * 1000


def make_apk(file, package=sign.APPLICATION, version="1.0.0"):
    """A small APK as the build tools write it: a manifest, and a file that passes for code."""
    manifest = file.with_name("AndroidManifest.xml")
    manifest.write_text(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}" android:versionCode="10" '
                        f'android:versionName="{version}"><uses-sdk android:minSdkVersion="30"/><application android:hasCode="false"/></manifest>',
                        encoding="utf-8")
    platform = max(SDK.glob("platforms/android-*/android.jar"))
    subprocess.run([SDK / "build-tools" / sign.BUILD_TOOLS / "aapt2", "link", "--manifest", manifest, "-I", platform, "-o", file], check=True)
    with zipfile.ZipFile(file, "a", zipfile.ZIP_DEFLATED) as out:
        out.writestr("classes.dex", CODE)
    return file.read_bytes()


def make_keystore(file):
    """A keystore with its password file beside it, and the SHA-256 of its certificate. The key is an EC P-384 one, as the release key is."""
    password = Path(f"{file}.password")
    password.write_text(PASSWORD + "\n", encoding="utf-8")
    common = ["-storetype", "PKCS12", "-keystore", file, "-storepass:file", password, "-alias", "poctos"]
    subprocess.run([KEYTOOL, "-genkeypair", *common, "-keyalg", "EC", "-groupname", "secp384r1", "-dname", "CN=Test", "-validity", "2"],
                   check=True, capture_output=True)
    certificate = subprocess.run([KEYTOOL, "-exportcert", *common], check=True, capture_output=True).stdout
    return hashlib.sha256(certificate).hexdigest()


class Fixture(unittest.TestCase):
    """A key, a repository with a signed tag, and a draft with what the workflow built, for each test."""

    bundle = b"a bundle, of which signing the APK reads only the checksum"

    @classmethod
    def setUpClass(cls):
        folder = tempfile.TemporaryDirectory()
        cls.addClassCleanup(folder.cleanup)
        cls.shared = Path(folder.name)
        cls.certificate = make_keystore(cls.shared / "test.jks")
        cls.other_certificate = make_keystore(cls.shared / "other.jks")
        real = os.environ.get("POCTOS_UNSIGNED_APK")
        cls.apk = Path(real).read_bytes() if real else make_apk(cls.shared / "small.apk")
        cls.version = "1.0.0"
        if real:
            # The tests call it 1.0.0 whatever it says of itself, all but its version is checked as it is.
            badging = subprocess.run([SDK / "build-tools" / sign.BUILD_TOOLS / "aapt2", "dump", "badging", real], check=True,
                                     capture_output=True, text=True).stdout
            cls.version = badging.split("versionName='")[1].split("'")[0]
        for name in ("ssh", "foreign"):
            subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "test", "-f", cls.shared / name], check=True)

    # Whether the workflow builds a bundle, whatever this repository says of it.
    no_play_bundle = ""

    def setUp(self):
        said = mock.patch.object(sign, "NO_PLAY_BUNDLE", self.no_play_bundle)
        said.start()
        self.addCleanup(said.stop)
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.tag = f"v{self.version}"
        self.make_repository()
        self.make_draft()
        self.gh = self.folder / "gh"
        shutil.copy(__file__, self.gh)
        self.gh.chmod(0o700)
        os.environ["FAKE_GITHUB"] = str(self.github)
        self.settings = {KEYSTORE: str(self.shared / "test.jks"), "ANDROID_HOME": str(SDK), "JAVA_HOME": os.environ.get("JAVA_HOME", "")}

    def git(self, *arguments, key="ssh"):
        return subprocess.run(
            ["git", "-C", self.repo, "-c", "user.name=Test", "-c", "user.email=test@example.org", "-c", "commit.gpgSign=true",
             "-c", "tag.gpgSign=false", "-c", "core.hooksPath=/dev/null", "-c", "gpg.format=ssh", "-c", f"user.signingKey={self.shared / key}",
             *arguments], check=True, capture_output=True, text=True).stdout.strip()

    def signer(self, key):
        """The line of an allowed-signers file for a key."""
        return 'maintainer namespaces="git" ' + (self.shared / f"{key}.pub").read_text(encoding="utf-8")

    def make_repository(self):
        self.repo = self.folder / "poctos"
        subprocess.run(["git", "init", "-q", "--bare", self.folder / "origin.git"], check=True)
        subprocess.run(["git", "init", "-q", self.repo], check=True)
        signers = self.repo / sign.check.SIGNERS
        signers.parent.mkdir()
        signers.write_text(self.signer("ssh"), encoding="utf-8")
        self.local_signers = self.folder / "allowed_signers"
        self.local_signers.write_text(self.signer("ssh"), encoding="utf-8")
        self.git("config", "gpg.ssh.allowedSignersFile", str(self.local_signers))
        (self.repo / ".gitignore").write_text("build/\n", encoding="utf-8")
        self.add_files()
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "A step")
        self.git("remote", "add", "origin", str(self.folder / "origin.git"))
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        self.git("tag", "-s", self.tag, "-m", "a release")
        self.commit = self.git("rev-parse", "HEAD")

    def add_files(self):
        """What else a test needs in the commit that is tagged."""

    def file(self, name):
        """The name a file has in the version under test, which is another one with a real APK."""
        return name.replace("1.0.0", self.version)

    def make_draft(self, apk=None):
        """The draft as the workflow leaves it."""
        self.github = self.folder / "github"
        self.github.mkdir(exist_ok=True)
        apk, sbom = apk or self.apk, b'{"bomFormat": "CycloneDX"}\n'
        made = [(UNSIGNED, apk), *([] if self.no_play_bundle else [(BUNDLE, self.bundle)]), (SBOM, sbom)]
        sums = "".join(f"{hashlib.sha256(data).hexdigest()}  {self.file(name)}\n" for name, data in made).encode()
        self.state = {
            "tag": self.tag, "tag_object": self.git("rev-parse", f"refs/tags/{self.tag}"), "secrets": [], "environments": {"site": []},
            "gh": "2.67.0", "fail_before": None, "fail_after": None, "meanwhile": [],
            "run": None, "after_run": [], "artifacts": [],
            "attested": [[hashlib.sha256(data).hexdigest(), f"refs/tags/{self.tag}", self.commit] for _, data in made],
            "releases": [{"tag_name": self.tag, "draft": True, "prerelease": False, "assets": []}],
        }
        for name, data in (*made[:-1], (SUMS, sums), made[-1]):
            self.add(name, data)
        self.save()

    def add(self, name, data, state="uploaded"):
        assets = self.state["releases"][0]["assets"]
        identity = max((asset["id"] for asset in assets), default=0) + 1
        (self.github / str(identity)).write_bytes(data)
        assets.append({"id": identity, "name": self.file(name), "state": state})

    def save(self, **changes):
        self.state.update(changes)
        (self.github / "state.json").write_text(json.dumps(self.state), encoding="utf-8")

    def load(self):
        self.state = json.loads((self.github / "state.json").read_text(encoding="utf-8"))
        return self.state["releases"][0]

    def remote(self):
        """The files on the release that stands in GitHub's place."""
        return {asset["name"]: (self.github / str(asset["id"])).read_bytes() for asset in self.load()["assets"]}


class SignReleaseTest(Fixture):
    def sign(self, expected=None, publish=True, **how):
        """What it says; Stop when it stops."""
        said = []
        self.said = said
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            sign.sign_release(self.repo, self.tag, self.settings, sign.GitHub(str(self.gh)), expected or self.certificate, said.append, publish, **how)
        self.assertEqual("", out.getvalue())
        return "\n".join(said)

    def assert_stops(self, part, expected=None):
        """It stops for this reason, and the draft is as it was."""
        before = (self.github / "state.json").read_bytes()
        with self.assertRaises(sign.Stop) as stopped:
            self.sign(expected)
        self.assertIn(part, str(stopped.exception))
        self.assertNotIn(PASSWORD, str(stopped.exception) + "".join(self.said))
        self.assertEqual(before, (self.github / "state.json").read_bytes())

    def assert_published(self):
        """The release is public with exactly its three files, and the APK is the built one with the signature of the key."""
        remote = self.remote()
        self.assertFalse(self.load()["draft"])
        self.assertEqual({self.file(name) for name in (SIGNED, CHECKSUM, SBOM)}, set(remote))
        apk = remote[self.file(SIGNED)]
        self.assertEqual(f"{hashlib.sha256(apk).hexdigest()}  {self.file(SIGNED)}\n", remote[self.file(CHECKSUM)].decode())
        signed, unsigned = self.folder / "signed.apk", self.folder / "unsigned.apk"
        signed.write_bytes(apk)
        unsigned.write_bytes(self.apk)
        sign.Key(self.repo, self.settings).check_signed(signed, unsigned, self.version, self.certificate)
        self.assertFalse((self.repo / "build/signing" / self.tag).exists())

    def sign_elsewhere(self, apk, key="test.jks", *options):
        """[apk] with a signature, as another computer would make it."""
        one, two = self.folder / "in.apk", self.folder / "out.apk"
        one.write_bytes(apk)
        subprocess.run([SDK / "build-tools" / sign.BUILD_TOOLS / "apksigner", "sign", "--ks", self.shared / key, "--ks-pass",
                        f"file:{self.shared / key}.password", "--v1-signing-enabled", "false", "--v4-signing-enabled", "false",
                        "--alignment-preserved", "true", *options,
                        "--in", one, "--out", two], check=True, capture_output=True)
        return two.read_bytes()

    def test_signs_and_publishes(self):
        said = self.sign()
        self.assertIn(f"{self.tag} is public", said)
        self.assertNotIn(PASSWORD, said)
        self.assertNotIn(PASSWORD, (self.github / "calls.txt").read_text(encoding="utf-8"))
        self.assert_published()
        # Once more changes nothing.
        before = (self.github / "state.json").read_bytes()
        self.assertIn("public already", self.sign())
        self.assertEqual(before, (self.github / "state.json").read_bytes())

    def test_goes_on_after_every_interruption(self):
        steps = [f"upload {self.file(SIGNED)}", f"upload {self.file(CHECKSUM)}", f"delete {self.file(SUMS)}", f"delete {self.file(BUNDLE)}",
                 f"delete {self.file(UNSIGNED)}", "publish"]
        for step in steps:
            for when in ("fail_before", "fail_after"):
                with self.subTest(step=step, when=when):
                    self.make_draft()
                    self.save(**{when: step})
                    with self.assertRaises(sign.Stop):
                        self.sign()
                    release = self.load()
                    self.assertEqual(not (step == "publish" and when == "fail_after"), release["draft"])
                    self.save(fail_before=None, fail_after=None)
                    self.sign()
                    self.assert_published()

    def test_an_upload_that_was_cut_off_is_made_again(self):
        self.add(SIGNED, b"half of it", state="starter")
        self.save()
        self.sign()
        self.assert_published()

    def test_a_signed_apk_in_the_draft_is_checked(self):
        for data, part in ((self.sign_elsewhere(self.apk, "other.jks"), "not signed by the release key alone"),
                           (self.sign_elsewhere(self.apk, "test.jks", "--v1-signing-enabled", "true"), "not the APK that GitHub built"),
                           (self.sign_elsewhere(self.apk, "test.jks", "--v3-signing-enabled", "false"), "has no v3 signature"),
                           (self.sign_elsewhere(make_apk(self.folder / "x.apk", version="6.6.6")), "not the APK that GitHub built"),
                           (self.sign_elsewhere(self.apk, "test.jks", "--v2-signing-enabled", "false"), "has no v2 signature"),
                           (b"no APK", "does not verify")):
            self.make_draft()
            self.add(SIGNED, data)
            self.save()
            self.assert_stops(part)
        self.make_draft()
        self.add(SIGNED, self.sign_elsewhere(self.apk))
        self.save()
        self.assertIn("checked like a new one", self.sign())
        self.assert_published()

    def test_another_checksum_in_the_draft_is_not_replaced(self):
        self.add(SIGNED, self.sign_elsewhere(self.apk))
        self.add(CHECKSUM, b"0  poctos\n")
        self.save()
        self.assert_stops("is not the file made here")

    def test_the_files_are_those_of_the_workflow(self):
        self.save(attested=self.state["attested"][1:])
        self.assert_stops(f"does not attest that release.yml made {self.file(UNSIGNED)}")
        self.make_draft()
        self.save(attested=self.state["attested"][:1])
        self.assert_stops(f"does not attest that release.yml made {self.file(BUNDLE)}")
        self.make_draft()
        self.save(attested=self.state["attested"][:2])
        self.assert_stops(f"does not attest that release.yml made {self.file(SBOM)}")
        self.make_draft()
        self.save(attested=[[data, ref, "0" * 40] for data, ref, _ in self.state["attested"]])
        self.assert_stops("does not attest")
        self.make_draft()
        (self.github / "1").write_bytes(self.apk + b"x")
        self.assert_stops("does not have the checksum")
        self.make_draft()
        (self.github / "2").write_bytes(self.bundle + b"x")
        self.assert_stops("does not have the checksum")

    def test_the_draft_holds_what_it_should(self):
        self.add("another.apk", self.apk)
        self.save()
        self.assert_stops("what does not belong there: another.apk")
        for name in (UNSIGNED, BUNDLE, SUMS, SBOM):
            self.make_draft()
            assets = self.state["releases"][0]["assets"]
            assets[:] = [asset for asset in assets if asset["name"] != self.file(name)]
            self.save()
            self.assert_stops(f"has no {self.file(name)}")
        self.make_draft()
        self.save(releases=self.state["releases"] * 2)
        self.assert_stops("There are 2 releases or drafts")
        self.save(releases=[])
        self.assert_stops("There is no draft")

    def test_without_the_unsigned_apk_a_signed_one_is_not_published(self):
        assets = self.state["releases"][0]["assets"]
        self.add(SIGNED, self.sign_elsewhere(self.apk))
        assets[:] = [asset for asset in assets if asset["name"] != self.file(UNSIGNED)]
        self.save()
        self.assert_stops(f"has no {self.file(UNSIGNED)}")

    def test_a_public_release_is_left_alone(self):
        self.state["releases"][0]["draft"] = False
        self.save()
        self.assert_stops("It does not hold exactly")
        self.make_draft()
        self.state["releases"][0]["prerelease"] = True
        self.save()
        self.assert_stops("marked as a prerelease")

    def publish_with(self, apk):
        """A public release with this APK, its checksum and the SBOM."""
        assets = self.state["releases"][0]["assets"]
        assets[:] = [asset for asset in assets if asset["name"] == self.file(SBOM)]
        self.add(SIGNED, apk)
        self.add(CHECKSUM, f"{hashlib.sha256(apk).hexdigest()}  {self.file(SIGNED)}\n".encode())
        self.state["releases"][0]["draft"] = False
        self.save()

    def test_a_public_release_is_checked(self):
        self.publish_with(self.sign_elsewhere(self.apk))
        said = self.sign()
        self.assertIn("is public already", said)
        self.assertIn("was not compared", said)
        self.assertFalse((self.repo / "build/signing" / self.tag).exists())
        for apk, part in ((self.sign_elsewhere(self.apk, "other.jks"), "not signed by the release key alone"),
                          (self.sign_elsewhere(make_apk(self.folder / "x.apk", version="6.6.6")), f"is not {sign.APPLICATION}")):
            self.make_draft()
            self.publish_with(apk)
            self.assert_stops(part)
            self.assert_stops("is public")
        self.make_draft()
        self.publish_with(self.sign_elsewhere(self.apk))
        checksum = next(asset for asset in self.state["releases"][0]["assets"] if asset["name"] == self.file(CHECKSUM))
        (self.github / str(checksum["id"])).write_bytes(b"0  poctos\n")
        self.assert_stops("does not have the published checksum")
        self.make_draft()
        self.publish_with(self.sign_elsewhere(self.apk))
        self.state["releases"][0]["prerelease"] = True
        self.save()
        self.assert_stops("is marked as a prerelease")
        self.make_draft()
        self.publish_with(self.sign_elsewhere(self.apk))
        self.save(attested=[])
        self.assert_stops(f"does not attest that release.yml made {self.file(SBOM)}")

    def test_a_public_release_is_compared_with_the_built_apk_if_that_is_here(self):
        self.sign(publish=False)
        self.publish_with(self.sign_elsewhere(self.apk, "test.jks", "--v1-signing-enabled", "true"))
        self.assert_stops("not the APK that GitHub built")
        self.assertTrue((self.repo / "build/signing" / self.tag).exists())
        self.make_draft()
        self.publish_with(self.sign_elsewhere(self.apk))
        self.assertIn("is the one GitHub built plus the signature", self.sign())
        self.assertFalse((self.repo / "build/signing" / self.tag).exists())

    def test_stops_before_publishing_when_told_to(self):
        before = (self.github / "state.json").read_bytes()
        said = self.sign(publish=False)
        signed = self.repo / "build/signing" / self.tag / self.file(SIGNED)
        self.assertIn(str(signed), said)
        self.assertIn("Nothing was changed on GitHub", said)
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        tried = signed.read_bytes()
        sign.Key(self.repo, self.settings).check_signed(signed, signed.with_name(self.file(UNSIGNED)), self.version, self.certificate)
        # What was tried is what goes out: an APK signed here once is not signed again.
        key_sign, sign.Key.sign = sign.Key.sign, None
        try:
            self.sign()
        finally:
            sign.Key.sign = key_sign
        self.assertEqual(tried, self.remote()[self.file(SIGNED)])
        self.assert_published()

    def without_key(self):
        return {name: value for name, value in self.settings.items() if name != KEYSTORE}

    def test_publishes_without_a_key_what_was_signed_before(self):
        with self.assertRaises(sign.NotSigned) as stopped:
            self.sign(with_key=False)
        self.assertIn("There is no signed APK", str(stopped.exception))
        self.sign(publish=False)
        self.settings = self.without_key()
        before = (self.github / "state.json").read_bytes()
        self.sign(with_key=False, publish=False)
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        tried = self.repo / "build/signing" / self.tag / self.file(SIGNED)
        with self.assertRaises(sign.NotSigned):
            self.sign(self.other_certificate, with_key=False)
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        tried = tried.read_bytes()
        self.sign(with_key=False)
        self.assertEqual(tried, self.remote()[self.file(SIGNED)])
        self.assertFalse(self.load()["draft"])
        self.assertIn("public already", self.sign(with_key=False))

    def test_looks_at_the_draft_without_a_key(self):
        self.settings = self.without_key()
        before = (self.github / "state.json").read_bytes()
        said = self.sign(check_only=True)
        self.assertIn(f"It built {self.file(BUNDLE)}", said)
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        self.assertFalse((self.repo / "build/signing" / self.tag / self.file(SIGNED)).exists())
        self.save(attested=self.state["attested"][1:])
        with self.assertRaises(sign.Stop):
            self.sign(check_only=True)

    def test_an_apk_left_here_that_does_not_fit_is_signed_anew(self):
        self.sign(publish=False)
        (self.repo / "build/signing" / self.tag / self.file(SIGNED)).write_bytes(b"half of it")
        self.sign()
        self.assert_published()

    def test_what_changes_on_github_meanwhile_is_noticed(self):
        last = f"delete {self.file(UNSIGNED)}"
        for step, what, value, part in ((last, "adds", "another.apk", "does not hold exactly"),
                                        (last, "publishes", None, "became public while this ran"),
                                        (last, "moves the tag", "0" * 40, "is another tag on GitHub")):
            with self.subTest(what=what):
                self.make_draft()
                self.save(meanwhile=[[step, what, value]])
                with self.assertRaises(sign.Stop) as stopped:
                    self.sign()
                self.assertIn(part, str(stopped.exception))
                self.assertNotIn("--draft=false", (self.github / "calls.txt").read_text(encoding="utf-8"))

    def test_a_gh_that_checks_attestations_wrongly_is_refused(self):
        for version in ("2.66.1", "1.99.0"):
            self.save(gh=version)
            self.assert_stops(f"gh is {version}, and this needs 2.67.0 or newer")
        self.save(gh="3.0.0")
        self.sign()
        self.assert_published()

    def test_no_secret_is_on_github(self):
        for name in ("RELEASE_KEYSTORE_BASE64", "UNDER_ANOTHER_NAME"):
            self.save(secrets=[name])
            self.assert_stops(f"{name} in the repository")
        self.save(secrets=[], environments={"site": [], "a/b": ["RELEASE_KEYSTORE_PASSWORD"]})
        self.assert_stops("RELEASE_KEYSTORE_PASSWORD in the environment a/b")

    def test_the_key_is_the_release_key(self):
        self.assert_stops("not the release key", expected=self.other_certificate)
        self.assert_stops("not the release key", expected=sign.EXPECTED_SIGNER_SHA256)

    def test_the_settings_name_the_key(self):
        good = dict(self.settings)
        wrong = self.folder / "wrong.password"
        wrong.write_text("another one\n", encoding="utf-8")
        for changes, part in (({KEYSTORE: ""}, "POCTOS_RELEASE_KEYSTORE is not set"),
                              ({KEYSTORE: "missing.jks"}, "missing.jks is not a file"),
                              ({PASSWORD_FILE: "missing"}, "missing is not a file"),
                              ({PASSWORD_FILE: str(wrong)}, "does not open"),
                              ({PASSWORD_ITSELF: PASSWORD}, "from a file only"),
                              ({KEY_ALIAS: "other"}, "has no key other"),
                              ({"ANDROID_HOME": ""}, "ANDROID_HOME is not set"),
                              ({"ANDROID_HOME": str(self.folder)}, "is missing: sdkmanager")):
            self.settings = {**good, **changes}
            self.assert_stops(part)
        self.settings = {**good, PASSWORD_FILE: str(self.shared / "test.jks.password"), KEY_ALIAS: "poctos"}
        self.sign()
        self.assert_published()

    def test_the_checkout_is_clean_and_on_main(self):
        (self.repo / "new.txt").write_text("not committed", encoding="utf-8")
        self.assert_stops("The checkout has changes")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "Not pushed")
        self.assert_stops("HEAD is no commit of origin/main")
        # A later commit of main may sign an older tag, for example with a script that was mended meanwhile.
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        self.sign()
        self.assert_published()

    def test_a_key_added_on_main_is_not_enough(self):
        """Whoever can push to main can add a key there, and sign a tag with it: the file on this computer does not have the key."""
        signers = self.repo / sign.check.SIGNERS
        signers.write_text(self.signer("ssh") + self.signer("foreign"), encoding="utf-8")
        self.git("commit", "-q", "-a", "-m", "Another key", key="foreign")
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        self.git("tag", "-f", "-s", self.tag, "-m", "a release", key="foreign")
        self.commit = self.git("rev-parse", "HEAD")
        self.make_draft()
        self.assert_stops("HEAD has no good signature")
        # Nor when the maintainer has committed on top of it.
        self.git("commit", "-q", "--allow-empty", "-m", "A step")
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        self.assert_stops(f"The tag {self.tag} has no good signature")

    def test_a_key_taken_out_on_main_is_not_enough(self):
        signers = self.repo / sign.check.SIGNERS
        signers.write_text(self.signer("foreign"), encoding="utf-8")
        self.git("commit", "-q", "-a", "-m", "Another key")
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        self.assert_stops("no good signature by a key of .github/allowed_signers on origin/main")

    def test_the_signers_are_kept_on_this_computer(self):
        self.git("config", "gpg.ssh.allowedSignersFile", str(self.folder / "missing"))
        self.assert_stops("missing is not a file")
        self.git("config", "gpg.ssh.allowedSignersFile", str(self.repo / sign.check.SIGNERS))
        self.assert_stops("is inside the repository")
        link = self.folder / "link"
        link.symlink_to(self.repo / sign.check.SIGNERS)
        self.git("config", "gpg.ssh.allowedSignersFile", str(link))
        self.assert_stops("is inside the repository")
        self.git("config", "--unset", "gpg.ssh.allowedSignersFile")
        self.assert_stops("gpg.ssh.allowedSignersFile is not set")

    def test_the_tag_names_a_commit_of_main(self):
        self.git("commit", "-q", "--allow-empty", "-m", "Not on main")
        self.git("tag", "-f", "-s", self.tag, "-m", "a release")
        self.commit = self.git("rev-parse", "HEAD")
        self.git("reset", "-q", "--hard", "HEAD~1")
        self.make_draft()
        self.assert_stops("names no commit of origin/main")

    def test_the_tag_is_the_signed_one_everywhere(self):
        self.save(tag_object="0" * 40)
        self.assert_stops("is another tag on GitHub")
        self.git("tag", "-f", "--no-sign", self.tag)
        self.assert_stops("bare name of a commit")
        self.git("tag", "-d", self.tag)
        self.assert_stops("does not exist in this clone")

    def test_the_apk_is_this_app_in_this_version(self):
        for apk in (make_apk(self.folder / "x.apk", package="org.example"), make_apk(self.folder / "x.apk", version="6.6.6")):
            self.make_draft(apk)
            self.assert_stops(f"is not {sign.APPLICATION} {self.version}")

    def test_other_arguments_are_refused(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            for arguments in ([], ["--check"], ["--check", "--no-publish", "v1.0.0"],
                              ["--no-publish", "--signed", "v1.0.0"], ["--signed"], ["--help"], ["v1.0.0", "v1.0.0"], ["--no-publish"], ["--other", "v1.0.0"], ["v1.0.0", "--no-publish"]):
                self.assertEqual(1, sign.main(arguments, sign.GitHub(str(self.gh)), self.repo))
        for self.tag in ("1.0.0", "v1.0", "v1.0.0-rc1"):
            self.assert_stops("looks like v1.2.3")
        self.assertFalse((self.github / "calls.txt").exists())

    def test_check_needs_neither_key_nor_draft(self):
        self.save(releases=[])
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out), mock.patch.dict(os.environ, {KEYSTORE: "", "ANDROID_HOME": ""}):
            self.assertEqual(0, sign.main(["--check", self.tag], sign.GitHub(str(self.gh)), self.repo))
            self.save(secrets=["ANY"])
            self.assertEqual(1, sign.main(["--check", self.tag], sign.GitHub(str(self.gh)), self.repo))
        self.assertIn("ANY in the repository", out.getvalue())

    def test_the_arguments_reach_the_signing(self):
        """The certificate of the test is not the release key, so with good arguments it stops there and changes nothing."""
        before = (self.github / "state.json").read_bytes()
        # Every setting of the key, so that none of whoever runs the tests is left.
        settings = {**self.settings, PASSWORD_FILE: str(self.shared / "test.jks.password"), PASSWORD_ITSELF: "", KEY_ALIAS: "poctos"}
        for arguments in ([self.tag], ["--no-publish", self.tag]):
            out = io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out), mock.patch.dict(os.environ, settings):
                self.assertEqual(1, sign.main(arguments, sign.GitHub(str(self.gh)), self.repo))
            self.assertIn("STOPPED: The key in the keystore is not the release key.", out.getvalue())
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        for arguments, how in (([], {}), (["--no-publish"], {"publish": False}), (["--signed"], {"with_key": False}),
                               (["--signed", "--no-publish"], {"with_key": False, "publish": False}), (["--check-draft"], {"check_only": True})):
            with mock.patch.object(sign, "sign_release") as called:
                self.assertEqual(0, sign.main([*arguments, self.tag], "gh", self.repo))
            called.assert_called_once_with(self.repo, self.tag, os.environ, "gh", **how)


if __name__ == "__main__":
    unittest.main()

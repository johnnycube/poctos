#!/usr/bin/env python3
"""Tests of sign-bundle.py with keys, a small bundle, a repository and a folder in the place of GitHub, all made here.

  tools/sign_bundle_test.py    they need git, ssh-keygen, a JDK and ANDROID_HOME, as sign_release_test.py does

keytool and jarsigner are the real ones. In the place of mise, with bundletool and Gradle behind it, stands this file itself, as that
of sign_release_test.py stands in the place of gh. scripts/release_scripts_test.py uses the same. A bundle here has its version in a small JSON file where a real one has its manifest.
"""
import json
import os
import shutil
import subprocess
import sys
import time
import zipfile
from pathlib import Path

MANIFEST = "base/manifest/AndroidManifest.xml"


def pause(folder, name):
    """Stands still while the test has a file of this name in the folder, and says so with another."""
    if (folder / name).exists():
        (folder / "waiting").touch()
        while (folder / name).exists():
            time.sleep(0.05)


def fake_fastlane(folder, command):
    """bundle install, and bundle exec fastlane supply. It notes what it was told, and which secrets lay in memory meanwhile."""
    secrets = {str(file.relative_to(os.environ["XDG_RUNTIME_DIR"]).name): file.read_text(encoding="utf-8")
               for file in Path(os.environ["XDG_RUNTIME_DIR"]).rglob("*") if file.is_file()}
    listing = [str(file.relative_to(command[command.index("--metadata_path") + 1])) for file in
               Path(command[command.index("--metadata_path") + 1]).rglob("*.txt")] if "--metadata_path" in command else []
    with (folder / "fastlane.txt").open("a", encoding="utf-8") as calls:
        calls.write(json.dumps({"command": command, "secrets": secrets, "listing": sorted(listing), "input": sys.stdin.read(),
                                "environment": sorted(os.environ)}) + "\n")
    if "supply" in command:
        pause(folder, "wait-upload")
    return 1 if "supply" in command and (folder / "refuse").exists() else 0


def fake_mise(arguments):
    """mise -C <repo> where <tool>, and mise -C <repo> exec -- java -jar <bundletool>, ./gradlew or bundle."""
    folder = Path(sys.argv[0]).resolve().parent
    assert arguments[0] == "-C", arguments
    if arguments[2] == "where":
        (folder / "bundletool-all-0.jar").touch()
        print(folder)
        return 0
    assert arguments[2:4] == ["exec", "--"], arguments
    command = arguments[4:]
    if command[0] == "bundle":
        return fake_fastlane(folder, command)
    if command[0] == "./gradlew":
        return subprocess.run(command, cwd=arguments[1], check=False).returncode
    assert command[:3] == ["java", "-jar", str(folder / "bundletool-all-0.jar")], arguments
    bundle = command[command.index("--bundle") + 1]
    with zipfile.ZipFile(bundle) as file:
        manifest = json.loads(file.read(MANIFEST))
    if command[3] == "validate":
        pause(folder, "wait-check")
        return 1 if manifest.get("invalid") else 0
    assert command[3:5] == ["dump", "manifest"] and command[-2] == "--xpath", arguments
    print(manifest[command[-1].removeprefix("/manifest/@")])
    return 0


if Path(sys.argv[0]).name == "mise":
    sys.exit(fake_mise(sys.argv[1:]))

import contextlib  # noqa: E402
import functools  # noqa: E402
import hashlib  # noqa: E402
import importlib.util  # noqa: E402
import io  # noqa: E402
import unittest  # noqa: E402
from unittest import mock  # noqa: E402

sys.dont_write_bytecode = True  # no __pycache__ in the checkout


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), Path(__file__).with_name(f"{name}.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


base = load("sign_release_test")
tool = load("sign-bundle")
APPLICATION, PASSWORD = tool.release.APPLICATION, base.PASSWORD
UPLOAD = "POCTOS_PLAY_UPLOAD"


def make_bundle(file, package=APPLICATION, version="1.0.0", code=10, files=None, **more):
    with zipfile.ZipFile(file, "w", zipfile.ZIP_DEFLATED) as out:
        out.writestr("BundleConfig.pb", b"config")
        out.writestr(MANIFEST, json.dumps({"package": package, "android:versionName": version, "android:versionCode": code, **more}))
        for name, content in (files or {"base/dex/classes.dex": base.CODE}).items():
            out.writestr(name, content)
    return file.read_bytes()


def make_upload_keystore(file, size=2048, algorithm="RSA", alias="poctos-upload"):
    """A keystore with its password file beside it, and the SHA-256 of its certificate."""
    password = Path(f"{file}.password")
    password.write_text(PASSWORD + "\n", encoding="utf-8")
    common = ["-storetype", "PKCS12", "-keystore", file, "-storepass:file", password, "-alias", alias]
    subprocess.run([base.KEYTOOL, "-genkeypair", *common, "-keyalg", algorithm, "-keysize", str(size), "-dname", "CN=Test", "-validity", "2"],
                   check=True, capture_output=True)
    certificate = subprocess.run([base.KEYTOOL, "-exportcert", *common], check=True, capture_output=True).stdout
    return hashlib.sha256(certificate).hexdigest()


class BundleFixture(base.Fixture):
    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        cls.bundle = make_bundle(cls.shared / "small.aab")
        cls.upload = make_upload_keystore(cls.shared / "upload.p12")

    def setUp(self):
        super().setUp()
        said = mock.patch.object(tool.release, "NO_PLAY_BUNDLE", self.no_play_bundle)
        said.start()
        self.addCleanup(said.stop)
        mise = self.folder / "mise"
        shutil.copy(__file__, mise)
        mise.chmod(0o700)
        path = mock.patch.dict(os.environ, {"PATH": f"{self.folder}:{os.environ['PATH']}"})
        path.start()
        self.addCleanup(path.stop)
        self.settings = {f"{UPLOAD}_KEYSTORE": str(self.shared / "upload.p12"), "JAVA_HOME": os.environ.get("JAVA_HOME", "")}

    def add_files(self):
        build = self.repo / tool.check.BUILD_FILE
        build.parent.mkdir()
        build.write_text('android {\n        versionCode = 10\n        versionName = "1.0.0"\n}\n', encoding="utf-8")

    def publish(self):
        """The release as sign-release.py leaves it, with the files of the workflow run beside it."""
        self.keep_artifact(5)
        assets = self.state["releases"][0]["assets"]
        assets[:] = [asset for asset in assets if asset["name"] == base.SBOM]
        self.state["releases"][0]["draft"] = False
        self.save()

    def keep_artifact(self, identity, **changes):
        with zipfile.ZipFile(self.github / f"{identity}.zip", "w") as out:
            for asset in self.state["releases"][0]["assets"]:
                out.writestr(asset["name"], (self.github / str(asset["id"])).read_bytes())
        self.state["artifacts"].append({"id": identity, "expired": False, "workflow_run": {"head_branch": self.tag, "head_sha": self.commit}, **changes})

    def gradlew(self, bundle="small.aab", exit_code=0):
        """A build that signs with the key of the settings, as playBundle does, and leaves the unsigned bundle where Gradle does."""
        script = self.repo / "gradlew"
        jarsigner = Path(os.environ["JAVA_HOME"], "bin", "jarsigner") if os.environ.get("JAVA_HOME") else "jarsigner"
        outputs = "app-android/build/outputs"
        script.write_text(f"""#!/bin/sh
[ "$*" = "--no-daemon --no-build-cache :app-android:playBundle" ] || exit 9
mkdir -p {outputs}/play {outputs}/bundle/release
cp {self.shared / bundle} {self.repo / tool.GRADLE_BUNDLE}
{jarsigner} -keystore {self.shared}/upload.p12 -storepass:file {self.shared}/upload.p12.password -sigfile UPLOAD \\
  -signedjar {outputs}/play/poctos-1.0.0.aab {self.repo / tool.GRADLE_BUNDLE} poctos-upload > /dev/null
exit {exit_code}
""", encoding="utf-8")
        script.chmod(0o700)
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "A build")
        self.git("push", "-q", "origin", "HEAD:refs/heads/main")
        self.git("tag", "-d", self.tag)
        self.commit = self.git("rev-parse", "HEAD")


class SignBundleTest(BundleFixture):
    def run_tool(self, function, *arguments, answer, expected):
        said, asked = [], []

        def ask(question):
            asked.append(question)
            return answer

        self.said, self.asked = said, asked
        function(self.repo, self.tag, self.settings, *arguments, expected=self.upload if expected is None else expected, ask=ask, say=said.append)
        self.assertNotIn(PASSWORD, "".join(said + asked))
        return "\n".join(said)

    def sign(self, answer="no", expected=None):
        return self.run_tool(tool.sign_bundle, tool.release.GitHub(str(self.gh)), answer=answer, expected=expected)

    def rehearse(self, answer="no", expected=None):
        return self.run_tool(tool.rehearse, answer=answer, expected=expected)

    def assert_stops(self, part, action=None, **options):
        before = (self.github / "state.json").read_bytes()
        with self.assertRaises(tool.Stop) as stopped:
            (action or self.sign)(**options)
        self.assertIn(part, str(stopped.exception))
        self.assertNotIn(PASSWORD, str(stopped.exception))
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        self.assertEqual([], [file for file in self.repo.glob("build/play/v*/*") if not file.name.startswith("poctos-1.0.0.aab")])

    @property
    def signed(self):
        return self.repo / "build/play" / self.tag / "poctos-1.0.0.aab"

    def assert_signed(self):
        """The folder has the signed bundle and its checksum alone, and in it is the bundle and one signature by the upload key."""
        self.assertEqual({"poctos-1.0.0.aab", "poctos-1.0.0.aab.sha256"}, {file.name for file in self.signed.parent.iterdir()})
        self.assertEqual(f"{hashlib.sha256(self.signed.read_bytes()).hexdigest()}  poctos-1.0.0.aab\n",
                         self.signed.with_name("poctos-1.0.0.aab.sha256").read_text(encoding="utf-8"))
        with zipfile.ZipFile(self.signed) as file:
            self.assertEqual({"BundleConfig.pb", MANIFEST, "base/dex/classes.dex", *tool.SIGNATURE}, set(file.namelist()))
            self.assertIn(b"SHA-256-Digest-Manifest:", file.read("META-INF/UPLOAD.SF"))

    def test_signs_the_bundle_of_the_draft(self):
        before = (self.github / "state.json").read_bytes()
        said = self.sign()
        self.assert_signed()
        self.assertIn(str(self.signed), said)
        self.assertIn("version 1.0.0 and code 10. Nothing was uploaded.", said)
        self.assertEqual([], self.asked)
        self.assertEqual(before, (self.github / "state.json").read_bytes())
        # Once more keeps it: one code has one bundle.
        kept = self.signed.read_bytes()
        with mock.patch.object(tool.UploadKey, "sign", None):
            self.assertIn("is kept", self.sign())
        self.assertEqual(kept, self.signed.read_bytes())
        self.assert_signed()

    def look(self, expected=None):
        return self.run_tool(functools.partial(tool.sign_bundle, with_key=False), tool.release.GitHub(str(self.gh)), answer="no", expected=expected)

    def assert_not_signed(self, part, expected=None):
        with self.assertRaises(tool.release.NotSigned) as stopped:
            self.look(expected)
        self.assertIn(part, str(stopped.exception))

    def test_looks_at_a_signed_bundle_without_a_key(self):
        self.assert_not_signed("There is no poctos-1.0.0.aab here")
        self.sign()
        key, self.settings = self.settings, {"JAVA_HOME": self.settings["JAVA_HOME"]}
        self.assertIn("is kept", self.look())
        # While no certificate is written down, it is the one that was confirmed.
        self.assertIn(tool.colons(self.upload), self.look(expected=""))
        self.assert_stops("is not signed by the upload key alone", functools.partial(self.look, expected="AB:" * 31 + "AB"))
        with mock.patch.object(tool.release, "EXPECTED_SIGNER_SHA256", self.upload), self.assertRaises(tool.Stop) as stopped:
            self.look(expected="")
        self.assertIn("is not signed by an upload key alone", str(stopped.exception))
        checksum = self.signed.with_name("poctos-1.0.0.aab.sha256")
        checksum.write_text("0  poctos-1.0.0.aab\n", encoding="utf-8")
        with self.assertRaises(tool.Stop) as stopped:
            self.look(expected="")
        self.assertIn("is not the bundle that was signed here", str(stopped.exception))
        # A run that broke off between the signature and its check: the next one with the key goes on.
        checksum.unlink()
        self.assert_not_signed("was not checked to the end", expected="")
        self.settings = key
        self.sign()
        self.assert_signed()

    def test_signs_after_the_release_is_public(self):
        self.publish()
        # Of another tag, of another commit, expired, and an older run.
        for identity, changes in ((9, {"workflow_run": {"head_branch": "main", "head_sha": self.commit}}),
                                  (8, {"workflow_run": {"head_branch": self.tag, "head_sha": "0" * 40}}), (7, {"expired": True}), (4, {})):
            self.keep_artifact(identity, **changes)
        self.save()
        self.assertIn("come from the workflow run", self.sign())
        self.assert_signed()

    def test_what_the_run_keeps_is_checked_too(self):
        self.publish()
        self.save(attested=[])
        self.assert_stops("does not attest")
        self.save(artifacts=[])
        self.assert_stops("keeps its files no longer")
        self.make_draft()
        self.add("more.aab", b"")
        self.keep_artifact(5)
        self.state["releases"][0]["assets"] = []
        self.save()
        self.assert_stops("holds other files than expected")

    def test_the_bundle_is_the_one_of_the_workflow(self):
        self.save(attested=[self.state["attested"][0], self.state["attested"][2]])
        self.assert_stops("does not attest that release.yml made poctos-1.0.0-unsigned.aab")
        self.make_draft()
        (self.github / "2").write_bytes(self.bundle + b"x")
        self.assert_stops("does not have the checksum")

    def test_the_checks_before_the_key_are_those_of_the_apk(self):
        self.save(secrets=["ANY"])
        self.assert_stops("GitHub holds a secret")
        self.save(secrets=[], tag_object="0" * 40)
        self.assert_stops("is another tag on GitHub")
        (self.repo / "new.txt").write_text("not committed", encoding="utf-8")
        self.assert_stops("The checkout has changes")

    def test_the_bundle_is_this_app_in_this_version(self):
        for changes, part in (({"package": "org.example"}, "has package org.example"), ({"version": "6.6.6"}, "has android:versionName 6.6.6"),
                              ({"code": 11}, "has android:versionCode 11, not 10"), ({"invalid": True}, "bundletool does not take")):
            self.bundle = make_bundle(self.folder / "x.aab", **changes)
            self.make_draft()
            self.assert_stops(part)
            self.assertFalse(self.signed.exists())

    def test_the_bundle_holds_the_code_of_the_apk(self):
        code = {"base/dex/classes.dex": base.CODE}
        for files, part in (({"base/dex/classes.dex": b"other"}, "classes.dex differs"), ({**code, "base/lib/x86_64/liba.so": b"a"}, "lib/x86_64/liba.so differs"),
                            ({**code, "base/assets/more": b"a"}, "assets/more differs"), ({"base/res/a": b"a"}, "classes.dex differs"),
                            ({**code, "base/root/classes.dex": base.CODE}, "classes.dex is there twice"), ({**code, "feature/dex/classes.dex": b"a"}, "is no known part"),
                            ({**code, "BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof": b"a"}, "assets/dexopt/baseline.prof differs")):
            with self.subTest(part=part):
                self.bundle = make_bundle(self.folder / "x.aab", files=files)
                self.make_draft()
                self.assert_stops(part)
                self.assertFalse(self.signed.exists())
        # What only a bundle has is no difference.
        self.bundle = make_bundle(self.folder / "x.aab", files={**code, "base/resources.pb": b"a", "base/res/a": b"a", "BUNDLE-METADATA/x/y": b"a"})
        self.make_draft()
        self.sign()

    def test_a_signed_bundle_is_not_signed_again(self):
        self.sign()
        self.bundle = self.signed.read_bytes()
        self.make_draft()
        self.assert_stops("is signed already")

    def test_a_bundle_left_here_that_does_not_fit_is_not_replaced(self):
        other = make_upload_keystore(self.shared / "other.p12")
        good = dict(self.settings)
        self.settings[f"{UPLOAD}_KEYSTORE"] = str(self.shared / "other.p12")
        self.sign(expected=other)
        self.settings = good
        self.assert_left("is not signed by the upload key alone")
        self.signed.write_bytes(self.bundle)
        self.assert_left("does not verify")
        # A file that somebody added to the signed bundle.
        self.signed.unlink()
        self.sign()
        with zipfile.ZipFile(self.signed, "a") as file:
            file.writestr("base/assets/more", b"more")
        self.assert_left("does not verify")

    def assert_left(self, part):
        before = self.signed.read_bytes()
        with self.assertRaises(tool.Stop) as stopped:
            self.sign()
        self.assertIn(part, str(stopped.exception))
        self.assertIn("was here before", str(stopped.exception))
        self.assertEqual(before, self.signed.read_bytes())

    def test_the_signed_bundle_holds_what_the_unsigned_one_does(self):
        self.sign()
        key = tool.UploadKey(self.repo, self.settings)
        other = self.folder / "other.aab"
        with zipfile.ZipFile(other, "w") as out:
            out.writestr("BundleConfig.pb", b"other")
        with self.assertRaises(tool.Stop) as stopped:
            tool.check_signed(self.signed, other, self.upload, key, tool.Bundletool(self.repo), "1.0.0", 10)
        self.assertIn("does not hold the files of the unsigned bundle", str(stopped.exception))

    def test_the_key_is_the_upload_key(self):
        self.assert_stops("is not the upload key", expected="AB:" * 31 + "AB")
        with mock.patch.object(tool.release, "EXPECTED_SIGNER_SHA256", self.upload):
            self.assert_stops("holds the release key")
        for name, size, algorithm in (("short.p12", 1024, "RSA"), ("curve.p12", 256, "EC")):
            certificate = make_upload_keystore(self.shared / name, size, algorithm)
            self.settings[f"{UPLOAD}_KEYSTORE"] = str(self.shared / name)
            self.assert_stops("RSA of 2048 bits or more", expected=certificate)

    def test_it_asks_while_no_certificate_is_written_down(self):
        self.assert_stops("was not confirmed", expected="", answer="y")
        self.assertIn(tool.colons(self.upload), "\n".join(self.said))
        self.sign(expected="", answer="yes")
        self.assertEqual(1, len(self.asked))
        self.assert_signed()

    def test_the_settings_name_the_key(self):
        good = dict(self.settings)
        for changes, part in (({f"{UPLOAD}_KEYSTORE": ""}, f"{UPLOAD}_KEYSTORE is not set"), ({f"{UPLOAD}_KEYSTORE_PASSWORD": PASSWORD}, "from a file only"),
                              ({f"{UPLOAD}_KEY_ALIAS": "other"}, "has no key other")):
            self.settings = {**good, **changes}
            self.assert_stops(part)

    def test_a_rehearsal_is_named_so(self):
        self.assert_stops("The tag v1.0.0 exists", self.rehearse)
        self.gradlew()
        said = self.rehearse()
        file = self.repo / "build/play/rehearsal" / f"poctos-1.0.0-rehearsal-{self.commit[:12]}.aab"
        self.assertTrue(file.is_file())
        self.assertIn("NOT A RELEASE", said)
        self.assertIn("code 10 is used up", said)
        self.assertFalse((self.github / "calls.txt").exists())
        self.tag = "v1.0.1"
        self.assert_stops("versionName is not 1.0.1", self.rehearse)

    def test_a_rehearsal_that_fails_leaves_nothing(self):
        self.gradlew(exit_code=1)
        self.assert_stops("playBundle failed", self.rehearse)
        self.assertFalse((self.repo / "build/play/rehearsal").exists())

    def test_the_arguments(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            for arguments in ([], ["--head"], ["--other", "v1.0.0"], ["v1.0.0", "--head"], ["v1.0.0", "v1.0.0"]):
                self.assertEqual(1, tool.main(arguments, "gh", self.repo))
        with mock.patch.object(tool, "sign_bundle") as signs, mock.patch.object(tool, "rehearse") as rehearses:
            self.assertEqual(0, tool.main([self.tag], "gh", self.repo))
            self.assertEqual(0, tool.main(["--signed", self.tag], "gh", self.repo))
            self.assertEqual(0, tool.main(["--head", self.tag], "gh", self.repo))
            with mock.patch.object(tool.release, "NO_PLAY_BUNDLE", "Later."), contextlib.redirect_stderr(out):
                for option in ([], ["--signed"], ["--head"]):
                    self.assertEqual(1, tool.main([*option, self.tag], "gh", self.repo))
            self.assertIn("STOPPED: Later.", out.getvalue())
            signs.side_effect = tool.release.NotSigned("no")
            with contextlib.redirect_stderr(out):
                self.assertEqual(3, tool.main(["--signed", self.tag], "gh", self.repo))
        self.assertEqual([True, False, False], [call.kwargs["with_key"] for call in signs.call_args_list])
        rehearses.assert_called_once_with(self.repo, self.tag, os.environ)


if __name__ == "__main__":
    unittest.main()

#!/usr/bin/env python3
"""Signs the bundle for Google Play that GitHub built from a release tag, on the maintainer's computer (docs/RELEASING.md, "Publish on Google Play").

  sign-bundle.py v1.0.0           signs GitHub's bundle, into build/play/v1.0.0
  sign-bundle.py --signed v1.0.0  looks at the bundle that is signed already, and needs no key
  sign-bundle.py --head v1.0.0    before the tag: builds and signs a bundle of HEAD, for a trial, into build/play/rehearsal

scripts/release.sh calls it, with the key from the secret store where one is needed. It uploads nothing and changes nothing on GitHub.

The checks before it signs are those of tools/sign-release.py, by the same code: the checkout, the tag, no secret on GitHub, the
workflow's checksums, and GitHub's attestation that release.yml made the files from that tag and commit. The files come from the draft release, or, once
the release is public and they are gone from there, from what the workflow run keeps for some weeks. The attestation is of the file, so
it does not matter where the file was meanwhile. And the bundle must hold the code, the native libraries and the assets of the unsigned APK
that came with it, byte for byte: so what your own build of the tag says of the APK holds for these files of the bundle too.

Then it signs with jarsigner, as the Gradle task playBundle does, and checks the signed bundle: the upload key alone signed it, it holds the
files of the unsigned one and the signature, bundletool takes it, and it is poctos in the tag's version name and code. A bundle that an
earlier run signed is checked in the same way and kept.

--head is the rehearsal. The bundle comes from a build on this computer and is no release: a code is taken only once by Google Play, so
whoever uploads it has to raise versionCode before the tag.

Settings, as environment variables with the names that the Gradle build uses:

  POCTOS_PLAY_UPLOAD_KEYSTORE                  the keystore, a PKCS12 file outside the repository
  POCTOS_PLAY_UPLOAD_KEYSTORE_PASSWORD_FILE    the file with its password; without it the keystore's path plus .password
  POCTOS_PLAY_UPLOAD_KEY_ALIAS                 the alias; poctos-upload without it

This script does not read the password: keytool and jarsigner get the name of its file.

Exit code: 0 the bundle is signed, 3 with --signed there is no signed bundle here, 1 something is wrong. It needs git, gh 2.67.0 or newer, a JDK, and bundletool through mise.
"""
import base64
import hashlib
import importlib.util
import io
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in the checkout, which has to stay clean
TOOLS = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location("sign_release", TOOLS / "sign-release.py")
release = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(release)
check, need, run, sha256, Stop = release.check, release.need, release.run, release.sha256, release.Stop

# The SHA-256 of the upload certificate, with colons, as Google Play registered it. While it is empty, this asks. It is written down here
# only so that no other key signs a bundle by mistake. No installed app carries it.
UPLOAD_SIGNER_SHA256 = "C3:60:47:A1:17:32:05:74:CC:8F:6F:A5:F2:89:51:09:92:CB:0C:42:B9:79:F3:40:DF:7C:D4:E6:14:2D:E9:4B"
# The least length of an RSA key that Google Play takes, as in ReleaseSigning.kt.
RSA_BITS = 2048
BUNDLETOOL = "github:google/bundletool"
ENGLISH = "-J-Duser.language=en"
SIGNATURE = ("META-INF/MANIFEST.MF", "META-INF/UPLOAD.SF", "META-INF/UPLOAD.RSA")
PEM = re.compile(r"-----BEGIN CERTIFICATE-----(.+?)-----END CERTIFICATE-----", re.DOTALL)
# Where the files of a bundle lie in an APK, and what has another form in the one or the other: as in PlayBundle.kt and SameCode.kt.
PLACES = {"base/dex/": "", "base/lib/": "lib/", "base/assets/": "assets/", "base/root/": "",
          "BUNDLE-METADATA/com.android.tools.build.profiles/": "assets/dexopt/"}
BUNDLE_FORM = re.compile(r"BundleConfig\.pb|BUNDLE-METADATA/.*|base/manifest/AndroidManifest\.xml|base/(resources|native|assets)\.pb|base/res/.*")
APK_FORM = re.compile(r"AndroidManifest\.xml|resources\.arsc|res/.*")
GRADLE_BUNDLE = "app-android/build/outputs/bundle/release/app-android-release.aab"


def plain(fingerprint):
    return fingerprint.replace(":", "").lower()


def colons(fingerprint):
    return ":".join(re.findall("..", plain(fingerprint).upper()))


class UploadKey(release.Keystore):
    """The upload key, and what it signs with."""

    def __init__(self, repo, settings):
        super().__init__(repo, settings, "POCTOS_PLAY_UPLOAD", "poctos-upload")

    def check(self, expected, ask, say):
        """The right key, before it signs anything. Its certificate."""
        certificate = self.certificate()
        need(certificate != plain(release.EXPECTED_SIGNER_SHA256), "The keystore holds the release key. It never signs a bundle and never goes to Google.")
        listed = run(self.keytool, ENGLISH, "-list", "-v", "-storetype", "PKCS12", "-keystore", self.keystore, "-storepass:file",
                     self.password_file, "-alias", self.alias, reason="The keystore cannot be read.")
        bits = re.search(r"^Subject Public Key Algorithm: ([0-9]+)-bit RSA key", listed, re.MULTILINE)
        need(bits and int(bits[1]) >= RSA_BITS, f"Google Play takes an upload key with RSA of {RSA_BITS} bits or more, and this is none.")
        if expected:
            need(certificate == plain(expected), f"The key in the keystore is not the upload key: its certificate is {colons(certificate)}.")
            return certificate
        say(f"tools/sign-bundle.py names no upload certificate yet. This key has the certificate\n  {colons(certificate)}\n"
            "Compare it with the one that you gave Google Play, or that the Play Console shows as upload key certificate.")
        need(ask("Sign with this key? Type yes: ").strip() == "yes", "Not signed: the key was not confirmed.")
        return certificate

    def sign(self, unsigned, signed):
        """As PlayBundle.kt signs: the same digest, signature and name of the signer."""
        part = signed.with_name(signed.name + ".part")
        run(self.jdk("jarsigner"), ENGLISH, "-keystore", self.keystore, "-storetype", "PKCS12", "-storepass:file", self.password_file,
            "-digestalg", "SHA-256", "-sigalg", "SHA256withRSA", "-sigfile", "UPLOAD", "-signedjar", part, unsigned, self.alias,
            reason="The bundle was not signed.")
        part.replace(signed)


def contents(bundle):
    """The files of a bundle in their order, each with the SHA-256 of what is in it."""
    try:
        with zipfile.ZipFile(bundle) as file:
            found = [(entry.filename, hashlib.sha256(file.read(entry)).hexdigest()) for entry in file.infolist()]
    except (zipfile.BadZipFile, OSError) as error:
        raise Stop(f"{bundle.name} is no bundle: {error}") from error
    need(len({name for name, _ in found}) == len(found), f"{bundle.name} holds two files of one name.")
    return found


def check_unsigned(bundle):
    signed = [name for name, _ in contents(bundle) if name.upper().startswith("META-INF/")]
    need(not signed, f"{bundle.name} is signed already: {', '.join(signed)}")


def check_same_code(bundle, apk):
    """The bundle holds the code, the native libraries, the assets and the other files of the APK, and no others."""
    held, wrong = {}, []
    for name, digest in contents(bundle):
        folder = next((folder for folder in PLACES if name.startswith(folder)), None)
        if folder:
            place = PLACES[folder] + name.removeprefix(folder)
            wrong += [f"{place} is there twice"] if place in held else []
            held[place] = digest
        elif not BUNDLE_FORM.fullmatch(name):
            wrong.append(f"{name} is no known part of a bundle")
    expected = {name: digest for name, digest in contents(apk) if not APK_FORM.fullmatch(name)}
    need(any(name.endswith(".dex") for name in expected), f"{apk.name} holds no code to compare with.")
    wrong += [f"{name} differs, or is in one of them only" for name in sorted(held.keys() | expected.keys()) if held.get(name) != expected.get(name)]
    need(not wrong, f"{bundle.name} does not hold the code of {apk.name}: {'; '.join(wrong[:10])}")


class Bundletool:
    """What Google's own tool says of a bundle, in the version of mise.toml."""

    def __init__(self, repo):
        self.repo = repo
        folder = run("mise", "-C", repo, "where", BUNDLETOOL, reason="bundletool is not there: mise trust && mise install").strip()
        jars = sorted(Path(folder).glob("bundletool-all-*.jar"))
        need(len(jars) == 1, f"There is not one bundletool in {folder}.")
        self.jar = jars[0]

    def __call__(self, *arguments, reason):
        return run("mise", "-C", self.repo, "exec", "--", "java", "-jar", self.jar, *arguments, reason=reason)

    def check(self, bundle, version, code):
        self("validate", "--bundle", bundle, reason=f"bundletool does not take {bundle.name}.")
        for attribute, expected in (("package", release.APPLICATION), ("android:versionName", version), ("android:versionCode", str(code))):
            found = self("dump", "manifest", "--bundle", bundle, "--xpath", f"/manifest/@{attribute}",
                         reason=f"The manifest of {bundle.name} cannot be read.").strip()
            need(found == expected, f"{bundle.name} has {attribute} {found}, not {expected}.")


def signers(signed, jdk):
    """The SHA-256 of every certificate that signed the bundle."""
    printed = run(jdk.keytool, "-printcert", "-rfc", "-jarfile", signed, reason=f"The certificate of {signed.name} cannot be read.")
    return {hashlib.sha256(base64.b64decode(text)).hexdigest() for text in PEM.findall(printed)}


def signer_before(signed, jdk, expected, say):
    """The certificate that the bundle here has to have: the one written down, or else the one that was confirmed when it was signed."""
    if not signed.is_file():
        raise release.NotSigned(f"There is no {signed.name} here.")
    if expected:
        return plain(expected)
    # The checksum is written only once the bundle was signed and checked.
    checksum = signed.with_name(signed.name + ".sha256")
    if not checksum.is_file():
        raise release.NotSigned(f"{signed.name} was not checked to the end. Sign it again: the one here is checked and kept.")
    need(checksum.read_text(encoding="utf-8") == f"{sha256(signed)}  {signed.name}\n",
         f"{signed} is not the bundle that was signed here. Look where it comes from, then delete it.")
    found = signers(signed, jdk)
    need(len(found) == 1 and found != {plain(release.EXPECTED_SIGNER_SHA256)}, f"{signed.name} is not signed by an upload key alone.")
    say(f"tools/sign-bundle.py names no upload certificate yet. The bundle has the one that you confirmed when it was signed:\n  {colons(min(found))}")
    return min(found)


def check_signed(signed, unsigned, certificate, jdk, bundletool, version, code):
    """Who signed, what was signed, and that it is this app in this version."""
    said = run(jdk.jdk("jarsigner"), ENGLISH, "-verify", signed, reason=f"The signature of {signed.name} does not verify.")
    # It ends with 0 for a file without any signature too.
    need("jar verified." in said.splitlines() and "unsigned entries" not in said, f"The signature of {signed.name} does not verify.\n{said.strip()}")
    need(signers(signed, jdk) == {certificate}, f"{signed.name} is not signed by the upload key alone.")
    inside = contents(signed)
    need(sorted(name for name, _ in inside if name in SIGNATURE) == sorted(SIGNATURE)
         and [entry for entry in inside if entry[0] not in SIGNATURE] == contents(unsigned),
         f"{signed.name} does not hold the files of the unsigned bundle and one signature.")
    bundletool.check(signed, version, code)


def version_code(repo, commit):
    code = check.version_code(check.git(repo, "show", f"{commit}:{check.BUILD_FILE}"))
    need(code is not None, f"{check.BUILD_FILE} of {commit} has no one line 'versionCode = <number>'.")
    return code


def get_built(files, tag, commit, github, say):
    """Gets what the workflow built, from the draft or from the workflow run, and checks that it did."""
    assets = {asset["name"]: asset for asset in github.release(tag)["assets"]}
    if all(release.uploaded(assets, file) for file in files.built):
        for file in files.built:
            github.download(assets[file.name], file)
    else:
        say(f"The release {tag} no longer holds the unsigned files; they come from the workflow run.")
        packed = github.artifact(tag, commit)
        need(packed is not None, f"The workflow run of {tag} keeps its files no longer (docs/RELEASING.md, \"If a step fails\").")
        with zipfile.ZipFile(io.BytesIO(packed)) as file:
            need(sorted(file.namelist()) == sorted(built.name for built in files.built), f"The workflow run of {tag} holds other files than expected.")
            for built in files.built:
                built.write_bytes(file.read(built.name))
    release.check_built(files, github, tag, commit)


def leave(signed, say):
    """The checksum beside the bundle, and what comes next."""
    signed.with_name(signed.name + ".sha256").write_text(f"{sha256(signed)}  {signed.name}\n", encoding="utf-8")
    say(f"Signed: {signed}\nSHA-256 {sha256(signed)}")


def sign_bundle(repo, tag, settings, github, expected=None, ask=input, say=print, with_key=True):
    """Signs. Without a key it checks the bundle that is signed already."""
    commit = release.check_source(repo, tag, github, say)
    version, code = tag[1:], version_code(repo, commit)
    expected = UPLOAD_SIGNER_SHA256 if expected is None else expected
    files = release.Files(repo, tag, folder="play")
    signed = files.folder / f"poctos-{version}.aab"
    key = UploadKey(repo, settings) if with_key else release.Jdk(settings)
    certificate = key.check(expected, ask, say) if with_key else signer_before(signed, key, expected, say)
    bundletool = Bundletool(repo)
    files.folder.mkdir(parents=True, exist_ok=True)
    try:
        get_built(files, tag, commit, github, say)
        check_unsigned(files.bundle)
        check_same_code(files.bundle, files.unsigned)
        say(f"GitHub built {files.bundle.name}, SHA-256 {sha256(files.bundle)}.")
        kept = signed.is_file()
        if not kept:
            key.sign(files.bundle, signed)
        try:
            check_signed(signed, files.bundle, certificate, key, bundletool, version, code)
        except Stop as stop:
            # One that was here before may be the one that Google Play has: it is not replaced without a word.
            if kept:
                raise Stop(f"{signed} was here before and does not fit. Look where it comes from, then delete it.\n{stop}") from stop
            signed.unlink()
            raise
    finally:
        # Only the one to upload stays, so that nobody takes the other one.
        for file in files.built:
            file.unlink(missing_ok=True)
    say(f"{signed.name} was signed here before and is kept." if kept else f"{signed.name} is that bundle plus the signature of the upload key.")
    leave(signed, say)
    say(f"It has version {version} and code {code}. Nothing was uploaded.")


def rehearse(repo, tag, settings, expected=None, ask=input, say=print):
    """A bundle of HEAD, built here, before there is a tag."""
    need(check.TAG.fullmatch(tag), f"A release tag looks like v1.2.3, not {tag!r}.")
    release.check_head(repo)
    need(check.git(repo, "rev-parse", "--verify", "--quiet", f"refs/tags/{tag}") is None,
         f"The tag {tag} exists: the bundle is the one that GitHub builds. Run it without --head.")
    commit, version = check.git(repo, "rev-parse", "HEAD").strip(), tag[1:]
    code = version_code(repo, commit)
    key = UploadKey(repo, settings)
    bundletool = Bundletool(repo)
    certificate = key.check(UPLOAD_SIGNER_SHA256 if expected is None else expected, ask, say)
    say(f"This is a rehearsal of {tag} from {commit}, and no release.")
    # No daemon: one would keep the password in its memory after the build.
    built = subprocess.run(["mise", "-C", str(repo), "exec", "--", "./gradlew", "--no-daemon", "--no-build-cache", ":app-android:playBundle"],
                           cwd=repo, stdin=subprocess.DEVNULL, check=False)
    need(built.returncode == 0, "playBundle failed, see above.")
    made = Path(repo, "app-android", "build", "outputs", "play", f"poctos-{version}.aab")
    need(made.is_file(), f"The build made no {made.name}: versionName is not {version}.")
    check_signed(made, Path(repo, GRADLE_BUNDLE), certificate, key, bundletool, version, code)
    signed = Path(repo, "build", "play", "rehearsal", f"poctos-{version}-rehearsal-{commit[:12]}.aab")
    signed.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(made, signed)
    leave(signed, say)
    say(f"NOT A RELEASE. If you upload it to a test on Google Play, code {code} is used up: raise versionCode before you tag "
        "(docs/RELEASING.md, \"Try a bundle before the tag\").")


def main(arguments, github, repo=TOOLS.parent):
    option = arguments[0] if arguments[:1] in (["--head"], ["--signed"]) else None
    arguments = arguments[1:] if option else arguments
    if len(arguments) != 1 or arguments[0].startswith("-"):
        print(__doc__, file=sys.stderr)
        return 1
    try:
        need(not release.NO_PLAY_BUNDLE, release.NO_PLAY_BUNDLE)
        if option == "--head":
            rehearse(repo, arguments[0], os.environ)
        else:
            sign_bundle(repo, arguments[0], os.environ, github, with_key=option is None)
    except EOFError:
        print("STOPPED: Not signed: the key was not confirmed.", file=sys.stderr)
        return 1
    except Stop as stop:
        return release.say_why(stop)
    return 0


if __name__ == "__main__":
    # In step with what Gradle prints, also into a file.
    sys.stdout.reconfigure(line_buffering=True)
    sys.exit(main(sys.argv[1:], release.GitHub()))

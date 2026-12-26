#!/usr/bin/env python3
"""Signs the APK that GitHub built from a release tag, on the maintainer's computer, and publishes it (docs/RELEASING.md, "Sign and publish").

  sign-release.py v1.0.0
  sign-release.py --no-publish v1.0.0    signs, changes nothing on GitHub, and leaves the APK in build/signing/v1.0.0 to try it
  sign-release.py --signed v1.0.0        publishes the APK that is signed already, and needs no key; also with --no-publish, to look at it
  sign-release.py --check v1.0.0         looks at the checkout, the tag and the secrets on GitHub, and needs no key and no draft
  sign-release.py --check-draft v1.0.0   looks at what GitHub built too, and signs nothing

scripts/release.sh calls it, with the key from the secret store where one is needed. .github/workflows/release.yml leaves a draft release with the
unsigned APK, the unsigned bundle for Google Play, their checksums and the list of what they are built from (SBOM). No signing key is on
GitHub. Where NO_PLAY_BUNDLE below has a sentence, there is no bundle yet, and none may be there. This takes the draft and stops with a
reason unless

- the checkout is clean and HEAD is a commit of origin/main, so what runs here is what main has; it need not be the tagged commit,
- HEAD and the tag are signed by a key of the file that git's setting gpg.ssh.allowedSignersFile names. It lies on this computer, outside
  the repository, so whoever can push to main cannot add a key to it,
- the tag is signed by a key of .github/allowed_signers on origin/main too, names a commit of main, and is the same tag on GitHub,
- GitHub holds no secret for workflows, neither in the repository nor in an environment,
- there is one draft for the tag, with the files expected and no others,
- the unsigned APK, the unsigned bundle and the SBOM have the workflow's checksums, and GitHub's attestation says that release.yml made
  them from that tag and commit. It says that the job that attests ran on a runner of GitHub's, and nothing of the runner that built,
- the keystore has the release certificate.

Then it signs with apksigner, v2 and v3, and checks the signed APK: the release key alone signed it, it is the unsigned one but for
the signature (tools/compare-apks.py), and it is poctos in the tag's version. It uploads the APK and its checksum, downloads both again
and compares them, takes the unsigned APK, the bundle and the checksums out of the draft, and makes the release public as the last step.
The bundle is signed by tools/sign-bundle.py and never put on the release.

Settings, as environment variables with the names that the Gradle build uses:

  POCTOS_RELEASE_KEYSTORE                  the keystore, a PKCS12 file outside the repository
  POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE    the file with its password; without it the keystore's path plus .password
  POCTOS_RELEASE_KEY_ALIAS                 the alias; poctos without it

This script does not read the password: keytool and apksigner get the name of its file.

After an interruption run it again. It looks at what the draft holds, repeats every check and goes on from there. A signed APK that is in
the draft already is not trusted but checked like a new one. What it needs in between is in build/signing/<tag>, and goes when
the release is public.

A release that is public already is not changed, but checked: its APK, its checksum, and the attestation of the SBOM.

It cannot vouch for itself: check who signed the commit before running it (docs/RELEASING.md, "Sign and publish").

Exit code: 0 the release is public, or signed with --no-publish, or fit to be signed with --check and --check-draft; 3 with --signed there is
no signed APK that fits; 1 something else is wrong. It needs git, gh 2.67.0 or newer (signed in as somebody who may write to the
repository), a JDK, and the Android build tools under ANDROID_HOME.
"""
import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.parse
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in the checkout, which has to stay clean
TOOLS = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location("check_release", TOOLS / "check-release.py")
check = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check)

REPOSITORY = "johnnycube/poctos"
WORKFLOW = f"{REPOSITORY}/.github/workflows/release.yml"
APPLICATION = "io.github.johnnycube.poctos"
# The certificate of the release key. tools/check-release.py holds it against the one that the documents and the website publish.
EXPECTED_SIGNER_SHA256 = "2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57"
BUILD_TOOLS = "37.0.0"
# Empty where release.yml builds the bundle for Google Play too; otherwise the sentence that says why it does not.
NO_PLAY_BUNDLE = ""
# No workflow needs a secret, so none may be there, whatever its name. One that is needed some day is named here.
ALLOWED_SECRETS = frozenset()
# The name under which release.yml hands on what it built; it stays there for some weeks (retention-days).
ARTIFACT = "unsigned"
LOCAL_SIGNERS = "gpg.ssh.allowedSignersFile"
# From 2.49.0 to 2.66.1 "gh attestation verify" could exit with 0 when there was no attestation (CVE-2025-25204).
GH = (2, 67, 0)
SIGNER = re.compile(r"^(?:Signer #[0-9]+|V[0-9.]+ Signer): certificate SHA-256 digest: ([0-9a-f]{64})$", re.MULTILINE)


class Stop(Exception):
    """Why the release is not signed or not published."""


class NotSigned(Stop):
    """There is no signed file yet, or none that fits: signing makes one."""


def need(condition, reason):
    if not condition:
        raise Stop(reason)


def run(*command, reason, binary=False):
    """What a command prints. When it fails: Stop, with [reason] and what the command said."""
    try:
        done = subprocess.run([str(part) for part in command], stdin=subprocess.DEVNULL, capture_output=True, check=False)
    except OSError as error:
        raise Stop(f"{reason} {command[0]}: {error.strerror}.") from error
    if done.returncode != 0:
        said = (done.stderr + (b"" if binary else done.stdout)).decode("utf-8", "replace").strip()
        raise Stop(f"{reason}\n{said}".strip())
    return done.stdout if binary else done.stdout.decode("utf-8", "replace")


def sha256(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()


class GitHub:
    """What this needs of GitHub, all of it through gh. Files are named by their id, so that a second file cannot stand in."""

    def __init__(self, gh="gh"):
        self.gh = gh

    def check_version(self):
        said = run(self.gh, "--version", reason="gh does not run.")
        found = re.match(r"gh version ([0-9]+)\.([0-9]+)\.([0-9]+)", said)
        need(found, f"gh does not say its version: {said.strip()}")
        need(tuple(map(int, found.groups())) >= GH, f"gh is {'.'.join(found.groups())}, and this needs {'.'.join(map(str, GH))} or newer.")

    def api(self, path, *options, binary=False):
        return run(self.gh, "api", *options, f"repos/{REPOSITORY}/{path}", reason=f"GitHub did not answer for {path}.", binary=binary)

    def pages(self, path, query=""):
        return json.loads(self.api(f"{path}?{query}per_page=100", "--paginate", "--slurp"))

    def release(self, tag):
        """The one release or draft of the tag."""
        found = [release for page in self.pages("releases") for release in page if release["tag_name"] == tag]
        need(found, f"There is no draft {tag} on GitHub. The workflow Release makes it: gh run list --workflow release.yml")
        need(len(found) == 1, f"There are {len(found)} releases or drafts {tag} on GitHub. Delete those that are not to be used.")
        return found[0]

    def artifact(self, tag, commit):
        """The zip file of what the newest run of the workflow for the tag built, or None when GitHub has none any more."""
        found = [artifact for page in self.pages("actions/artifacts", f"name={ARTIFACT}&") for artifact in page["artifacts"]
                 if not artifact["expired"] and artifact["workflow_run"]["head_branch"] == tag and artifact["workflow_run"]["head_sha"] == commit]
        if not found:
            return None
        return self.api(f"actions/artifacts/{max(artifact['id'] for artifact in found)}/zip", binary=True)

    def tag_object(self, tag):
        return json.loads(self.api(f"git/ref/tags/{tag}"))["object"]["sha"]

    def secrets(self):
        """The secrets that a workflow could read, and where they are."""
        places = [("the repository", "actions/secrets")]
        for page in self.pages("environments"):
            for environment in page["environments"]:
                name = environment["name"]
                places.append((f"the environment {name}", f"environments/{urllib.parse.quote(name, safe='')}/secrets"))
        return [f"{secret['name']} in {place}" for place, path in places for page in self.pages(path) for secret in page["secrets"]
                if secret["name"] not in ALLOWED_SECRETS]

    def check_attestation(self, file, tag, commit):
        run(self.gh, "attestation", "verify", file, "--repo", REPOSITORY, "--signer-workflow", WORKFLOW, "--source-ref", f"refs/tags/{tag}",
            "--source-digest", commit, "--deny-self-hosted-runners",
            reason=f"GitHub does not attest that release.yml made {file.name} from {tag}.")

    def download(self, asset, file):
        part = file.with_name(file.name + ".part")
        part.write_bytes(self.api(f"releases/assets/{asset['id']}", "-H", "Accept: application/octet-stream", binary=True))
        part.replace(file)

    def delete(self, asset):
        self.api(f"releases/assets/{asset['id']}", "--method", "DELETE")

    def upload(self, tag, file):
        run(self.gh, "release", "upload", tag, file, "--repo", REPOSITORY, reason=f"{file.name} was not uploaded.")

    def publish(self, tag):
        run(self.gh, "release", "edit", tag, "--repo", REPOSITORY, "--draft=false", "--verify-tag", reason=f"{tag} was not made public.")


class Jdk:
    """The programs of the JDK."""

    def __init__(self, settings):
        self.java = settings.get("JAVA_HOME")
        self.keytool = self.jdk("keytool")

    def jdk(self, tool):
        return Path(self.java, "bin", tool) if self.java else tool


class Keystore(Jdk):
    """A key in its keystore: where it is, by the settings that begin with [prefix]. The password stays in its file."""

    def __init__(self, repo, settings, prefix, alias):
        Jdk.__init__(self, settings)

        def path(value):
            return Path(repo, os.path.expanduser(value))

        keystore, password, password_file = f"{prefix}_KEYSTORE", f"{prefix}_KEYSTORE_PASSWORD", f"{prefix}_KEYSTORE_PASSWORD_FILE"
        need(settings.get(keystore), f"{keystore} is not set; it names the keystore.")
        need(not settings.get(password), f"{password} is set. This takes the password from a file only: unset it, and see {password_file}.")
        self.keystore = path(settings[keystore])
        self.password_file = path(settings.get(password_file) or f"{self.keystore}.password")
        self.alias = settings.get(f"{prefix}_KEY_ALIAS") or alias
        need(self.keystore.is_file(), f"The keystore {self.keystore} is not a file.")
        need(self.password_file.is_file(), f"The password file {self.password_file} is not a file; {password_file} names it.")

    def certificate(self):
        """The SHA-256 of the key's certificate, in lower case without colons."""
        certificate = run(self.keytool, "-exportcert", "-storetype", "PKCS12", "-keystore", self.keystore, "-storepass:file",
                          self.password_file, "-alias", self.alias, binary=True,
                          reason=f"The keystore does not open with the password of the file, or has no key {self.alias}.")
        return hashlib.sha256(certificate).hexdigest()


class BuildTools:
    """The Android build tools, and what they say of a signed APK. They need no key for it."""

    def __init__(self, settings):
        home = settings.get("ANDROID_HOME") or settings.get("ANDROID_SDK_ROOT")
        need(home, "ANDROID_HOME is not set; the Android build tools are under it.")
        self.tools = Path(home, "build-tools", BUILD_TOOLS)
        for tool in ("apksigner", "aapt2"):
            need((self.tools / tool).is_file(), f"{self.tools / tool} is missing: sdkmanager --install \"build-tools;{BUILD_TOOLS}\"")

    def check_signed(self, signed, unsigned, version, expected):
        """Who signed, how, what was signed, and that it is this app in this version. Without [unsigned], not what was signed."""
        apksigner = self.tools / "apksigner"
        report = run(apksigner, "verify", "--verbose", "--print-certs", signed, reason=f"The signature of {signed.name} does not verify.")
        # Android 11 and newer read v3; the run for older platforms shows that the v2 signature is there too.
        older = run(apksigner, "verify", "--verbose", "--print-certs", "--min-sdk-version", "24", signed,
                    reason=f"The v2 signature of {signed.name} does not verify.")
        for text in (report, older):
            need("Number of signers: 1" in text.splitlines() and set(SIGNER.findall(text)) == {expected},
                 f"{signed.name} is not signed by the release key alone.")
        need("Verified using v3 scheme (APK Signature Scheme v3): true" in report.splitlines(), f"{signed.name} has no v3 signature.")
        need("Verified using v2 scheme (APK Signature Scheme v2): true" in older.splitlines(), f"{signed.name} has no v2 signature.")
        if unsigned:
            run(sys.executable, "-I", "-B", TOOLS / "compare-apks.py", signed, unsigned,
                reason=f"{signed.name} is not the APK that GitHub built plus a signature.")
        badging = run(self.tools / "aapt2", "dump", "badging", signed, reason=f"{signed.name} cannot be read.").split("\n", 1)[0]
        need(f"name='{APPLICATION}'" in badging and f"versionName='{version}'" in badging,
             f"{signed.name} is not {APPLICATION} {version}: {badging}")


class Key(Keystore, BuildTools):
    """The release key, and what it signs with."""

    def __init__(self, repo, settings):
        Keystore.__init__(self, repo, settings, "POCTOS_RELEASE", "poctos")
        BuildTools.__init__(self, settings)

    def check_certificate(self, expected):
        """The right key, before it signs anything."""
        need(self.certificate() == expected, "The key in the keystore is not the release key.")

    def sign(self, unsigned, signed):
        """v2 and v3 without v1 and v4, as releaseApk signs. --alignment-preserved leaves every file of the APK where it is."""
        run(self.tools / "apksigner", "sign", "--ks", self.keystore, "--ks-type", "PKCS12", "--ks-key-alias", self.alias,
            "--ks-pass", f"file:{self.password_file}", "--v1-signing-enabled", "false", "--v2-signing-enabled", "true",
            "--v3-signing-enabled", "true", "--v4-signing-enabled", "false", "--alignment-preserved", "true",
            "--in", unsigned, "--out", signed, reason="The APK was not signed.")


def local_signers(repo):
    """The file with the keys that this computer trusts. What a pull brings must not reach it."""
    name = (check.git(repo, "config", "--type=path", "--get", LOCAL_SIGNERS) or "").strip()
    need(name, f"git's setting {LOCAL_SIGNERS} is not set; it names the file with your public key (docs/RELEASING.md, \"Sign and publish\").")
    file = Path(repo, name).resolve()
    need(file.is_file(), f"{file} is not a file; git's setting {LOCAL_SIGNERS} names it.")
    need(not file.is_relative_to(Path(repo).resolve()), f"{file} is inside the repository, where a pull can change it. Keep it elsewhere.")
    return file


def signed_by(repo, signers, *command):
    """Whether git finds a good SSH signature by a key of the file. One of OpenPGP or X.509 does not count: the file says nothing of those."""
    return check.git(repo, "-c", f"{LOCAL_SIGNERS}={signers}", "-c", "gpg.minTrustLevel=fully", "-c", "gpg.openpgp.program=false",
                     "-c", "gpg.x509.program=false", *command) is not None


def check_head(repo):
    """This checkout is what main has, and the maintainer signed it. The file with the keys that this computer trusts."""
    changes = run("git", "-C", repo, "status", "--porcelain", reason="This is no git checkout.").rstrip()
    need(not changes, f"The checkout has changes:\n{changes}")
    signers = local_signers(repo)
    need(signed_by(repo, signers, "verify-commit", "HEAD"), f"HEAD has no good signature by a key of {signers}. Look at who made the commit, "
         "and at what this script is now, before you run it again.")
    # .github/allowed_signers is read from origin/main, so it has to be the one of today: a key that was taken out counts no more.
    run("git", "-C", repo, "fetch", "--quiet", "origin", f"+refs/heads/main:{check.MAIN}", reason="origin/main was not fetched.")
    need(check.git(repo, "merge-base", "--is-ancestor", "HEAD", check.MAIN) is not None, "HEAD is no commit of origin/main.")
    return signers


def check_checkout(repo, tag):
    """The commit of the tag, once this checkout and the tag are what they should be."""
    signers = check_head(repo)
    wrong = check.signature_problems(repo, tag)
    need(not wrong, "\n".join(wrong))
    need(signed_by(repo, signers, "verify-tag", tag), f"The tag {tag} has no good signature by a key of {signers}.")
    commit = check.git(repo, "rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}").strip()
    need(check.git(repo, "merge-base", "--is-ancestor", commit, check.MAIN) is not None, f"{tag} names no commit of origin/main.")
    return commit


def check_tag_on_github(repo, tag, github):
    """The same tag, not only one that names the same commit."""
    here = check.git(repo, "rev-parse", "--verify", f"refs/tags/{tag}").strip()
    there = github.tag_object(tag)
    need(here == there, f"{tag} is another tag on GitHub: {there}, here {here}.")


class Files:
    """The names a release has on its way, and the folder that holds copies of them meanwhile."""

    def __init__(self, repo, tag, folder="signing"):
        name = f"poctos-{tag[1:]}"
        self.folder = Path(repo, "build", folder, tag)
        self.unsigned, self.bundle, self.sums, self.sbom, self.signed, self.checksum = (
            self.folder / file for file in (f"{name}-unsigned.apk", f"{name}-unsigned.aab", f"{name}-unsigned.sha256", f"{name}.cdx.json",
                                            f"{name}.apk", f"{name}.apk.sha256"))
        self.made = (self.unsigned, self.sbom) if NO_PLAY_BUNDLE else (self.unsigned, self.bundle, self.sbom)
        self.built = (*self.made, self.sums)
        self.published = (self.signed, self.checksum, self.sbom)

    def of(self, release):
        """The files of a release by name, all of them ones that belong there."""
        assets = {asset["name"]: asset for asset in release["assets"]}
        strange = sorted(set(assets) - {file.name for file in self.built + self.published})
        need(not strange, f"{release['tag_name']} on GitHub holds what does not belong there: {', '.join(strange)}")
        return assets


def uploaded(assets, file):
    return assets.get(file.name, {}).get("state") == "uploaded"


def get_built(files, assets, github, tag, commit):
    """Gets what the workflow built, and checks that it did."""
    for file in files.built:
        if uploaded(assets, file):
            github.download(assets[file.name], file)
        else:
            # Taken out of the draft by an earlier run, which happens only once the signed APK is in it: the copy of that run is used.
            need(file != files.sbom and uploaded(assets, files.signed) and file.is_file(),
                 f"The draft {tag} has no {file.name}. Delete the draft, and run the job draft of the workflow run again.")
    check_built(files, github, tag, commit)


def check_built(files, github, tag, commit):
    """The files here are the ones that the workflow built from the tag, wherever they were kept meanwhile."""
    expected = "".join(f"{sha256(file)}  {file.name}\n" for file in files.made)
    need(files.sums.read_bytes() == expected.encode(),
         f"One of {', '.join(file.name for file in files.made)} does not have the checksum that the workflow gave.")
    for file in files.made:
        github.check_attestation(file, tag, commit)


def put(github, tag, file, assets):
    """Uploads a file unless the draft has it, and says no if the draft has another one of that name."""
    if file.name in assets and not uploaded(assets, file):
        github.delete(assets[file.name])  # an upload that was cut off
    if not uploaded(assets, file):
        github.upload(tag, file)
        assets = {asset["name"]: asset for asset in github.release(tag)["assets"]}
        need(uploaded(assets, file), f"{file.name} did not arrive on GitHub.")
    copy = file.with_name(file.name + ".uploaded")
    github.download(assets[file.name], copy)
    need(copy.read_bytes() == file.read_bytes(), f"{file.name} in the draft is not the file made here. Look where it comes from, then delete it there.")
    copy.unlink()


def check_public(files, release, github, tools, commit, version, expected):
    """A release that is public already, as far as it can be checked now. Whether its APK was compared with the one GitHub built."""
    tag, names = release["tag_name"], sorted(file.name for file in files.published)
    need(sorted(asset["name"] for asset in release["assets"] if asset["state"] == "uploaded") == names and len(release["assets"]) == len(names),
         f"It does not hold exactly {', '.join(names)}.")
    need(not release["prerelease"], "It is marked as a prerelease, which Obtainium skips.")
    assets = files.of(release)
    files.folder.mkdir(parents=True, exist_ok=True)
    for file in files.published:
        github.download(assets[file.name], file)
    need(files.checksum.read_bytes() == f"{sha256(files.signed)}  {files.signed.name}\n".encode(),
         f"{files.signed.name} does not have the published checksum.")
    github.check_attestation(files.sbom, tag, commit)
    # The unsigned APK is gone from GitHub by now; an earlier run may have left it here.
    built = files.unsigned.is_file()
    if built:
        github.check_attestation(files.unsigned, tag, commit)
    tools.check_signed(files.signed, files.unsigned if built else None, version, expected)
    return built


def sign_once(files, key, version, expected, say):
    """Signs, unless an earlier run left a signed APK here that fits: the one that was tried is then the one that goes out."""
    if files.signed.is_file():
        try:
            key.check_signed(files.signed, files.unsigned, version, expected)
            say(f"{files.signed.name} was signed here before and is used.")
            return
        except Stop:
            files.signed.unlink()
    key.sign(files.unsigned, files.signed)


def signed_before(files, tools, version, expected, say):
    """The signed APK that an earlier run left here."""
    if not files.signed.is_file():
        raise NotSigned(f"There is no signed APK of {files.signed.name.removesuffix('.apk')} here or in the draft.")
    try:
        tools.check_signed(files.signed, files.unsigned, version, expected)
    except Stop as stop:
        raise NotSigned(f"The APK here does not fit, so it has to be signed again.\n{stop}") from stop
    say(f"{files.signed.name} was signed here before and is used.")


def check_source(repo, tag, github, say):
    """What is looked at before any key: this checkout, the tag, and that GitHub holds no secret. The commit of the tag."""
    need(check.TAG.fullmatch(tag), f"A release tag looks like v1.2.3, not {tag!r}.")
    github.check_version()
    commit = check_checkout(repo, tag)
    check_tag_on_github(repo, tag, github)
    say(f"{tag} is signed and names {commit}.")
    secrets = github.secrets()
    need(not secrets, f"GitHub holds a secret, and no workflow needs one: {', '.join(secrets)}. Delete it (docs/RELEASING.md, \"No secret\").")
    return commit


def sign_release(repo, tag, settings, github, expected=EXPECTED_SIGNER_SHA256, say=print, publish=True, with_key=True, check_only=False):
    """Signs and publishes. Without a key it takes the APK that is signed already, and with [check_only] it stops at what GitHub built."""
    commit = check_source(repo, tag, github, say)
    version, expected = tag[1:], expected.replace(":", "").lower()
    files = Files(repo, tag)
    release = github.release(tag)
    names = {file.name for file in files.published}
    with_key = with_key and not check_only
    tools = Key(repo, settings) if with_key else BuildTools(settings)
    if not release["draft"]:
        try:
            compared = check_public(files, release, github, tools, commit, version, expected)
        except Stop as stop:
            raise Stop(f"{tag} is public, but something is wrong with it. Look at it on GitHub now (docs/RELEASING.md, \"If a step fails\").\n{stop}") from stop
        shutil.rmtree(files.folder)
        say(f"{files.signed.name} is signed by the release key alone, is {APPLICATION} {version} and has the published checksum.")
        say("It is the one GitHub built plus the signature." if compared else
            "It was not compared with the one GitHub built, which is not here any more: verify-release.yml builds the tag again and compares.")
        say(f"{tag} is public already. Nothing was changed.")
        return
    need(not release["prerelease"], f"The draft {tag} is marked as a prerelease, which Obtainium skips.")
    assets = files.of(release)

    if with_key:
        tools.check_certificate(expected)
    files.folder.mkdir(parents=True, exist_ok=True)
    get_built(files, assets, github, tag, commit)
    say(f"GitHub built {files.unsigned.name}, SHA-256 {sha256(files.unsigned)}.")
    if check_only:
        say(f"It built {' and '.join(file.name for file in files.made[1:])} too. All of them have their checksums and GitHub's attestation.")
        return

    if uploaded(assets, files.signed):
        say("The draft holds a signed APK already; it is checked like a new one.")
        github.download(assets[files.signed.name], files.signed)
    elif with_key:
        sign_once(files, tools, version, expected, say)
    else:
        signed_before(files, tools, version, expected, say)
    tools.check_signed(files.signed, files.unsigned, version, expected)
    files.checksum.write_text(f"{sha256(files.signed)}  {files.signed.name}\n", encoding="utf-8")
    say(f"{files.signed.name} is that APK plus the signature of the release key, SHA-256 {sha256(files.signed)}.")
    if not publish:
        say(f"Nothing was changed on GitHub. The APK to try: {files.signed}")
        return
    put(github, tag, files.signed, assets)
    put(github, tag, files.checksum, assets)

    for file in (files.sums, files.bundle, files.unsigned):
        if file.name in assets:
            github.delete(assets[file.name])
    # As it is now, not as it was at the start.
    release = github.release(tag)
    need(release["draft"], f"{tag} became public while this ran. Look at it on GitHub now.")
    need(sorted((asset["name"], asset["state"]) for asset in release["assets"]) == sorted((name, "uploaded") for name in names),
         f"The draft {tag} does not hold exactly {', '.join(sorted(names))}.")
    for file in files.published:
        put(github, tag, file, files.of(release))
    check_tag_on_github(repo, tag, github)
    github.publish(tag)
    need(not github.release(tag)["draft"], f"{tag} is still a draft on GitHub.")
    shutil.rmtree(files.folder)
    say(f"{tag} is public: https://github.com/{REPOSITORY}/releases/tag/{tag}")


def say_why(stop):
    """The exit code. scripts/release.sh asks with --signed whether there is something to sign: that is no fault."""
    signed = not isinstance(stop, NotSigned)
    print(f"{'STOPPED' if signed else 'Not signed yet'}: {stop}", file=sys.stderr)
    return 1 if signed else 3


OPTIONS = {
    (): {},
    ("--no-publish",): {"publish": False},
    ("--signed",): {"with_key": False},
    ("--signed", "--no-publish"): {"with_key": False, "publish": False},
    ("--check-draft",): {"check_only": True},
    ("--check",): None,
}


def main(arguments, github, repo=TOOLS.parent):
    *options, tag = arguments or [""]
    if tuple(options) not in OPTIONS or not tag or tag.startswith("-"):
        print(__doc__, file=sys.stderr)
        return 1
    how = OPTIONS[tuple(options)]
    try:
        if how is None:
            check_source(repo, tag, github, print)
        else:
            sign_release(repo, tag, os.environ, github, **how)
    except Stop as stop:
        return say_why(stop)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:], GitHub()))

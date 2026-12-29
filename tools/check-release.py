#!/usr/bin/env python3
"""Checks the commit that is to become a release, before its tag is made, and then the tag (docs/RELEASING.md, "Release steps").

  check-release.py v1.0.0             before the tag is made
  check-release.py --tagged v1.0.0    after it, before it is pushed; .github/workflows/release.yml runs the same before it builds

It reads the commit HEAD, not the working tree, since that is what the tag will name:

- the tag looks like v1.2.3 and does not exist yet; with --tagged, it exists, carries its own name, names HEAD and is signed by
  a key of .github/allowed_signers. That file is read from origin/main, not from the tagged commit, so this check accepts no tag by
  a key that was taken out of it. The workflow runs the check of the tagged commit, and commits from before it have none:
  what keeps others from a release is the ruleset for the tags on GitHub, and that tools/sign-release.py checks the signature of the tag
  once more on the maintainer's computer, also against a file of keys kept there (docs/RELEASING.md, "Who may sign a tag"),
- HEAD is a commit of origin/main,
- docs/releases/<tag>.md holds the release notes,
- versionName in app-android/build.gradle.kts is the tag's version,
- versionCode is higher than in every release tag of this clone: Android installs no lower one over a higher one,
- fastlane/metadata/android/en-US/changelogs/<versionCode>.txt holds what the stores show of the release:
  written, at most 500 characters, and no longer the placeholder,
- the listing beside it fits Google Play, which allows the least: a title of at most 30 characters, a short text of 80, a full
  text of 4000, and a feature graphic of 1024 x 500 pixels,
- F-Droid's build server deletes no line of a tracked build.gradle(.kts) outside a signingConfigs block. It deletes the lines
  that look like signing before it builds (remove_signing_keys of fdroidserver), whatever else they do,
- gradle/libs.versions.toml names one release of talos-kmp, as 1.2.3, which the build takes from Maven Central, and
  gradle/verification-metadata.xml has sums of its files in that version,
- gradle.properties does not set taloskmp.local, which takes talos-kmp from a checkout. The build itself refuses it in CI and for
  the tasks that sign, from wherever it comes,
- tools/sign-release.py, verify-release.yml, SECURITY.md, docs/RELEASING.md, the website and the draft for F-Droid give one and the
  same fingerprint of the release certificate, with colons or without. If the Gradle build names one too, ReleaseSigningTest in
  build-logic holds it against them,
- once PLAY_SIGNERS_SHA256 names the certificates of Google Play, the documents and the website give those too, and what is about the
  release key alone does not. While it is empty, any other fingerprint than that of the release certificate is refused.

Exit code: 0 everything fits, 1 something does not. Python 3 and git are enough.
"""
import re
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

TAG = re.compile(r"v[0-9]+\.[0-9]+\.[0-9]+")
BUILD_FILE = "app-android/build.gradle.kts"
CATALOG = "gradle/libs.versions.toml"
SUMS = "gradle/verification-metadata.xml"
PROPERTIES = "gradle.properties"
LOCAL = "taloskmp.local"
MAIN = "refs/remotes/origin/main"
SIGNERS = ".github/allowed_signers"
# Every place that tells a person or a machine which certificate a release has. In these files 64 hexadecimal digits are its fingerprint
# without colons, but for the sum of a tool after "sha256: " in the workflow.
FINGERPRINT = re.compile(r"\b(?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}\b|(?<!\bsha256: )\b[0-9A-Fa-f]{64}\b")
RELEASE_KEY_FILES = (
    "tools/sign-release.py",
    ".github/workflows/verify-release.yml",
    "docs/fdroid/io.github.johnnycube.poctos.yml",
)
# These speak of every channel, so they also give the certificates of Google Play once those are known.
CHANNEL_FILES = (
    "SECURITY.md",
    "docs/RELEASING.md",
    "site/content/docs/install.md",
)
FINGERPRINT_FILES = RELEASE_KEY_FILES + CHANNEL_FILES
# The SHA-256 of the certificate of every key with which Google signs what it gives to phones, as "AB:CD:..." in quotes with a comma after
# each. The Play Console may not show all of them; apksigner on an APK that Google built does. Neither the release certificate nor that of the
# upload key belongs here. Empty: not known yet, and nothing is said about them.
PLAY_SIGNERS_SHA256 = (
    # Android 16 and older see this one alone (docs/RELEASING.md, "The keys of Google Play").
    "65:FE:4F:13:4C:40:25:B9:56:C8:0B:16:76:4C:EB:84:38:2D:4A:E3:48:C2:F4:17:BD:50:09:50:EF:6B:07:5D",
    # Android 17 and newer see the next two. The Console shows them.
    "CC:0D:92:7E:E4:86:4D:AB:14:17:96:D7:A0:63:3E:7C:80:00:CD:5B:F3:18:BE:AC:61:28:E5:B2:BA:AC:D4:9E",
    # The one that the Console shows as "PQC": the post-quantum key beside the one above.
    "D1:55:00:59:0B:4D:A7:E3:3E:9B:98:09:E5:50:17:D8:EB:4C:8A:84:BB:8D:99:57:16:7B:4E:50:AB:04:6B:AB",
)
# Its UPLOAD_SIGNER_SHA256 is the only fingerprint in it.
UPLOAD_KEY_FILE = "tools/sign-bundle.py"
LISTING = "fastlane/metadata/android/en-US"
CHANGELOGS = f"{LISTING}/changelogs"
# The characters each text of the listing may have.
TEXTS = {"title.txt": 30, "short_description.txt": 80, "full_description.txt": 4000}
FEATURE_GRAPHIC = f"{LISTING}/images/featureGraphic.png"
FEATURE_GRAPHIC_SIZE = (1024, 500)
# fdroidserver/common.py, remove_signing_keys: a signingConfigs block goes whole, and so does each line like these.
FDROID_BLOCK = re.compile(r"^[\t ]*signingConfigs[ \t]*{[ \t]*$")
FDROID_LINES = (
    re.compile(r"^[\t ]*signingConfig\s*[= ]\s*[^ ]*$"),
    re.compile(r".*android\.signingConfigs\.[^{]*$"),
    re.compile(r".*release\.signingConfig *= *"),
)
FDROID_COMMENT = re.compile(r"[ ]*//")
# fdroidserver also joins lines that end in a backslash first; the Kotlin DSL has no such lines, so they are not looked at.
BUILD_FILES = re.compile(r"(^|/)build\.gradle(\.kts)?$")


def git(repo, *arguments):
    """What git prints, or None when it fails."""
    done = subprocess.run(["git", "-C", str(repo), *arguments], capture_output=True, text=True, check=False)
    return done.stdout if done.returncode == 0 else None


def listing_problems(repo):
    """What of the listing in HEAD the stores would not take."""
    wrong = []
    for name, most in TEXTS.items():
        text = (git(repo, "show", f"HEAD:{LISTING}/{name}") or "").strip()
        if not text:
            wrong.append(f"{LISTING}/{name} is missing or empty in HEAD; the stores show it.")
        elif len(text) > most:
            wrong.append(f"{LISTING}/{name} has {len(text)} characters; the stores take {most}.")
    done = subprocess.run(["git", "-C", str(repo), "show", f"HEAD:{FEATURE_GRAPHIC}"], capture_output=True, check=False)
    # A PNG begins with its signature and the chunk IHDR, which begins with the width and the height.
    header = done.stdout[:24]
    if done.returncode != 0:
        wrong.append(f"{FEATURE_GRAPHIC} is missing in HEAD; Google Play asks for one.")
    elif len(header) < 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        wrong.append(f"{FEATURE_GRAPHIC} is no PNG.")
    elif struct.unpack(">II", header[16:]) != FEATURE_GRAPHIC_SIZE:
        size, needed = (" x ".join(map(str, pair)) for pair in (struct.unpack(">II", header[16:]), FEATURE_GRAPHIC_SIZE))
        wrong.append(f"{FEATURE_GRAPHIC} is {size}, not {needed}.")
    return wrong


def property_names(text):
    """The names a .properties file sets, read as Java reads them: after a name comes =, : or a blank, and \\ escapes."""
    names, line = [], ""
    parts = re.split(r"\r\n|\n|\r", text)
    for number, part in enumerate(parts, 1):
        part = part.lstrip(" \t\f")
        if not line and part[:1] in ("#", "!"):
            continue
        line += part
        if len(line) - len(line.rstrip("\\")) & 1:
            line = line[:-1]  # goes on in the next one, if there is one
            if number < len(parts):
                continue
        name = re.match(r"(?:\\.|[^\\=: \t\f])*", line).group()
        names.append(re.sub(r"\\(?:u([0-9a-fA-F]{4})|(.))", lambda it: chr(int(it[1], 16)) if it[1] else it[2], name))
        line = ""
    return names


def version_code(build_file):
    found = re.findall(r"^\s*versionCode = ([0-9]+)\s*$", build_file or "", re.MULTILINE)
    return int(found[0]) if len(found) == 1 else None


def fdroid_deletes(build_file):
    """The numbers of the lines outside the signingConfigs block that F-Droid's build server deletes."""
    deleted, opened = [], 0
    for number, line in enumerate(build_file.splitlines(keepends=True), 1):
        if FDROID_COMMENT.match(line):
            continue
        if opened > 0:
            opened += line.count("{") - line.count("}")
        elif FDROID_BLOCK.match(line):
            opened = 1
        elif any(pattern.match(line) for pattern in FDROID_LINES):
            deleted.append(number)
    return deleted


def signature_problems(repo, tag):
    """What is wrong with the tag itself, whatever commit is checked out."""
    ref = f"refs/tags/{tag}"
    kind = (git(repo, "cat-file", "-t", ref) or "").strip()
    if not kind:
        return [f"The tag {tag} does not exist in this clone."]
    if kind != "tag":
        return [f"{tag} is a bare name of a commit, with no signature; make it with git tag -s."]
    wrong = []
    # A signed tag that was pushed under another name keeps its own name inside.
    inside = (git(repo, "for-each-ref", "--format=%(tag)", ref) or "").strip()
    if inside != tag:
        wrong.append(f"The tag {tag} is named {inside} inside.")
    signers = git(repo, "show", f"{MAIN}:{SIGNERS}")
    if signers is None:
        return wrong + [f"{SIGNERS} is missing on origin/main; it holds the keys that may sign a release."]
    with tempfile.TemporaryDirectory() as folder:
        file = Path(folder, "allowed_signers")
        file.write_text(signers, encoding="utf-8")
        if git(repo, "-c", f"gpg.ssh.allowedSignersFile={file}", "tag", "-v", tag) is None:
            wrong.append(f"The tag {tag} has no good signature by a key of {SIGNERS} on origin/main.")
    return wrong


def tag_problems(repo, tag):
    """What is wrong with the tag as the name of HEAD."""
    wrong = signature_problems(repo, tag)
    named = git(repo, "rev-parse", "--verify", "--quiet", f"refs/tags/{tag}^{{commit}}")
    if named is not None and named != git(repo, "rev-parse", "HEAD"):
        wrong.append(f"The tag {tag} does not name HEAD.")
    return wrong


def fingerprints(text):
    """The fingerprints in a text, all in one form."""
    return {":".join(re.findall("..", found.replace(":", "").upper())) for found in FINGERPRINT.findall(text or "")}


def fingerprint_problems(repo):
    """What is wrong with the fingerprints that the tools check and the documents publish."""
    if not all(FINGERPRINT.fullmatch(text) for text in PLAY_SIGNERS_SHA256):
        return ["PLAY_SIGNERS_SHA256 in tools/check-release.py holds something that is no SHA-256 fingerprint."]
    wrong, places = [], {}
    play = fingerprints(" ".join(PLAY_SIGNERS_SHA256))
    if play & fingerprints(git(repo, "show", f"HEAD:{UPLOAD_KEY_FILE}")):
        wrong.append(f"PLAY_SIGNERS_SHA256 names the upload certificate of {UPLOAD_KEY_FILE}; no installed app carries that one.")
    for path in FINGERPRINT_FILES:
        found = fingerprints(git(repo, "show", f"HEAD:{path}"))
        if path in RELEASE_KEY_FILES and found & play:
            wrong.append(f"{path} gives a certificate of Google Play; it is about the release key alone.")
        elif not found - play:
            wrong.append(f"{path} does not give the fingerprint of the release certificate.")
        if path in CHANNEL_FILES:
            wrong += [f"{path} does not give the certificate {text[:11]}... of Google Play." for text in sorted(play - found)]
        for text in found - play:
            places.setdefault(text, []).append(path)
    if len(places) > 1:
        said = "; ".join(f"{text[:11]}... in {', '.join(paths)}" for text, paths in sorted(places.items()))
        wrong.append(f"The fingerprint of the release certificate is not the same everywhere: {said}.")
    return wrong


def problems(repo, tag, tagged=False):
    """(what is wrong, what was found) as two lists of sentences."""
    if not TAG.fullmatch(tag):
        return [f"A release tag looks like v1.2.3, not {tag!r}."], []
    wrong, found = [], []
    version = tag[1:]
    if tagged:
        wrong += tag_problems(repo, tag)
    elif git(repo, "rev-parse", "--verify", "--quiet", f"refs/tags/{tag}") is not None:
        wrong.append(f"The tag {tag} exists already; a tag is never moved.")
    if git(repo, "merge-base", "--is-ancestor", "HEAD", MAIN) is None:
        wrong.append("HEAD is no commit of origin/main (git fetch); a release is made from main.")

    notes = f"docs/releases/{tag}.md"
    if not (git(repo, "show", f"HEAD:{notes}") or "").strip():
        wrong.append(f"{notes} is missing or empty in HEAD; it holds the release notes.")

    build_file = git(repo, "show", f"HEAD:{BUILD_FILE}") or ""
    names = re.findall(r'^\s*versionName = "([^"]*)"\s*$', build_file, re.MULTILINE)
    if names != [version]:
        wrong.append(f"versionName in {BUILD_FILE} is {', '.join(names) or 'not there'}, not {version}.")

    code = version_code(build_file)
    codes = []
    for name in (git(repo, "tag", "--list", "v*") or "").split():
        if TAG.fullmatch(name) and name != tag:
            earlier = version_code(git(repo, "show", f"refs/tags/{name}:{BUILD_FILE}"))
            if earlier is None:
                wrong.append(f"The versionCode of {name} cannot be read.")
            else:
                codes.append((earlier, name))
    if code is None:
        wrong.append(f"{BUILD_FILE} has no one line 'versionCode = <number>'.")
    elif not codes:
        found.append(f"versionCode {code}, compared with nothing: no release tag in this clone (git fetch --tags).")
    elif code <= max(codes)[0]:
        wrong.append(f"versionCode {code} is not higher than {max(codes)[0]}, the one of {max(codes)[1]}.")
    else:
        found.append(f"versionCode {code}, after {max(codes)[0]} of {max(codes)[1]}.")

    # The changelog is named by the code, so it is looked for only once the code is right.
    if code is not None and not (codes and code <= max(codes)[0]):
        changelog = f"{CHANGELOGS}/{code}.txt"
        text = (git(repo, "show", f"HEAD:{changelog}") or "").strip()
        if not text:
            wrong.append(f"{changelog} is missing or empty in HEAD; the stores show it.")
        elif "PLACEHOLDER" in text:
            wrong.append(f"{changelog} is still the placeholder; write what the release changes.")
        elif len(text) > 500:
            wrong.append(f"{changelog} has {len(text)} characters; the stores show 500.")

    wrong += listing_problems(repo)

    # remove_signing_keys walks the whole tree, so every build file counts, not only the app's.
    for path in (git(repo, "ls-tree", "-r", "--name-only", "HEAD") or "").splitlines():
        if not BUILD_FILES.search(path):
            continue
        deleted = fdroid_deletes(git(repo, "show", f"HEAD:{path}") or "")
        if deleted:
            lines = ", ".join(map(str, deleted))
            wrong.append(f"F-Droid's build server deletes line {lines} of {path}, as it looks like signing; write it so "
                         "that it stays.")

    library = re.findall(r'^talos-kmp = "([^"]*)"', git(repo, "show", f"HEAD:{CATALOG}") or "", re.MULTILINE)
    if len(library) != 1 or not TAG.fullmatch(f"v{library[0]}"):
        wrong.append(f"talos-kmp in {CATALOG} is {', '.join(library) or 'not there'}, not one release like 1.2.3.")
    elif not re.search(rf'group="io\.github\.johnnycube" name="talos-kmp-[a-z-]+" version="{re.escape(library[0])}"',
                       git(repo, "show", f"HEAD:{SUMS}") or ""):
        wrong.append(f"{SUMS} has no sum of talos-kmp {library[0]}.")
    else:
        found.append(f"talos-kmp {library[0]}, from Maven Central.")
    # systemProp.org.gradle.project.<name> sets a property too.
    if any(name.endswith(LOCAL) for name in property_names(git(repo, "show", f"HEAD:{PROPERTIES}") or "")):
        wrong.append(f"{PROPERTIES} sets taloskmp.local; a release takes talos-kmp from Maven Central.")
    wrong += fingerprint_problems(repo)
    return wrong, found


def main(arguments, repo=Path(__file__).resolve().parent.parent):
    tagged = arguments[:1] == ["--tagged"]
    names = arguments[1:] if tagged else arguments
    if len(names) != 1:
        print(__doc__, file=sys.stderr)
        return 1
    wrong, found = problems(repo, names[0], tagged)
    for line in found:
        print(line)
    for line in wrong:
        print(f"WRONG: {line}")
    if not wrong:
        print(f"OK: {names[0]} can be released." if tagged else f"OK: HEAD can be tagged {names[0]}.")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

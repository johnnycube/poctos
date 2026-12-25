#!/usr/bin/env python3
"""Compares two APKs byte for byte, all but their signature, and names what differs.

  compare-apks.py A B    A and B are each an APK, or a checkout of poctos whose release APK is built already
  compare-apks.py --content A PLAY...    A as above, PLAY the APK or all the APKs that Google Play gives a phone

It is the check behind "two independent builds give the identical APK" (docs/RELEASING.md, "Reproduce a release"): a
published, signed APK against the unsigned one of one's own build, or the builds of two machines.

The signature is the APK Signing Block, which signing puts between the last file and the list of files. Left out of the
comparison are that block, the zero bytes that align its start, and the one offset that moves with it. Everything else
must be equal: the files, their order, times, modes, compression and alignment, and every byte between them. The block
itself may hold the v2, v3 and v3.1 signatures and padding, nothing else: what other blocks say, nobody could rebuild.
A v1 (JAR) signature lies in files under META-INF, which count as any other file; poctos has none.

With --content it compares what is in the files, for APKs that were built from the bundle for Google Play (docs/RELEASING.md,
"Verify a Play build"). Google builds and signs those, so they are never the same byte for byte. Compared are the code (every
dex file), the native libraries and the assets: one that is changed, extra or missing fails. A processor type whose libraries are
all absent is named, since a phone gets only its own. Not compared, and said so: the manifest, the resources and the baseline
profile, which have another form there. Files in META-INF and other files beside the code are listed where they differ and fail
nothing.

It does not check who signed. `apksigner verify --print-certs` does, see docs/RELEASING.md, "Verify".

Exit code: 0 the same, 1 something differs, 2 the comparison could not be made. Python 3 alone is enough.
"""
import hashlib
import re
import struct
import sys
import zlib
from pathlib import Path

SIGNATURE_IDS = {0x7109871A: "v2", 0xF05368C0: "v3", 0x1B93AD61: "v3.1", 0x42726577: "padding"}
OTHER_IDS = {0x504B4453: "dependency list for Google Play", 0x2146444E: "Google Play metadata", 0x6DFF800D: "source stamp"}
BLOCK_MAGIC = b"APK Sig Block 42"
ALIGNMENT = 4096  # the signing block starts at a multiple of it, after zero bytes
# Where `./gradlew :app-android:assembleRelease` and `releaseApk` leave the release APK.
OUTPUTS = ("app-android/build/outputs/apk/release", "app-android/build/outputs/release")
LOCAL, CENTRAL, END = b"PK\x03\x04", b"PK\x01\x02", b"PK\x05\x06"
FIELDS = ("version made by", "version needed", "flags", "compression", "time", "date", "CRC-32", "compressed size", "size",
          "name length", "extra length", "comment length", "disk", "internal attributes", "mode", "offset")
# --content: what lies in the root as code, and what has another form in an APK that was built from a bundle.
DEX = re.compile(r"[^/]+\.dex")
LIBRARY = re.compile(r"lib/([^/]+)/.+")
OTHER_FORM = re.compile(r"AndroidManifest\.xml|resources\.arsc|res/.*|assets/dexopt/baseline\.profm?", re.DOTALL)


class CannotCompare(Exception):
    pass


class Entry:
    """One file of an APK: its record in the list of files, its own header and its bytes."""

    def __init__(self, apk, record, name, extra, comment):
        self.name, self.extra, self.comment = name, extra, comment
        self.fields = dict(zip(FIELDS, record))
        self.offset = self.fields.pop("offset")
        # They follow from the name, the extra field and the comment, which are compared themselves.
        for length in ("name length", "extra length", "comment length"):
            del self.fields[length]
        header = apk.files[self.offset:self.offset + 30]
        if len(header) < 30 or header[:4] != LOCAL:
            raise CannotCompare(f"{apk.path}: no file header for {name}")
        name_length, extra_length = struct.unpack("<HH", header[26:30])
        data = self.offset + 30 + name_length + extra_length
        self.header = apk.files[self.offset:data]
        self.data_offset = data
        self.packed = apk.files[data:data + self.fields["compressed size"]]
        if len(self.packed) != self.fields["compressed size"]:
            raise CannotCompare(f"{apk.path}: {name} is cut short")

    def content(self):
        if self.fields["compression"] == 0:
            return self.packed
        try:
            return zlib.decompress(self.packed, -15)
        except zlib.error:
            return None


class Apk:
    def __init__(self, path):
        self.path = path
        try:
            data = Path(path).read_bytes()
        except OSError as error:
            raise CannotCompare(f"{path}: {error.strerror}") from error
        end = data.rfind(END)
        if end < 0 or len(data) < end + 22:
            raise CannotCompare(f"{path}: not an APK, it has no end of a zip file")
        self.count, size, start, comment = struct.unpack("<HIIH", data[end + 10:end + 22])
        if end + 22 + comment != len(data) or start + size != end:
            raise CannotCompare(f"{path}: not an APK as the build tools write it, the list of files does not end the file")
        self.list = data[start:end]
        # The end record without the offset of the list, which moves with the signature.
        self.end = data[end:end + 16] + data[end + 20:]
        self.files, self.blocks = self._split(data, start)
        self.signed = self.blocks is not None
        self.entries = self._entries()

    def _split(self, data, start):
        """The bytes of the files, and the ids in the signing block behind them, None without one."""
        if data[start - 16:start] != BLOCK_MAGIC:
            return data[:start], None
        size = struct.unpack("<Q", data[start - 24:start - 16])[0]
        begin = start - size - 8
        if size < 24 or begin < 0 or struct.unpack("<Q", data[begin:begin + 8])[0] != size:
            raise CannotCompare(f"{self.path}: the signing block is damaged")
        blocks, at, stop = [], begin + 8, start - 24
        while at < stop:
            length = struct.unpack("<Q", data[at:at + 8])[0] if at + 12 <= stop else 0
            if length < 4 or at + 8 + length > stop:
                raise CannotCompare(f"{self.path}: the signing block is damaged")
            blocks.append(struct.unpack("<I", data[at + 8:at + 12])[0])
            at += 8 + length
        return data[:begin], blocks

    def _entries(self):
        entries, at = {}, 0
        for _ in range(self.count):
            record = self.list[at:at + 46]
            if len(record) < 46 or record[:4] != CENTRAL:
                raise CannotCompare(f"{self.path}: the list of files is damaged")
            values = struct.unpack("<6H3I5H2I", record[4:])
            lengths = values[9:12]
            parts, part = [], at + 46
            for length in lengths:
                parts.append(self.list[part:part + length])
                part += length
            name = parts[0].decode("utf-8", "backslashreplace")
            if name in entries:
                raise CannotCompare(f"{self.path}: {name} is in it twice")
            entries[name] = Entry(self, values, name, parts[1], parts[2])
            at = part
        if at != len(self.list):
            raise CannotCompare(f"{self.path}: the list of files is damaged")
        return entries


def same_files(a, b):
    """Whether the bytes before the list of files are equal, all but the zeros that align a signing block."""
    if a.files == b.files:
        return True
    short, long = sorted((a, b), key=lambda apk: len(apk.files))
    rest = long.files[len(short.files):]
    return long.signed and len(long.files) % ALIGNMENT == 0 and len(rest) < ALIGNMENT and not any(rest) \
        and long.files.startswith(short.files)


def entry_differences(a, b):
    found = []
    for field, value in a.fields.items():
        if value != b.fields[field] and field not in ("CRC-32", "compressed size", "size"):
            found.append(f"{field} {value:#x} and {b.fields[field]:#x}")
    if a.extra != b.extra or a.comment != b.comment:
        found.append("extra field or comment in the list of files")
    if a.packed != b.packed:
        one, two = a.content(), b.content()
        if one is None or two is None or one != two:
            def digest(content):
                return "unreadable" if content is None else f"{len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()[:16]}"
            found.append(f"content: {digest(one)} and {digest(two)}")
        else:
            found.append("the same content, compressed differently, as by a JDK with another zlib")
    return found


def differences(a, b):
    """One line per difference between the APKs, signature aside; empty when they are the same."""
    lines = []
    for apk in (a, b):
        for block in apk.blocks or ():
            if block not in SIGNATURE_IDS:
                lines.append(f"signing block of {apk.path}: holds {block:#x}, {OTHER_IDS.get(block, 'unknown')}, which is no signature")
    if same_files(a, b) and a.list == b.list and a.end == b.end:
        return lines
    named = len(lines)
    lines += [f"{name}: only in {a.path}" for name in a.entries if name not in b.entries]
    lines += [f"{name}: only in {b.path}" for name in b.entries if name not in a.entries]
    both = [name for name in a.entries if name in b.entries]
    padded = []
    for name in both:
        found = entry_differences(a.entries[name], b.entries[name])
        lines += [f"{name}: {difference}" for difference in found]
        if not found and a.entries[name].header != b.entries[name].header:
            padded.append(name)
    if padded:
        # Mostly the consequence of another difference before them, or of `apksigner sign`, which aligns every file anew.
        more = f" and {len(padded) - 3} more" if len(padded) > 3 else ""
        lines.append(f"{', '.join(padded[:3])}{more}: only the header before the file, with its alignment, differs")
    for what, key in (("list of files", None), ("file", lambda entry: entry.offset)):
        orders = []
        for apk in (a, b):
            entries = apk.entries.values() if key is None else sorted(apk.entries.values(), key=key)
            orders.append([entry.name for entry in entries if entry.name in a.entries and entry.name in b.entries])
        first = next((pair for pair in zip(*orders) if pair[0] != pair[1]), None)
        if first:
            lines.append(f"order in the {what}: {first[0]} and {first[1]} stand at the same place")
    if a.end != b.end and len(a.entries) == len(b.entries):
        lines.append("end record: it differs, for example in the comment of the zip file")
    if len(lines) == named:
        # Every file is equal, so it is what lies between them, or where they begin.
        moved = next((name for name in both if a.entries[name].data_offset != b.entries[name].data_offset), None)
        lines.append(f"{moved}: begins at another offset" if moved else "bytes that belong to no file differ")
    return lines


def find(argument):
    """The APK that [argument] names: itself, or the one release APK built in a checkout."""
    path = Path(argument)
    if not path.is_dir():
        return argument
    apks = sorted(apk for output in OUTPUTS for apk in (path / output).glob("*.apk"))
    if not apks:
        raise CannotCompare(f"{argument}: no release APK in {' or '.join(OUTPUTS)}; build it with ./gradlew :app-android:assembleRelease")
    if len(apks) > 1:
        raise CannotCompare(f"{argument}: more than one release APK, name the one to compare: {', '.join(map(str, apks))}")
    return str(apks[0])


def described(content):
    return "unreadable" if content is None else f"{len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()[:16]}"


def contents(apk):
    """What each file of [apk] holds, None for one that cannot be unpacked."""
    found = {}
    for name, entry in apk.entries.items():
        length = struct.unpack("<H", entry.header[26:28])[0]
        if entry.header[30:30 + length] != name.encode("utf-8", "backslashreplace"):
            raise CannotCompare(f"{apk.path}: {name} has another name in the header before it")
        found[name] = entry.content()
    return found


def content_differences(github, plays):
    """(what fails the comparison, what only is said, how much was compared) for [plays], the APKs of one installation."""
    expected = contents(github)
    if not any(DEX.fullmatch(name) for name in expected):
        raise CannotCompare(f"{github.path}: no dex file")
    failing, noted, present = [], [], set()

    def judge(name, line):
        (failing if DEX.fullmatch(name) or name.startswith(("lib/", "assets/")) else noted).append(line)

    for play in plays:
        for name, content in contents(play).items():
            present.add(name)
            if OTHER_FORM.fullmatch(name):
                continue
            if name not in expected:
                judge(name, f"{name}: only in {play.path}")
            elif content is None or content != expected[name]:
                judge(name, f"{name}: content: {described(expected[name])} and in {play.path} {described(content)}")
    processors = {found.group(1) for found in map(LIBRARY.fullmatch, expected) if found}
    there = {found.group(1) for found in map(LIBRARY.fullmatch, present) if found}
    absent = processors - there
    if processors and absent == processors:
        failing.append("no native library in any of these APKs: name every APK of the installation")
    elif absent:
        noted.append(f"Not in these APKs: the libraries for {', '.join(sorted(absent))}")
    for name in expected:
        library = LIBRARY.fullmatch(name)
        if name not in present and not OTHER_FORM.fullmatch(name) and not (library and library.group(1) in absent):
            judge(name, f"{name}: in none of the APKs to compare")
    compared = [name for name in expected if name in present and not OTHER_FORM.fullmatch(name)]
    counts = [(sum(1 for name in compared if DEX.fullmatch(name)), "dex file", "dex files"),
              (sum(1 for name in compared if name.startswith("lib/")), "native library", "native libraries"),
              (sum(1 for name in compared if name.startswith("assets/")), "asset", "assets")]
    return failing, noted, ", ".join(f"{count} {one if count == 1 else more}" for count, one, more in counts)


def main_content(arguments):
    try:
        paths = [find(arguments[0]), *arguments[1:]]
        real = [Path(path).resolve() for path in paths]
        twice = next((path for path, place in zip(paths, real) if real.count(place) > 1), None)
        if twice:
            raise CannotCompare(f"{twice} is named twice")
        github, *plays = map(Apk, paths)
        failing, noted, compared = content_differences(github, plays)
    except CannotCompare as error:
        print(f"Not compared: {error}", file=sys.stderr)
        return 2
    print(f"{github.path} against {', '.join(play.path for play in plays)}")
    print("Not compared: AndroidManifest.xml, resources.arsc, res/ and the baseline profile, which have another form in an APK that is "
          "built from a bundle, and the signature")
    if noted:
        print("Said, but no failure:")
        print("\n".join(f"  {line}" for line in noted))
    if failing:
        print(f"DIFFERENT, {len(failing)} found:")
        print("\n".join(f"  {line}" for line in failing))
        return 1
    print(f"SAME CONTENT in what was compared: {compared}")
    return 0


def main(arguments):
    if len(arguments) > 2 and arguments[0] == "--content" and not any(argument.startswith("-") for argument in arguments[1:]):
        return main_content(arguments[1:])
    if len(arguments) != 2 or any(argument.startswith("-") for argument in arguments):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        paths = [find(argument) for argument in arguments]
        if Path(paths[0]).exists() and Path(paths[1]).exists() and Path(paths[0]).samefile(paths[1]):
            raise CannotCompare(f"{paths[0]} and {paths[1]} are one and the same file")
        a, b = map(Apk, paths)
        lines = differences(a, b)
    except CannotCompare as error:
        print(f"Not compared: {error}", file=sys.stderr)
        return 2
    for apk in (a, b):
        signed = ", ".join(SIGNATURE_IDS.get(block, hex(block)) for block in apk.blocks or ()) or "nothing"
        print(f"{apk.path}: {len(apk.entries)} files, signing block: {signed if apk.signed else 'none'}")
    if lines:
        print(f"DIFFERENT, {len(lines)} found:")
        print("\n".join(f"  {line}" for line in lines))
        return 1
    print("IDENTICAL apart from the signature")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

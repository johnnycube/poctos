#!/usr/bin/env python3
"""Tests of compare-apks.py with small APKs made here: tools/compare_apks_test.py"""
import contextlib
import importlib.util
import io
import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in the checkout
SPEC = importlib.util.spec_from_file_location("compare_apks", Path(__file__).with_name("compare-apks.py"))
compare = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(compare)

FILES = [("AndroidManifest.xml", b"manifest " * 40), ("classes.dex", bytes(range(256)) * 8), ("res/a.xml", b"<a/>"), ("res/b.xml", b"<b/>")]
V2, V3, PLAY_DEPENDENCIES = 0x7109871A, 0xF05368C0, 0x504B4453


def apk(files=FILES, time=(1981, 1, 1, 1, 1, 2), mode=0o644, level=6, stored=("classes.dex",), comment=b"", extra=b""):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as archive:
        archive.comment = comment
        for name, content in files:
            info = zipfile.ZipInfo(name, time)
            info.external_attr = mode << 16
            info.extra = extra
            info.compress_type = zipfile.ZIP_STORED if name in stored else zipfile.ZIP_DEFLATED
            archive.writestr(info, content, compresslevel=level)
    return out.getvalue()


def list_offset(data):
    end = data.rfind(b"PK\x05\x06")
    return end, struct.unpack("<I", data[end + 16:end + 20])[0]


def insert(data, middle):
    """[data] with [middle] before its list of files."""
    end, start = list_offset(data)
    return data[:start] + middle + data[start:end + 16] + struct.pack("<I", start + len(middle)) + data[end + 20:]


def sign(data, blocks=((V2, b"one"), (V3, b"two")), padding=b"\0"):
    """[data] with a signing block as apksigner writes it, aligned with [padding]."""
    _, start = list_offset(data)
    pairs = b"".join(struct.pack("<QI", len(value) + 4, key) + value for key, value in blocks)
    size = struct.pack("<Q", len(pairs) + 24)
    return insert(data, padding * (-start % 4096) + size + pairs + size + b"APK Sig Block 42")


class CompareApksTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name)

    def run_on(self, one, two):
        """The exit code and the output for two APKs, given as bytes."""
        paths = []
        for name, data in (("one.apk", one), ("two.apk", two)):
            (self.directory / name).write_bytes(data)
            paths.append(str(self.directory / name))
        return self.main(*paths)

    def main(self, *arguments):
        output = io.StringIO()
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            code = compare.main(list(arguments))
        return code, output.getvalue()

    def assert_differs(self, one, two, *texts):
        for pair in ((one, two), (two, one)):
            code, output = self.run_on(*pair)
            self.assertEqual(1, code, output)
            for text in texts:
                self.assertIn(text, output)
        return output

    def assert_same(self, one, two):
        for pair in ((one, two), (two, one)):
            code, output = self.run_on(*pair)
            self.assertEqual(0, code, output)

    def test_equal(self):
        self.assert_same(apk(), apk())

    def test_only_the_signature_differs(self):
        self.assert_same(apk(), sign(apk()))
        self.assert_same(sign(apk()), sign(apk(), ((V2, b"another signer"), (V3, b"and a longer signature"))))

    def test_one_byte_of_one_file(self):
        files = [(name, content[:-1] + b"!" if name == "classes.dex" else content) for name, content in FILES]
        output = self.assert_differs(sign(apk()), apk(files), "classes.dex: content")
        self.assertNotIn("res/a.xml", output)

    def test_one_file_more(self):
        output = self.assert_differs(apk(), apk(FILES + [("assets/new.txt", b"new")]), "assets/new.txt: only in")
        self.assertNotIn("res/a.xml", output)

    def test_order(self):
        self.assert_differs(apk(), apk(FILES[:2] + [FILES[3], FILES[2]]), "order in the list of files: ", "order in the file: ", "res/a.xml")

    def test_time_mode_and_compression(self):
        self.assert_differs(apk(), apk(time=(2026, 12, 16, 3, 4, 6)), "res/a.xml: time", "res/a.xml: date")
        self.assert_differs(apk(), apk(mode=0o600), "classes.dex: mode")
        self.assert_differs(apk(), apk(stored=()), "classes.dex: compression")
        self.assert_differs(apk(level=0), apk(level=9), "AndroidManifest.xml: the same content, compressed differently")

    def test_extra_field_and_comment(self):
        self.assert_differs(apk(), apk(extra=struct.pack("<HH", 0xD935, 0)), "extra field")
        self.assert_differs(apk(), apk(comment=b"built by me"), "end record")

    def test_the_header_before_a_file(self):
        one = apk()
        two = bytearray(one)
        two[one.index(b"PK\x03\x04", 4) + 10] ^= 1  # the time in the second file's own header, not in the list of files
        self.assert_differs(one, bytes(two), "classes.dex: only the header before the file")

    def test_bytes_that_belong_to_no_file(self):
        # A signature is no cover for them: only zeros up to the next multiple of 4096 may stand before its block.
        self.assert_differs(apk(), insert(apk(), b"hidden"), "belong to no file")
        self.assert_differs(apk(), insert(apk(), b"\0" * 8), "belong to no file")
        self.assert_differs(apk(), sign(apk(), padding=b"x"), "belong to no file")
        self.assert_differs(apk(), sign(insert(apk(), b"\0" * 4096)), "belong to no file")

    def test_a_block_that_is_no_signature(self):
        self.assert_differs(apk(), sign(apk(), ((V2, b"one"), (PLAY_DEPENDENCIES, b"blob"))), "0x504b4453, dependency list for Google Play")
        self.assert_differs(apk(), sign(apk(), ((V2, b"one"), (0x1234, b"blob"))), "0x1234, unknown")

    def test_what_cannot_be_compared(self):
        good = apk()
        damaged = sign(good)[:-60].replace(b"PK\x05\x06", b"") + good[-22:]
        for bad in (b"", b"no zip file", good[:-30], good + b"more", damaged):
            code, output = self.run_on(good, bad)
            self.assertEqual(2, code, output)
            self.assertIn("Not compared", output)
        (self.directory / "one.apk").write_bytes(good)
        one = str(self.directory / "one.apk")
        self.assertEqual(2, self.main(one, one)[0])
        self.assertEqual(2, self.main(one, str(self.directory / "missing.apk"))[0])
        self.assertEqual(2, self.main(one)[0])

    def test_checkouts(self):
        unsigned = self.directory / "a" / compare.OUTPUTS[0] / "app-android-release-unsigned.apk"
        signed = self.directory / "b" / compare.OUTPUTS[1] / "poctos-1.0.0.apk"
        for path, data in ((unsigned, apk()), (signed, sign(apk()))):
            path.parent.mkdir(parents=True)
            path.write_bytes(data)
        a, b = str(self.directory / "a"), str(self.directory / "b")
        self.assertEqual(0, self.main(a, b)[0])
        self.assertEqual(0, self.main(a, str(signed))[0])
        self.assertEqual(2, self.main(a, str(self.directory))[0])
        signed.with_name("poctos-0.9.0.apk").write_bytes(apk())
        code, output = self.main(a, b)
        self.assertEqual(2, code)
        self.assertIn("more than one release APK", output)


if __name__ == "__main__":
    unittest.main()

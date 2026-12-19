#!/usr/bin/env python3
"""Tests of library-ref.py on folders made for them, and on this checkout. By hand: tools/library_ref_test.py"""
import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in the checkout
SPEC = importlib.util.spec_from_file_location("library_ref", Path(__file__).with_name("library-ref.py"))
check = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check)

COMMIT = "0123456789abcdef0123456789abcdef01234567"


class LibraryRefTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.repo = Path(folder.name)
        self.write(check.REF, "v0.5.0\n")
        self.write(check.CATALOG, '[versions]\ntalos-kmp = "0.5.0" # the tag\n[libraries]\ntalos-kmp-client = "x"\n')

    def write(self, name, text):
        file = self.repo / name
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def assert_wrong(self, part):
        ref, wrong = check.library_ref(self.repo)
        self.assertIsNone(ref)
        self.assertIn(part, wrong)

    def test_the_release_tag_is_the_library(self):
        self.assertEqual(("v0.5.0", None), check.library_ref(self.repo))

    def test_a_commit_in_the_development_file_comes_first(self):
        self.write(check.DEV_REF, COMMIT + "\n")
        self.assertEqual((COMMIT, None), check.library_ref(self.repo))

    def test_the_development_file_names_no_moving_library(self):
        for text in ("main\n", "v0.6.0\n", COMMIT[:12] + "\n", COMMIT + "\n" + COMMIT + "\n", ""):
            self.write(check.DEV_REF, text)
            self.assert_wrong("must hold the full hash")

    def test_the_tag_is_one_release_tag(self):
        for text in ("main\n", "v0.5.0\nv0.4.0\n", COMMIT + "\n", ""):
            self.write(check.REF, text)
            self.assert_wrong("must hold one talos-kmp release tag")

    def test_the_catalog_says_the_version_of_the_tag(self):
        for text in ('talos-kmp = "0.4.0"\n', ""):
            self.write(check.CATALOG, text)
            self.assert_wrong("but .github/talos-kmp-ref names v0.5.0")

    def test_this_checkout_names_a_library(self):
        self.assertIsNone(check.library_ref(Path(__file__).resolve().parent.parent)[1])


if __name__ == "__main__":
    unittest.main()

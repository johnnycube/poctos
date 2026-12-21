#!/usr/bin/env python3
"""Tests of check-links.py. Each writes a small built site into a temporary directory and runs the script on it. check.sh
runs them; by hand: shared/check-links-test.py"""
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "check-links.py"
BASE = "https://docs.example.org/"
# noindex: the page is checked for its links alone, not for what a search result needs.
PAGE = """<!DOCTYPE html>
<html><head><title>Page</title><meta name="robots" content="noindex"></head>
<body><h1>Page</h1>{}</body></html>
"""


class CheckLinksTest(unittest.TestCase):
    def check(self, body):
        """The output of check-links.py on a site of one page with this body."""
        with tempfile.TemporaryDirectory() as work:
            (Path(work) / "index.html").write_text(PAGE.format(body), encoding="utf-8")
            run = subprocess.run(
                [sys.executable, str(SCRIPT), work, BASE], capture_output=True, text=True, check=False
            )
        return run.stdout + run.stderr

    def test_a_link_after_a_script_is_checked(self):
        for end in ("</script>", "</script >", "</SCRIPT\n>", "</script\t foo>", "</script/>"):
            with self.subTest(end=end):
                out = self.check(
                    f"<script>let a = '<a href=\"/in-script/\">';{end}"
                    '<a href="/missing/">x</a>'
                    "<script>let b = 1;</script>"
                )
                self.assertIn("/missing/: no such page", out)
                self.assertNotIn("/in-script/", out)

    def test_the_source_of_a_script_is_checked(self):
        out = self.check('<script src="/missing.js"></script >')
        self.assertIn("/missing.js: no such page", out)

    def test_a_script_tag_is_not_a_longer_name(self):
        out = self.check("<scripts></scripts><a href=\"/missing/\">x</a>")
        self.assertIn("/missing/: no such page", out)

    def test_a_good_link_passes(self):
        out = self.check('<script>let a = 1;</script ><a href="/">home</a>')
        self.assertIn(", 0 problems", out)


if __name__ == "__main__":
    unittest.main()

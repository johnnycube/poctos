#!/usr/bin/env python3
"""Checks the built site in public/: every link and anchor on it resolves, in every version, and every page has what a
search result needs (one h1, a title, a description, a canonical address that exists).

Usage: check-links.py [public] BASE_URL
"""
import html
import posixpath
import re
import sys
from pathlib import Path
from urllib.parse import unquote, urlsplit

root, base = Path(sys.argv[1]), sys.argv[2].rstrip("/") + "/"
prefix = urlsplit(base).path  # "/" or "/kasapi/"
attribute = r"""\s{}\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>"']+))"""
A = re.compile(r"<(?:a|img|script|link|source)\b[^>]*>", re.I)
ID = re.compile(attribute.format("id"), re.I)
problems, checked, titles = [], 0, {}


def get(tag, name):
    m = re.search(attribute.format(name), tag, re.I)
    return html.unescape(next(g for g in m.groups() if g is not None)) if m else None


pages = {}
for path in sorted(root.rglob("*.html")):
    text = path.read_text(encoding="utf-8")
    url = prefix + path.relative_to(root).as_posix().removesuffix("index.html")
    pages[url] = (text, {html.unescape(next(g for g in m if g)) for m in ID.findall(text) if any(m)})
files = {prefix + p.relative_to(root).as_posix() for p in root.rglob("*") if p.is_file()}


def resolve(url, link):
    """The address on this site a link names, or None for another site."""
    if link.startswith(base):
        link = prefix + link[len(base):]
    elif re.match(r"[a-z][a-z0-9+.-]*:|//", link, re.I):
        return None
    target, _, fragment = link.partition("#")
    target = unquote(target.partition("?")[0])
    if not target:
        return url, unquote(fragment)
    if not target.startswith("/"):
        joined = posixpath.normpath(posixpath.join(posixpath.dirname(url + "x"), target))
        target = joined + "/" if target.endswith("/") and joined != "/" else joined
    return target, unquote(fragment)


for url, (text, ids) in pages.items():
    body = re.sub(r"<script\b.*?</script>", lambda m: m[0][: m[0].index(">") + 1], text, flags=re.S | re.I)
    for tag in A.findall(body):
        link = get(tag, "href") or get(tag, "src")
        if link is None or link.startswith("data:"):
            continue
        found = resolve(url, link)
        if found is None:
            continue
        target, fragment = found
        if prefix != "/" and not target.startswith(prefix):
            continue  # another part of the same host, built by another repository
        checked += 1
        if target in pages:
            if fragment and fragment not in pages[target][1] and fragment != "content":
                problems.append(f"{url}: {link}: no such anchor")
        elif target not in files and not (url.startswith(prefix + "oidc/") and target + "/" in pages):
            hint = " (a directory needs the trailing slash)" if target + "/" in pages else ""
            problems.append(f"{url}: {link}: no such page{hint}")
    if re.search(r"""<meta[^>]*\b(http-equiv=["']?refresh|content=["']?noindex)""", text, re.I) or url.endswith("404.html"):
        continue  # not for search engines: a redirect, a page an app opens
    if len(re.findall(r"<h1\b", text, re.I)) != 1:
        problems.append(f"{url}: {len(re.findall(r'<h1', text, re.I))} h1 headings")
    title = html.unescape((re.search(r"<title>(.*?)</title>", text, re.S | re.I) or ["", ""])[1]).strip()
    metas = {get(t, "name"): get(t, "content") for t in re.findall(r"<meta\b[^>]*>", text, re.I)}
    links = {get(t, "rel"): get(t, "href") for t in re.findall(r"<link\b[^>]*>", text, re.I)}
    description = (metas.get("description") or "").strip()
    canonical = links.get("canonical")
    if not canonical or (canonical.startswith(base) and prefix + canonical[len(base):] not in pages):
        problems.append(f"{url}: canonical address {canonical!r} is not a page")
    elif canonical == base.rstrip("/") + url[len(prefix) - 1:]:  # not an older version's copy of a page
        if "/releases/" not in url:
            if not 40 <= len(description) <= 170:
                problems.append(f"{url}: description has {len(description)} characters, wanted 40 to 170")
            if not title or len(title) > 70:
                problems.append(f"{url}: title has {len(title)} characters: {title!r}")
        for kind, value in (("title", title), ("description", description)):
            other = titles.setdefault((kind, value), url)
            if other != url:
                problems.append(f"{url}: same {kind} as {other}: {value!r}")

if not pages:
    problems.append("no page in " + str(root))
for problem in problems:
    print(f"   FAIL: {problem}")
print(f"   {len(pages)} pages, {checked} links and files on the site checked, {len(problems)} problems")
sys.exit(1 if problems else 0)

#!/usr/bin/env bash
# Builds the site into public/ and checks it. The same file in every repository that has such a site.
#
# 1. versions.py check: hugo.yaml, versions/ and versions/versions.json agree. A file in assets/ that shared/assets/ also
#    has needs shared/assets mounted first.
# 2. The accent in assets/css/tokens.css and the --primary-* values the theme wants are the same colour.
# 3. `hugo --minify` without network (unshare -rn, where the system allows it) and with --panicOnWarning: whatever the
#    theme would download, a page without description and a missing page fail the build.
# 4. No page loads anything from another host.
# 5. check-links.py: every link and anchor on the site resolves, in every version; title, description, one h1, canonical.
# 6. a11y-check.mjs: contrast, focus, the menu on a phone, no sideways scrolling. Needs Node 22 and Chromium; skipped
#    with a message where one is missing, and a failure with A11Y=require. Use that before a merge.
#
# Usage: [A11Y=require] shared/check.sh      from site/ or anywhere
set -euo pipefail
cd "$(dirname "$0")/.."

base="$(sed -n 's/^baseURL: *"\{0,1\}\([^" ]*\).*/\1/p' hugo.yaml)"
host="$(sed -E 's#^https?://([^/]+).*#\1#' <<<"$base")"
path="$(sed -E 's#^https?://[^/]+##' <<<"$base")"

echo "== Versions"
python3 shared/versions.py check

# Of two mounts Hugo takes the last one for assets (and the first one for layouts). The wrong order is silent: the site
# would build with the shared file instead of its own.
own="$(comm -12 <(cd assets && find . -type f | sort) <(cd shared/assets && find . -type f | sort))"
if [[ -n "$own" ]] && ! awk '/source: shared\/assets,/ { s = NR } /source: assets,/ { a = NR } END { exit !(s && a > s) }' hugo.yaml; then
  echo "   FAIL: hugo.yaml must mount shared/assets before assets, or these files of the site are ignored:" $own
  exit 1
fi

echo "== Palette"
python3 - <<'PY'
import colorsys, re, sys
css = open("assets/css/tokens.css").read()
bad = []
for theme, selector in (("light", r":root"), ("dark", r"\.dark")):
    block = "".join(re.findall(selector + r"\s*\{([^}]*)\}", css))
    get = lambda name: (re.search(rf"--{name}:\s*([^;]+);", block) or [None, None])[1]
    accent, hue, saturation = get("poc-accent"), get("primary-hue"), get("primary-saturation")
    if not (accent and re.fullmatch(r"#[0-9a-fA-F]{6}", accent.strip()) and hue and saturation):
        bad.append(f"{theme}: --poc-accent (as #rrggbb), --primary-hue or --primary-saturation is missing")
        continue
    h, l, s = colorsys.rgb_to_hls(*(int(accent.strip()[i:i + 2], 16) / 255 for i in (1, 3, 5)))
    if abs(h * 360 - float(hue.replace("deg", ""))) > 1 or abs(s * 100 - float(saturation.replace("%", ""))) > 1:
        bad.append(f"{theme}: --poc-accent is hsl({h * 360:.0f} {s * 100:.0f}% {l * 100:.0f}%), --primary-* say {hue} {saturation}")
sys.exit("\n".join("   FAIL: " + b for b in bad) if bad else 0)
PY

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
run=(env HUGO_MODULE_PROXY=off GOFLAGS=-mod=vendor HUGO_CACHEDIR="$work/cache" HUGO_ENVIRONMENT=production)
network="cut"
if unshare -rn true 2>/dev/null; then run=(unshare -rn "${run[@]}"); else network="NOT cut (unshare -rn is not available)"; fi
echo "== Build, network $network"
rm -rf public
if ! "${run[@]}" hugo --minify --gc --panicOnWarning >"$work/log" 2>&1 || grep -Eq '^(WARN|ERROR)' "$work/log"; then
  cat "$work/log"
  echo "== FAIL: the build"
  exit 1
fi

fail=0
echo "== Nothing from another host"
mapfile -t files < <(find public -type f \( -name '*.html' -o -name '*.css' -o -name '*.svg' \) | sort)
q="[\"']?"
for pattern in \
  "(?i)(?<![\\w-])(src|srcset|poster|action|formaction)\\s*=\\s*${q}\\s*(https?:)?//[^\"' >]+" \
  "(?i)<link\\b(?![^>]*\\brel=${q}(canonical|alternate))[^>]*?\\bhref\\s*=\\s*${q}(https?:)?//[^\"' >]+" \
  "(?i)@import\\s+(url\\(\\s*)?${q}(https?:)?//[^\"' );]+" \
  "(?i)url\\(\\s*${q}(https?:)?//[^\"' )]+"; do
  while IFS= read -r hit; do
    [[ "$hit" =~ //${host//./\\.}(/|$) ]] && continue
    echo "   FAIL: $hit"
    fail=1
  done < <(LC_ALL=C grep -oP "$pattern" "${files[@]}" 2>/dev/null || true)
done

echo "== Links and what search results need"
python3 shared/check-links.py public "$base" || fail=1

if [[ -x check-extra.sh ]]; then
  echo "== check-extra.sh"
  ./check-extra.sh || fail=1
fi

echo "== Accessibility"
a11y="checked"
if ! node -e 0 >/dev/null 2>&1; then
  a11y="NOT checked (no Node)"
  [[ "${A11Y:-}" == "require" ]] && fail=1
else
  status=0
  BASE_PATH="$path" node shared/a11y-check.mjs public || status=$?
  case $status in 0) ;; 77) a11y="NOT checked" ;; *) fail=1 ;; esac
fi

if [[ $fail -ne 0 ]]; then echo "== FAIL"; exit 1; fi
echo "== PASS, accessibility $a11y"

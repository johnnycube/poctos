#!/usr/bin/env bash
# Proves that the site builds without network access and that the built pages load nothing from another host.
#
# 1. Builds with `hugo --minify` in a network namespace without network (`unshare -rn`), with an empty Hugo cache,
#    module proxy off and vendored modules only. A theme template that fetches anything (resources.GetRemote) fails
#    the build here. Where unprivileged user namespaces are not available, it falls back to HUGO_MODULE_PROXY=off and
#    GOFLAGS=-mod=vendor alone and says so.
# 2. Fails on any warning or error of the build.
# 3. Scans public/ for http:// and https:// references. Anything that loads a resource (src=, srcset=, <link href=,
#    @import, url(, <iframe>, <embed>, <object>) must point to this site. Every other absolute URL must be on our own
#    host, name a host reserved for documentation (the guide's example endpoints), or match the allow-list below:
#    plain links and identifiers that a browser never fetches by itself.
#
# 4. Runs a11y-check.mjs on public/: every page loads and has text, contrast of every text, a visible focus outline
#    on every tab stop forwards and backwards, no tab stop in a hidden or covered part, no sideways scrolling at
#    320 px. It needs Node 22 or newer and Chromium and serves public/ on 127.0.0.1. Where one of them is missing,
#    the step is skipped with a message and the result says so; with A11Y=require it fails instead.
#
# Usage: ./check-offline.sh                 (from any directory; needs hugo, grep with -P; node and chromium for step 4)
#        ./check-offline.sh --self-test     only the check of what counts as our host or an example host
#        A11Y=require ./check-offline.sh    before a merge: a pass then always includes the accessibility checks
set -euo pipefail
cd "$(dirname "$0")"

SITE_HOST="poctos.johanneskueber.com"

# Plain <a href> links and non-fetched identifiers that may appear in the output. Prefix match on host and path.
ALLOW=(
  "github.com/johnnycube/"                      # the project, its releases, licence, talos-kmp, pock8s, security advisories
  "github.com/ImranR98/Obtainium"               # install docs
  "docs.github.com/en/site-policy/"             # privacy page: GitHub's privacy statement
  "pock8s.johanneskueber.com"                   # the sibling app's website
  "www.talos.dev"                               # Talos Linux
  "docs.siderolabs.com/talos/"                  # Talos documentation: roles (RBAC), talosctl
  "www.w3.org/2000/svg"                         # SVG namespace in inline icons, never fetched
  "www.w3.org/1999/xhtml"                       # XHTML namespace in sitemap.xml
  "www.sitemaps.org/schemas/sitemap/"           # sitemap.xml namespace
  "tailwindcss.com"                             # licence comment in Hextra's compiled CSS
  "openfontlicense.org"                         # SIL OFL text in fonts/*-OFL.txt
  "github.com/googlefonts/atkinson-hyperlegible-next"  # copyright line of the font licences
  "github.com/nextapps-de/flexsearch"           # licence header inside the vendored FlexSearch file
  "www.apache.org/licenses/"                    # FlexSearch's licence text in licenses/flexsearch-Apache-2.0.txt
  "johanneskueber.com/imprint/"                 # the imprint page, linked from the footer and the accessibility page
  # Text inside the licence files of the app, served under /licenses/app/ (the folder the app ships); plain text, never fetched.
  "pictogrammers.com"
  "www.pictogrammers.com"
  "creativecommons.org/licenses/by/4.0/"
  "scripts.sil.org/OFL"
  "fontawesome.com"
  "github.com/AndreLZGava/font-awesome-extension"
  "github.com/devicons/devicon"
  "github.com/erikflowers/weather-icons"
  "github.com/FortAwesome/Font-Awesome"
  "github.com/gabrielelana/pomicons"
  "github.com/jesseweed/seti-ui"
  "github.com/JetBrains/JetBrainsMono"
  "github.com/Lukas-W/font-logos"
  "github.com/microsoft/vscode-codicons"
  "github.com/powerline/powerline"
  "github.com/primer/octicons"
  "github.com/ryanoasis/"
  "github.com/Templarian/MaterialDesign"
  "opensource.org/licen"
  "raw.githubusercontent.com/"
  "ryanlmcintyre.com"
  "unicodepowersymbol.com"
  "unlicense.org"
)

# Whether a URL (with or without its scheme) is on our own host. The whole authority must be the host, with a port at
# most: no "user@" in front of another host, no longer name that only starts with ours.
own() { [[ "$1" =~ ^(https?:)?//${SITE_HOST//./\\.}(:[0-9]+)?([/?#]|$) ]]; }

# Example endpoints of the guide (`https://talos.example`): names reserved for documentation, which never resolve
# (RFC 2606 and 6761: .example, .invalid, .test), and the IPv6 documentation prefix 2001:db8::/32 (RFC 3849). Takes a
# URL without its scheme. The whole authority must be such a host with a port at most (empty, as RFC 3986 allows, so
# prose such as "written as https://talos.example: the …" passes): "talos.example.com" is not one,
# and neither is "talos.example:@evil.com/", whose host is evil.com.
reserved() {
  local authority="${1%%[/?#]*}"
  authority="${authority,,}"
  [[ "$authority" == *@* ]] && return 1
  [[ "$authority" =~ ^\[2001:db8:[0-9a-f:]*\](:[0-9]*)?$ ]] && return 0
  [[ "$authority" =~ ^([a-z0-9-]+\.)+(example|invalid|test)\.?(:[0-9]*)?$ ]]
}

# Checks own() and reserved() on what they must accept and refuse, before every run. `./check-offline.sh --self-test`
# runs this alone.
self_test() {
  local broken=0 url
  for url in "talos.example" "talos.example/" "talos.example:50000" "TALOS.Example.:443/x" "example.omni.invalid" \
    "a.test/x?y#z" "[2001:db8:20::11]:50000/" "[2001:DB8::1]" "[2001:db8::1]/path" "talos.example:"; do
    reserved "$url" || { echo "FAIL: self-test: reserved refuses $url"; broken=1; }
  done
  for url in "talos.example:@evil.com/" "talos.example:x@evil.com/path" "[2001:db8::1]@evil.com/" \
    "talos.example@evil.com" "talos.example.com" "evil.com" "example" "host" "[fd00::1]:50000" "[2001:db8::1]x" \
    "[2001:db8::1]:x" "talos.example:x" "talos.example::1" "[2001:db8::1]:@evil.com" "evil.com/talos.example" \
    "evil.com?talos.example" "evil.com#talos.example" "evil.com/[2001:db8::1]"; do
    reserved "$url" && { echo "FAIL: self-test: reserved accepts $url"; broken=1; }
  done
  for url in "https://$SITE_HOST" "https://$SITE_HOST/" "//$SITE_HOST/css/x.css" "http://$SITE_HOST:1313/" \
    "https://$SITE_HOST?x" "https://$SITE_HOST#top"; do
    own "$url" || { echo "FAIL: self-test: own refuses $url"; broken=1; }
  done
  for url in "https://$SITE_HOST:@evil.com/" "https://$SITE_HOST@evil.com/" "https://$SITE_HOST.evil.com/" \
    "https://$SITE_HOST:x@evil.com/" "https://evil.com/$SITE_HOST" "https://x$SITE_HOST/"; do
    own "$url" && { echo "FAIL: self-test: own accepts $url"; broken=1; }
  done
  return "$broken"
}
self_test || exit 1
if [[ "${1:-}" == "--self-test" ]]; then
  echo "PASS: self-test of own() and reserved()"
  exit 0
fi

# Hugo skips a mount whose source is missing without a word, so check the sources from outside site/ and the licence
# texts first.
for source in ../LICENSE ../ui-kit/licenses/Apache-2.0.txt licenses/hextra-MIT.txt licenses/tailwindcss-MIT.txt licenses/heroicons-MIT.txt assets/vendor/flexsearch/LICENSE \
  ../docs/releases ../branding/poctos-mark.svg ../branding/poctos-lockup.svg ../branding/poctos-lockup-dark.svg \
  ../branding/png/favicon.ico ../branding/png/apple-touch-icon.png ../branding/png/social-preview.png \
  ../feature-clusters/screenshots ../feature-logs/screenshots ../feature-machines/screenshots ../feature-shell/screenshots; do
  if [[ ! -e "$source" ]]; then
    echo "FAIL: mount source $source is missing (see module.mounts in hugo.yaml)"
    exit 1
  fi
done

# The accent stands twice in assets/css/tokens.css, in each theme: as --poc-accent and as the hue and saturation of
# Hextra's --primary-* values. They must agree. The lightness is chosen by hand (the comment there says how), and the
# contrast check below measures what it gives.
palette="$(awk '
  function hex(c) { return index("0123456789abcdef", tolower(c)) - 1 }
  function byte(s, i) { return (hex(substr(s, i, 1)) * 16 + hex(substr(s, i + 1, 1))) / 255 }
  function abs(x) { return x < 0 ? -x : x }
  /^:root/ { theme = "light" }
  /^\.dark/ { theme = "dark" }
  /--poc-accent:/ { match($0, /#[0-9a-fA-F]+/); accent[theme] = substr($0, RSTART + 1, RLENGTH - 1) }
  /--primary-hue:/ { match($0, /[0-9.]+/); hue[theme] = substr($0, RSTART, RLENGTH) }
  /--primary-saturation:/ { match($0, /[0-9.]+/); sat[theme] = substr($0, RSTART, RLENGTH) }
  END {
    for (t in accent) {
      if (length(accent[t]) != 6 || hue[t] == "" || sat[t] == "") { print t ": --poc-accent or --primary-hue/saturation missing"; continue }
      r = byte(accent[t], 1); g = byte(accent[t], 3); b = byte(accent[t], 5)
      max = r; if (g > max) max = g; if (b > max) max = b
      min = r; if (g < min) min = g; if (b < min) min = b
      d = max - min; l = (max + min) / 2
      s = d == 0 ? 0 : d / (1 - abs(2 * l - 1))
      if (d == 0) h = 0
      else if (max == r) h = 60 * ((g - b) / d)
      else if (max == g) h = 60 * ((b - r) / d + 2)
      else h = 60 * ((r - g) / d + 4)
      if (h < 0) h += 360
      if (abs(h - hue[t]) > 1 || abs(s * 100 - sat[t]) > 1)
        printf "%s: --poc-accent #%s is hsl(%.0f %.0f%% %.0f%%), but --primary-hue is %s and --primary-saturation %s%%\n", t, accent[t], h, s * 100, l * 100, hue[t], sat[t]
    }
    if (length(accent) != 2) print "found --poc-accent in " length(accent) " themes, not in :root and .dark"
  }' assets/css/tokens.css)"
if [[ -n "$palette" ]]; then
  sed 's/^/FAIL: /' <<<"$palette"
  echo "FAIL: the accent in assets/css/tokens.css and its --primary-* values do not agree"
  exit 1
fi

cache="$(mktemp -d)"
log="$(mktemp)"
trap 'rm -rf "$cache" "$log"' EXIT

rm -rf public
build_env=(env HUGO_MODULE_PROXY=off GOFLAGS=-mod=vendor HUGO_CACHEDIR="$cache" HUGO_ENVIRONMENT=production)
if unshare -rn true 2>/dev/null; then
  mode="unshare -rn (no network at all) + HUGO_MODULE_PROXY=off + GOFLAGS=-mod=vendor + empty HUGO_CACHEDIR"
  runner=(unshare -rn "${build_env[@]}")
else
  mode="HUGO_MODULE_PROXY=off + GOFLAGS=-mod=vendor + empty HUGO_CACHEDIR (unshare -rn not available: network NOT cut)"
  runner=("${build_env[@]}")
fi

echo "== Build: $mode"
if ! "${runner[@]}" hugo --minify --gc --panicOnWarning >"$log" 2>&1; then
  cat "$log"
  echo "FAIL: the build failed without network"
  exit 1
fi
if grep -Eq '^(WARN|ERROR)' "$log"; then
  cat "$log"
  echo "FAIL: the build printed warnings or errors"
  exit 1
fi
grep -E 'Pages|Static files|Total in' "$log" | sed 's/^ */   /'

export LC_ALL=C
mapfile -t files < <(find public -type f \( -name '*.html' -o -name '*.css' -o -name '*.js' -o -name '*.json' \
  -o -name '*.xml' -o -name '*.txt' -o -name '*.svg' -o -name '*.webmanifest' \) | sort)
echo "== Scan: ${#files[@]} text files in public/"

fail=0

# Everything that makes a browser load a resource. Quotes are optional, because the minifier drops them.
q="[\"']?"
loaders=(
  "(?i)(?<![\\w-])(src|srcset|poster|data|action|formaction)\\s*=\\s*${q}\\s*(https?:)?//[^\"' >]+"
  "(?i)<link\\b[^>]*?\\bhref\\s*=\\s*${q}(https?:)?//[^\"' >]+"
  "(?i)@import\\s+(url\\(\\s*)?${q}(https?:)?//[^\"' );]+"
  "(?i)url\\(\\s*${q}(https?:)?//[^\"' )]+"
)
for pattern in "${loaders[@]}"; do
  while IFS= read -r hit; do
    file="${hit%%:*}"
    url="$(grep -oP '(https?:)?//[^"'"'"' >);]+' <<<"${hit#*:}" | head -1)"
    if ! own "$url"; then
      echo "FAIL: loads from another host: $file: ${hit#*:}"
      fail=1
    fi
  done < <(grep -oP "$pattern" "${files[@]}" 2>/dev/null || true)
done

if grep -lP '(?i)<(iframe|embed|object)\b' "${files[@]}" 2>/dev/null; then
  echo "FAIL: the files above embed content (iframe, embed or object)"
  fail=1
fi

# Every absolute URL: our host, an example of the guide, or the allow-list.
declare -A seen=()
while IFS= read -r hit; do
  file="${hit%%:*}"
  url="${hit#*:}"
  own "$url" && continue
  rest="${url#*://}"
  reserved "$rest" && continue
  ok=0
  for prefix in "${ALLOW[@]}"; do
    [[ "$rest" == "$prefix"* ]] && { ok=1; break; }
  done
  if [[ $ok -eq 1 ]]; then
    seen["$rest"]=$(( ${seen["$rest"]:-0} + 1 ))
  else
    echo "FAIL: URL not on the allow-list: $file: $url"
    fail=1
  fi
done < <(grep -oP 'https?://[^\s"'"'"'<>()\\`,;*]+' "${files[@]}" 2>/dev/null || true)

echo "== External references (allow-listed, none of them loaded by the page):"
for url in "${!seen[@]}"; do printf '   %4d  %s\n' "${seen[$url]}" "$url"; done | sort -k2

echo "== Accessibility: contrast, focus outline and reflow of the built pages (a11y-check.mjs)"
a11y="checked"
if ! node -e 0 >/dev/null 2>&1; then
  if [[ "${A11Y:-}" == "require" ]]; then
    echo "   FAIL: node does not run here; the checks need Node 22 or newer and Chromium (A11Y=require)"
    fail=1
  else
    echo "   SKIPPED: node does not run here; the checks need Node 22 or newer and Chromium"
  fi
  a11y="NOT checked"
else
  status=0
  node a11y-check.mjs public || status=$?
  case $status in
    0) ;;
    77) a11y="NOT checked" ;;
    *) fail=1 ;;
  esac
fi

if [[ $fail -ne 0 ]]; then
  echo "== FAIL"
  exit 1
fi
echo "== PASS: built offline; nothing in public/ loads from a host other than $SITE_HOST; accessibility $a11y"

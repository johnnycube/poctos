#!/usr/bin/env bash
# Proves that the site builds without network access and that the built pages load nothing from another host.
#
# 1. Builds with `hugo --minify` in a network namespace without network (`unshare -rn`), with an empty Hugo cache,
#    module proxy off and vendored modules only. A theme template that fetches anything (resources.GetRemote) fails
#    the build here. Where unprivileged user namespaces are not available, it falls back to HUGO_MODULE_PROXY=off and
#    GOFLAGS=-mod=vendor alone and says so.
# 2. Fails on any warning or error of the build.
# 3. Scans public/. Every URL a page loads by its markup or CSS (the URL-bearing attributes, quoted or not: href,
#    src, srcset and imagesrcset with every candidate, poster, data, action, formaction, background, ping, manifest,
#    icon, SVG href and xlink:href, the url= of a meta refresh, <base>; in CSS every url(), @import and image-set
#    string) must be on this site; only the href of an <a> or <area>, a cite and a longdesc may also be an example
#    host or on the allow-list. No page embeds an iframe, embed or object (refs(), judge_refs()). What the scan does
#    not read as a browser would is refused: a tab or line break, a backslash or a character reference in a URL,
#    http: or https: without //, another scheme but data: where a page loads, whitespace, a quote, a backtick, < >
#    or @ in an authority. Every other absolute URL in any text file, the scheme in any case, must be on our own
#    host, name a host reserved for documentation (the guide's example endpoints), or match the allow-list below:
#    plain links and identifiers that a browser never fetches by itself. Each judges a URL's whole authority (own(),
#    reserved(), allowed()), and self_test checks them before every run. Not checked: an address that a script
#    builds or fetches while the page runs, CSS other than url(), @import and image-set, other attributes than those
#    named, and markup a browser repairs in ways the scan does not read (broken tags or quotes).
#
# 4. Runs a11y-check.mjs on public/: every page loads and has text, contrast of every text, a visible focus outline
#    on every tab stop forwards and backwards, no tab stop in a hidden or covered part, no sideways scrolling at
#    320 px. It needs Node 22 or newer and Chromium and serves public/ on 127.0.0.1. Where one of them is missing,
#    the step is skipped with a message and the result says so; with A11Y=require it fails instead.
#
# Usage: ./check-offline.sh                 (from any directory; needs hugo, grep with -P; node and chromium for step 4)
#        ./check-offline.sh --self-test     only the check of own(), reserved(), allowed(), the cut and the page scan
#        A11Y=require ./check-offline.sh    before a merge: a pass then always includes the accessibility checks
set -euo pipefail
cd "$(dirname "$0")"

SITE_HOST="poctos.johanneskueber.com"

# Plain <a href> links and non-fetched identifiers that may appear in the output. Each entry is a host (with a port
# where it names one) and maybe the start of a path: the URL's whole authority must be that host, and its path must
# start with the entry's path ("github.com/johnnycube/" takes github.com/johnnycube/poctos, not github.com.evil.com/ or
# github.com/johnnycubes/). See allowed().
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

# Whether a URL (with or without its scheme, which counts in any case) is on our own host. The whole authority must be
# the host, with a port at most: no "user@" in front of another host, no longer name that only starts with ours.
own() { [[ "${1,,}" =~ ^(https?:)?//${SITE_HOST//./\\.}(:[0-9]+)?([/?#]|$) ]]; }

# Example endpoints of the guide (`https://talos.example`): names reserved for documentation, which never resolve
# (RFC 2606 and 6761: .example, .invalid, .test), and the IPv6 documentation prefix 2001:db8::/32 (RFC 3849). Takes a
# URL without its scheme. The authority runs to the first / ? # or backslash, and must be such a host with a port at
# most (empty, as RFC 3986 allows, so prose such as "written as https://talos.example: the …" passes):
# "talos.example.com" is not one, and neither is "talos.example:@evil.com/", whose host is evil.com.
reserved() {
  local authority="${1%%[/?#\\]*}"
  authority="${authority,,}"
  [[ "$authority" == *@* ]] && return 1
  [[ "$authority" =~ ^\[2001:db8:[0-9a-f:]*\](:[0-9]*)?$ ]] && return 0
  [[ "$authority" =~ ^([a-z0-9-]+\.)+(example|invalid|test)\.?(:[0-9]*)?$ ]]
}

# Whether a URL without its scheme is on the allow-list. The authority runs to the first / ? # or backslash (a browser
# reads a backslash as a slash there), so "tailwindcss.com,@evil.com/" is one authority, whose host is evil.com: an
# authority with "@" is refused, and the rest must equal an entry's host, in any case. Then the path must start with
# the entry's path.
allowed() {
  local authority="${1%%[/?#\\]*}" entry host
  local path="${1:${#authority}}"
  [[ "$authority" == *@* ]] && return 1
  authority="${authority,,}"
  for entry in "${ALLOW[@]}"; do
    host="${entry%%/*}"
    [[ "$authority" == "${host,,}" ]] || continue
    [[ "$path" == "${entry:${#host}}"* ]] && return 0
  done
  return 1
}

# Every absolute URL in the text on stdin, as the scan below takes it, the scheme in any case: the authority up to
# / ? #, a backslash, whitespace, a quote, a closing tag's "</" or a comment's "*/", so no comma, semicolon,
# parenthesis, lone "<" or "*" cuts it short of an "@" (S3 re-review), then the path up to the characters that end a
# link in prose or markup. The same as pock8s's.
PLAIN_URL='(?i)https?://(?:[^/?#\\\s"'"'"'<*]|<(?!/)|\*(?!/))*[^\s"'"'"'<>()\\`,;*]*'
plain_urls() { grep -oP "$PLAIN_URL" || true; }

# What reserved() and allowed() judge of a URL the scan took: without its scheme and without the punctuation that ends
# a sentence after it (only at the very end, so an "@" behind a comma stays and is refused). Empty for a bare
# "https://", which names no host.
scan_rest() {
  local rest="${1#*://}"
  while [[ "$rest" == *[.,\;:!?\)\`] ]]; do rest="${rest%?}"; done
  printf '%s' "$rest"
}

# Every URL a page loads or links to by its markup or its CSS, as a browser reads it (refs(), judged by judge_refs()):
# the URL-bearing attributes of every tag, quoted or not, with tabs and line breaks dropped as a browser drops them;
# every candidate of a srcset or an imagesrcset; the url= of a meta refresh; and in style sheets, style elements and style attributes
# every url(), @import and image-set string. One line per URL that names a host: "load" (it must be our host), "link"
# (the href of an <a> or <area>, a cite or a longdesc: our host, an example host or the allow-list), or "bad" with its reason, for what
# the scan does not try to read the way a browser would: a backslash or a character reference (&#58;, &colon;) in a URL,
# http: or https: without //, a scheme other than data: where a page loads, and whitespace, a quote, < > or @ in an
# authority. Relative URLs are this site's.
read -r -d '' REFS_PL <<'PERL' || true
use strict; use warnings;
my $ATTR = qr/(?:xlink:)?href|src|srcset|imagesrcset|poster|data|action|formaction|background|cite|ping|manifest|icon|longdesc|content/i;
my %LINK_TAG = (a => 1, area => 1);
sub emit { print join("\t", $ARGV, @_), "\n" }
sub judge {
  my ($kind, $v) = @_;
  if ($v =~ /[\t\n\r]/) {
    (my $shown = $v) =~ s/\t/\\t/g;
    $shown =~ s/\n/\\n/g;
    $shown =~ s/\r/\\r/g;
    return emit("bad", "a tab or line break in a URL, which a browser deletes", $shown);
  }
  $v =~ s/^[\x00-\x20]+//;
  $v =~ s/[\x00-\x20]+$//;
  return emit("bad", "a backslash in a URL", $v) if $v =~ /\\/;
  return emit("bad", "a character reference in a URL", $v) if $v =~ /&(?!amp;)/;
  if ($v =~ m{^//}) {
  } elsif ($v =~ m{^https?:}i) {
    return emit("bad", "http: or https: without //", $v) unless $v =~ m{^https?://}i;
  } elsif ($v =~ m{^([a-z][a-z0-9+.-]*):}i) {
    return if $kind eq "link" || lc($1) eq "data";
    return emit("bad", "a scheme other than http, https or data where a page loads", $v);
  } else {
    return;
  }
  my ($authority) = $v =~ m{^(?:https?:)?//([^/?#]*)}i;
  # A second line: own(), reserved() and allowed() match the authority exactly and refuse these too.
  return emit("bad", "whitespace, a quote, < > or @ in the authority", $v) if $authority =~ /[\s"\x27<>@`]/;
  emit($kind, $v);
}
my $text = $_;
if ($ARGV eq "-" || $ARGV =~ /\.(?:html|xml|svg)$/) {
  while ($text =~ /<([a-z][\w:-]*)((?:[^>"\x27]|"[^"]*"|\x27[^\x27]*\x27)*)>/gi) {
    my ($tag, $attrs) = (lc $1, $2);
    while ($attrs =~ /(?<![\w:-])($ATTR)\s*=\s*(?:"([^"]*)"|\x27([^\x27]*)\x27|([^\s"\x27=<>`]+))/g) {
      my ($name, $v) = (lc $1, $2 // $3 // $4);
      if ($name eq "content") {
        judge("load", $1) if $v =~ /^\s*[\d.]*\s*[;,]?\s*url\s*=\s*["\x27]?([^"\x27]*)/i;
      } elsif ($name =~ /srcset$/) {
        for my $candidate (split /[\s,]+/, $v) {
          judge("load", $candidate) unless $candidate eq "" || $candidate =~ /^[\d.]+[wxh]$/i;
        }
      } else {
        my $link = ($name =~ /href$/ && $LINK_TAG{$tag}) || $name eq "cite" || $name eq "longdesc";
        judge($link ? "link" : "load", $v);
      }
    }
  }
}
while ($text =~ /url\(\s*(?:"([^"]*)"|\x27([^\x27]*)\x27|([^)]*))\)/gi) { judge("load", $1 // $2 // $3) }
while ($text =~ /\@import\s+(?:"([^"]*)"|\x27([^\x27]*)\x27)/gi) { judge("load", $1 // $2) }
while ($text =~ /image-set\(((?:[^()]|\([^()]*\))*)\)/gi) {
  my $inner = $1;
  while ($inner =~ /"([^"]*)"|\x27([^\x27]*)\x27/g) { judge("load", $1 // $2) }
}
PERL
refs() { perl -0777 -ne "$REFS_PL" "$@"; }
refs() { perl -0777 -ne "$REFS_PL" "$@"; }

# Judges what refs() prints; returns 1 when anything fails.
judge_refs() {
  local file kind a b broken=0
  while IFS=$'\t' read -r file kind a b; do
    case "$kind" in
      bad) echo "FAIL: $a: $file: $b"; broken=1 ;;
      load) own "$a" || { echo "FAIL: loads from another host: $file: $a"; broken=1; } ;;
      link) own "$a" || reserved "${a#*//}" || allowed "${a#*//}" ||
        { echo "FAIL: links to a host not on the allow-list: $file: $a"; broken=1; } ;;
    esac
  done
  return "$broken"
}

# Checks own(), reserved(), allowed(), plain_urls() and refs() on what they must accept and refuse, before every run.
# `./check-offline.sh --self-test` runs this alone.
self_test() {
  local broken=0 url rest snippet
  for url in "talos.example" "talos.example/" "talos.example:50000" "TALOS.Example.:443/x" "example.omni.invalid" \
    "a.test/x?y#z" "[2001:db8:20::11]:50000/" "[2001:DB8::1]" "[2001:db8::1]/path" "talos.example:"; do
    reserved "$url" || { echo "FAIL: self-test: reserved refuses $url"; broken=1; }
  done
  for url in "talos.example:@evil.com/" "talos.example:x@evil.com/path" "[2001:db8::1]@evil.com/" \
    "talos.example@evil.com" "talos.example.com" "evil.com" "example" "host" "[fd00::1]:50000" "[2001:db8::1]x" \
    "[2001:db8::1]:x" "talos.example:x" "talos.example::1" "[2001:db8::1]:@evil.com" "evil.com/talos.example" \
    "evil.com?talos.example" "evil.com#talos.example" "evil.com/[2001:db8::1]" "talos.example,evil.com" \
    "talos.example),@evil.com" ")"; do
    reserved "$url" && { echo "FAIL: self-test: reserved accepts $url"; broken=1; }
  done
  for url in "https://$SITE_HOST" "https://$SITE_HOST/" "//$SITE_HOST/css/x.css" "http://$SITE_HOST:1313/" \
    "https://$SITE_HOST?x" "https://$SITE_HOST#top" "HTTPS://$SITE_HOST/"; do
    own "$url" || { echo "FAIL: self-test: own refuses $url"; broken=1; }
  done
  for url in "https://$SITE_HOST:@evil.com/" "https://$SITE_HOST@evil.com/" "https://$SITE_HOST.evil.com/" \
    "https://$SITE_HOST:x@evil.com/" "https://evil.com/$SITE_HOST" "https://x$SITE_HOST/" "https://$SITE_HOST,@evil.com/" \
    "//$SITE_HOST;@evil.com/x.css"; do
    own "$url" && { echo "FAIL: self-test: own accepts $url"; broken=1; }
  done
  for rest in "github.com/johnnycube/poctos" "GitHub.com/johnnycube/" "tailwindcss.com" "tailwindcss.com/docs" \
    "www.talos.dev" "www.talos.dev/" "pock8s.johanneskueber.com/docs/" "www.w3.org/2000/svg" "openfontlicense.org?x" \
    "opensource.org/licenses/MIT" "tailwindcss.com\\@evil.com/"; do
    allowed "$rest" || { echo "FAIL: self-test: allowed refuses $rest"; broken=1; }
  done
  for rest in "pock8s.johanneskueber.com@evil.com" "pock8s.johanneskueber.com.evil.com/" "www.talos.dev.evil.com" \
    "github.com.evil.com/johnnycube/" "github.com/johnnycubes/x" "github.com@evil.com/johnnycube/" \
    "tailwindcss.com.evil.com" "tailwindcss.com:@evil.com/" "tailwindcss.com,@evil.com/" "evil.com/tailwindcss.com" \
    "evil.com?github.com/johnnycube/" "x.tailwindcss.com" "$SITE_HOST@evil.com/" "www.talos.dev:443" \
    "opensource.org/other" "www.talos.dev),evil.com" "www.talos.dev,evil.com" "fontawesome.com)@evil.com" ")" ","; do
    allowed "$rest" && { echo "FAIL: self-test: allowed accepts $rest"; broken=1; }
  done
  # Through the scan's own cut: nothing in front of an "@" may be left as the whole authority, the punctuation that
  # ends a sentence after a link is not part of it, and a scheme in upper case is a scheme.
  for url in "https://talos.example,@evil.com/" "https://www.talos.dev,@evil.com/" "https://tailwindcss.com;@evil.com/" \
    "https://tailwindcss.com*@evil.com/" "https://tailwindcss.com(@evil.com/" "https://tailwindcss.com)@evil.com/" \
    "https://talos.example)@evil.com/" "https://tailwindcss.com<@evil.com/" "https://tailwindcss.com.,@evil.com/" \
    "HTTPS://evil.com/" "Https://evil.com" "hTTp://tailwindcss.com.evil.com/" "https://tailwindcss.com\`@evil.com/" "HTTPS://TAILWINDCSS.COM@evil.com/"; do
    rest="$(scan_rest "$(plain_urls <<<"see $url here" | head -1)")"
    { [[ -n "$rest" ]] && { reserved "$rest" || allowed "$rest"; }; } &&
      { echo "FAIL: self-test: the scan takes $url as $rest, accepted"; broken=1; }
    [[ -z "$rest" ]] && { echo "FAIL: self-test: the scan does not see $url"; broken=1; }
  done
  for url in "<a href=\"https://www.talos.dev\">https://www.talos.dev</a>" "see https://www.w3.org/2000/svg, here" \
    "(https://talos.example/x)" "<code>https://talos.example:50000</code>" "(see https://fontawesome.com)." \
    "https://pictogrammers.com), and" "https://ryanlmcintyre.com)." "/*! tailwindcss | https://tailwindcss.com*/@layer" \
    "written as https://talos.example: the" "at https://talos.example?" "https://k8s.homelab.example:6443, then" \
    "HTTPS://www.talos.dev/" "\`https://www.talos.dev\`" \
    "/* https://tailwindcss.com*/" "(https://openfontlicense.org)." "HTTPS://TAILWINDCSS.COM/x" \
    "https://www.w3.org/2000/svg,@x"; do
    while IFS= read -r rest; do
      rest="$(scan_rest "$rest")"
      { reserved "$rest" || allowed "$rest"; } || { echo "FAIL: self-test: the scan takes $url as $rest, refused"; broken=1; }
    done < <(plain_urls <<<"$url")
  done
  for url in "an https:// address" "http://, then" "(https://)," "as \`https://\`"; do
    [[ -z "$(scan_rest "$(plain_urls <<<"$url" | head -1)")" ]] || { echo "FAIL: self-test: the scan finds a host in $url"; broken=1; }
  done
  # The page scan, on the forms a browser reads: each accepted snippet must pass, each refused one fail. An unquoted
  # attribute ends at a tab as at a space, so what follows the tab is no part of its URL.
  for snippet in '<a href="https://github.com/johnnycube/poctos">' '<img src="/x.png" srcset="/a.png 1x, /b.png 2x">' \
    "<link rel=stylesheet href=//$SITE_HOST/css/x.css>" '<a href="mailto:x@example.com">' '<img src="data:image/png;base64,AA">' \
    '.a{background:url(/x.png)}' '@import "/x.css";' '<a href="/x?a=1&amp;b=2">' '<a href="#top">' \
    '<meta http-equiv="refresh" content="0;url=/en/">' "<img src=\"https://$SITE_HOST/x.png\">" \
    '.a{background-image:image-set("/x.png" 1x)}' '<svg><use href="#icon"/></svg>' '<a href="https://talos.example:50000">' \
    "<img src=HTTPS://$SITE_HOST/x.png>" $'<script src=https://'"$SITE_HOST"$'\t.evil.com/x.js></script>' \
    "<img src=\"//$SITE_HOST:443/x.png\">"; do
    refs <<<"$snippet" | judge_refs >/dev/null || { echo "FAIL: self-test: the page scan refuses $snippet"; broken=1; }
  done
  for snippet in '<a href="//evil.com/">' '<a href="http:evil.com/">' '<img src="https:evil.com/x.png">' \
    '<img src="https:/evil.com/x.png">' '<img src="https:\\evil.com/x.png">' '<img src="\\evil.com/x.png">' \
    "<img src=\"https://$SITE_HOST @evil.com/x.png\">" $'<img src="https://'"$SITE_HOST"$'\n@evil.com/x.png">' \
    "<img src=\"//$SITE_HOST'@evil.com/x.png\">" '<a href="https://tailwindcss.com @evil.com/">' \
    $'<a href="https://tailwindcss.com\t@evil.com/">' '<img srcset="/a.png 1x, //evil.com/b.png 2x">' \
    '<img srcset="/a.png 1x,//evil.com/b.png 2x">' '<meta http-equiv="refresh" content="0;url=//evil.com/">' \
    "<meta http-equiv=\"refresh\" content=\"0; URL='https://evil.com/'\">" '.a{background:url(\/\/evil.com/x.png)}' \
    '.a{background-image:image-set("//evil.com/x.png" 1x)}' '<svg><image href="//evil.com/x.png"/></svg>' \
    '<svg><image xlink:href="//evil.com/x.png"/></svg>' '<a href=https://tailwindcss.com@evil.com/>' \
    '<a href="https://user@github.com/johnnycube/">' '<a href="https://github.com.evil.com/johnnycube/">' \
    '<img src="//evil.com/x.png">' '<a href="https://tailwindcss.com&#64;evil.com/">' '<a href="https&#58;//evil.com/">' \
    '<img src="https&colon;//evil.com/x.png">' "<link href=\"//$SITE_HOST.evil.com/x.css\">" \
    '<script src="//evil.com/x.js"></script>' '@import "//evil.com/x.css";' '<img src="ftp://evil.com/x.png">' \
    '<form action="//evil.com/"></form>' '<video poster=//evil.com/x.png>' '<a href="https://evil.com/">' \
    "<img src=\"https://$SITE_HOST:@evil.com/x.png\">" '<img SRC=HTTPS://evil.com/x.png>' '<base href="//evil.com/">' \
    '<a ping=//evil.com href=/x>' '<link rel=preload as=image imagesrcset="//evil.com/x.png 1x">' \
    "<script src=\"https://$SITE_HOST$(printf '\t').evil.com/x.js\"></script>" \
    $'<script src="https://'"$SITE_HOST"$'\r.evil.com/x.js"></script>' "<img src=\"//$SITE_HOST\\@evil.com/x\">" \
    "<script src=//$SITE_HOST;@evil.com/x.js></script>" "<script src=//$SITE_HOST.evil.com/x.js></script>" \
    "<a href=\"https://talos.example\`.evil.com/\">" $'<img src="//'"$SITE_HOST"$'\t/x.png">' \
    $'<img src="ht\ttps://evil.com/x.png">' $'<img src="/\n/evil.com/x.png">' '<img src="https://tailwindcss.com`@evil.com/x.png">' \
    '<base href="https://github.com/johnnycube/">' '<link rel=stylesheet href="https://github.com/johnnycube/x.css">' \
    '<a href="//talos.example/">x</a><img src="//talos.example/x.png">'; do
    refs <<<"$snippet" | judge_refs >/dev/null && { echo "FAIL: self-test: the page scan takes $snippet"; broken=1; }
  done
  return "$broken"
}
self_test || exit 1
if [[ "${1:-}" == "--self-test" ]]; then
  echo "PASS: self-test of own(), reserved(), allowed(), the scan's cut and the page scan"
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

# Everything a page loads or links to by its markup or its CSS: our host, and for links an example host or the
# allow-list (refs()).
refs "${files[@]}" | judge_refs || fail=1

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
  rest="$(scan_rest "$url")"
  [[ -z "$rest" ]] && continue
  reserved "$rest" && continue
  if allowed "$rest"; then
    seen["$rest"]=$(( ${seen["$rest"]:-0} + 1 ))
  else
    echo "FAIL: URL not on the allow-list: $file: $url"
    fail=1
  fi
done < <(grep -oP "$PLAIN_URL" "${files[@]}" 2>/dev/null || true)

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
echo "== PASS: built offline; nothing in public/ loads from a host other than $SITE_HOST, and every other URL in it is"
echo "   ours, an example host or allow-listed; accessibility $a11y. Not checked: what a script builds or fetches while a"
echo "   page runs, CSS beyond url(), @import and image-set, attributes the scan does not name, markup a browser repairs"

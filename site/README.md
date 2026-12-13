# poctos website

The public site and user guide at <https://poctos.johanneskueber.com>, built with [Hugo](https://gohugo.io) and the
[Hextra](https://github.com/imfing/hextra) theme. It is self-contained: the build needs no network, and the pages
load nothing from another host.

The site is not part of the Gradle build.

## Build

Needs Hugo (developed with v0.171.0). Go is only needed to update the theme.

```
cd site
hugo server            # http://localhost:1313, live reload
hugo --minify          # the site in public/
./check-offline.sh     # build without network, check public/ for anything remote, check accessibility
A11Y=require ./check-offline.sh   # the same, and it fails where the accessibility checks cannot run
```

`check-offline.sh` builds with `hugo --minify` inside `unshare -rn` (a user namespace without network), with
`HUGO_MODULE_PROXY=off`, `GOFLAGS=-mod=vendor` and an empty Hugo cache, and fails on any build warning. Before the
build it checks that the two forms of the accent in `assets/css/tokens.css` agree. Then it scans `public/`. Every
URL a page loads by its markup or its CSS must be on this site: the URL-bearing attributes of every tag, quoted or
not, every `srcset` and `imagesrcset` candidate, a meta refresh, `<base>`, SVG `href` and `xlink:href`, `ping`,
`url()`, `@import` and `image-set`; no page embeds an iframe, embed or object. What the scan does not read the way a
browser would is refused: a tab or line break, a backslash or a character reference (`&#64;`, `&colon;`) in a URL,
`http:` or `https:` without `//`, another scheme but `data:` where a page loads, and whitespace, a quote, a
backtick, `<`, `>` or `@` in an authority. Only the `href` of an `<a>` or `<area>`, a `cite` and a `longdesc` may
also be an example host or on the allow-list. Every other absolute URL in any text file, its scheme in any case,
must be on this site's host, name a host reserved for documentation (the guide's example endpoints) or be on the
allow-list at the top of the script. Each judges the whole authority of a URL, up to `/`, `?`, `#`, a backslash,
whitespace, a quote, a closing tag's `</` or a comment's `*/`: an authority with `@` is refused, the punctuation
that ends a sentence after a link (`)`, `,`, `.`, `:`, `?`) is not part of it, our host and an example host may
carry a port and nothing else, and an allow-list entry's host must be the authority exactly, its path the start of
the URL's path. Not checked: an address that a script builds or fetches while a page runs, CSS other than `url()`,
`@import` and `image-set`, other attributes than those named, and markup a browser repairs in ways the scan does not
read (broken tags or quotes).
`./check-offline.sh --self-test` runs only the check of these rules, which also runs before every build. Where
unprivileged user namespaces are not available, it falls back to the environment variables alone and says so.

Its last step runs `a11y-check.mjs` on `public/` in a headless Chromium:

- every page loads, has text and asks for no file that the site does not have;
- the contrast of every text on every page in light and dark, at 1280 and at 360 px, with the text of `::before`
  and `::after`, the placeholders, and once with the search open;
- a walk through the home page and a guide page with Tab and back with Shift+Tab, at 1280, 768 and 360 px, in
  light and dark, and with Tab in forced colours; and through every other page with Tab, at 360 px in light: every
  stop is on the screen, not inside anything hidden, not under the navbar or anything else, and shows an outline;
- at 360 px with the drawer open, no stop in the page behind it; without JavaScript, no stop in the closed drawer;
- no page scrolls sideways at 320 px.

It needs Node 22 or newer and Chromium (`CHROME=/path` names the browser to use), serves `public/` on 127.0.0.1,
lets the browser resolve no other host, and keeps what the browser writes in a temporary directory that it removes.
Where Node or Chromium is missing, the step is skipped with a message, and the last line says "accessibility NOT
checked". **Before a merge, run `A11Y=require ./check-offline.sh`:** with it a missing Node or Chromium fails the
check, so a pass always means that the accessibility checks ran. `node a11y-check.mjs --walk` prints the tab order
of the home page.

It does not see text that lies over a picture, and it is no test with a screen reader.

## Where the content comes from

| Path | Source |
| --- | --- |
| `content/_index.md` | The home page, as front matter only: the sentence, the facts, the rows of what works and what not yet, the screenshots, the security lines and the install steps. `layouts/home.html` renders it and documents the fields. The fingerprint is read from `content/docs/install.md`, so it stands in one place |
| `content/accessibility.md` | What the app and the site are built for, what is known not to work, what is not checked yet, where to report a problem. Only what the code, the backlog and the site's checks show; it names targets, not colours |
| `content/licences.md` | The licence of the app and the licences of what the site ships, with a link to each text. The same list as `THIRD-PARTY.md` |
| `content/docs/` | The guide. Written from `docs/spec.md`, checked against the maintainer's task list (only "Done" is described) and the code |
| `content/security.md` | Security model from `docs/spec.md` and `docs/decisions/`, and the reporting policy from `SECURITY.md` |
| `content/privacy.md` | Privacy policy |
| `content/releases/` | Generated: `_content.gotmpl` makes one page per `docs/releases/v*.md`, the same files the release workflow publishes. Nothing is copied |
| Screenshots | The committed Roborazzi goldens, `<module>/screenshots/<name>/<size>-<theme>.png`, mounted from `..` (see `module.mounts` in `hugo.yaml`) and shown with the `screenshot` shortcode. Only images a page uses are published. Goldens use fake data only; never add emulator screenshots of real clusters. The home page takes the light golden for the site's light theme and the dark one for its dark theme, unless `params.screenshotTheme` in `hugo.yaml` names one theme for both; poctos does not set it, because the app follows the theme of Android. A tablet golden is small on a phone, so `layouts/home.html` adds a link to the picture in full size there |
| Logo and favicons | `branding/`, generated by `branding/logo.py` and `branding/wordmark.py`, mounted from `..` |
| `static/fonts/` | Atkinson Hyperlegible Next, copied from `ui-kit/src/commonMain/composeResources/font/`, and Atkinson Hyperlegible Mono, the subset the app had before it took JetBrains Mono Nerd Font Mono; the sibling site has the same fonts, which `assets/css/custom.css` names. Their SIL Open Font License texts are beside them |
| `assets/css/tokens.css` | The site's colours and radii as custom properties, light and dark, from `PoctosColors` in `ui-kit`. The only stylesheet that differs between the pock8s and the poctos site. A change of palette is this file alone. The accent stands there twice in each theme, as a colour and as the three `--primary-*` values the theme wants: `check-offline.sh` fails when their hue and saturation differ from the colour's; the lightness is set by hand, as the comment there says. The web app manifest is made from this file (`layouts/_partials/custom/head-end.html`): its `theme_color` and `background_color` are the dark `--poc-page`. The poctos file also gives Hextra's grey scales the ink's hue, which pock8s, with its cool slate, does not need. Nothing else in `site/` names a colour (the logo comes from `branding/`); run the check afterwards, it measures the contrast again |
| `assets/css/custom.css` | Fonts, the theme's variables set from the tokens, the accessibility fixes on top of Hextra, screenshots, the home page, the 404 page and the footer. Uses the tokens only, no colour of its own |

A user-facing change to the app updates `content/` in the same commit. When a release is cut, update
`params.version` in `hugo.yaml`; its notes appear on their own once `docs/releases/v<version>.md` exists.

## Shared with the sibling site

The pock8s and the poctos site use one layout. These files are the same in both repositories, byte for byte; change
them in both:

```
layouts/home.html                       layouts/_partials/poc/glyph.html
layouts/404.html                        layouts/_partials/poc/md.html
layouts/_partials/custom/head-end.html  layouts/_partials/poc/shot.html
layouts/_partials/custom/footer.html    layouts/_shortcodes/screenshot.html
assets/css/custom.css                   layouts/_shortcodes/screenshot-strip.html
a11y-check.mjs                          licenses/hextra-MIT.txt
licenses/tailwindcss-MIT.txt            licenses/heroicons-MIT.txt
```

What makes a site its own is in `hugo.yaml`, `content/`, `assets/css/tokens.css` and the logo from `branding/`.

## Theme: Hextra, pinned and vendored

Hextra is a Hugo module pinned in `go.mod` and `go.sum` and vendored in `_vendor/`, so builds need no network and a
theme update is a reviewable diff. v0.13.0 is commit `adf732f8d97cb8e149d4aba232a449d41cd9e38c`.

To update:

```
git ls-remote https://github.com/imfing/hextra refs/tags/vX.Y.Z 'refs/tags/vX.Y.Z^{}'   # note the commit
hugo mod get -u github.com/imfing/hextra@vX.Y.Z
hugo mod vendor
git diff --stat _vendor go.mod go.sum                                                   # review the theme diff
./check-offline.sh
```

Then update the commit in the comment in `hugo.yaml` and here. Look in the diff for new `resources.GetRemote` calls
and new CDN defaults; the offline check fails on them, but it is easier to see them in the diff. If the theme's
default FlexSearch version changed (`site.Params.search.flexsearch.version` in
`_vendor/github.com/imfing/hextra/layouts/_partials/scripts/search.html`), update the vendored copy too.

`THIRD-PARTY.md` lists what the site ships that the project did not write, with licence and licence text, and
`content/licences.md` shows the same list to visitors; change them together. Hugo vendors only the folders a build
needs, so the `LICENSE` files of the theme, of Tailwind CSS and of Heroicons are not in `_vendor/`; their texts are
in `licenses/`. Take them again from the release when the theme is updated.

## FlexSearch, pinned

The theme's search downloads FlexSearch from jsDelivr during the build unless `params.search.flexsearch.js` points
to a local file. `assets/vendor/flexsearch/` holds `flexsearch.bundle.min.js` 0.8.143 from the npm registry tarball,
checked against the registry's sha512 integrity, with its licence. Its `README.md` has the hashes and the update
steps.

## What is off on purpose

No analytics, no comments, no Google Fonts, no external images or embeds. Mermaid, KaTeX, MathJax, asciinema,
Swagger, photoswipe and medium-zoom are not used; remote icon sets (lucide, tabler, simple-icons) are disabled with
`params.icons.remote.enable: false`, so only Hextra's built-in icons work. Hextra's page context menu, which links to
outside chat services, is off.

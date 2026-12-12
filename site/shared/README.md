# shared/

What the docs sites of johanneskueber.com have in common, on top of the [Hextra](https://github.com/imfing/hextra)
theme: the version picker, search per version, what search engines and answer engines read, the base stylesheet and the
checks. It is the same directory, byte for byte, in every repository that has such a site. Change it in one, then copy
it to the others:

```sh
site/shared/sync.sh ../one-site ../another-site …           # copy
site/shared/sync.sh --check ../one-site ../another-site …   # compare
```

A file at the same place in the site's own `layouts/` or `assets/` wins over the one here, so a site that needs
something else overrides it there and leaves this directory alone. That depends on the order of the mounts in
`hugo.yaml`, since Hugo takes the first of two for layouts and the last for assets: `layouts` before `shared/layouts`,
`shared/assets` before `assets`. `check.sh` fails on the wrong order when it matters.

| Path | What it is |
|---|---|
| `versions.py` | The versions of the site: `cut` records a release, `check` finds stale config, `labels` reads the newest patches from the git tags |
| `check.sh` | Builds the site without network and checks it; `check-links.py` and `a11y-check.mjs` are its parts |
| `layouts/_partials/docs/` | Version picker and notice, canonical link, JSON-LD, social cards |
| `layouts/_partials/{head,navbar,navbar-link,sidebar}.html`, `scripts/search.html`, `shortcodes/card.html`, `_markup/render-link.html`, `assets/js/flexsearch.js` | Hextra v0.13.0's files with one change each, named in their first line. Compare them again when the theme is updated |
| `layouts/llms.txt`, `*.markdown.md` | `/llms.txt`, and every page as Markdown at its address with `.md` |
| `assets/css/custom.css` | The base look and the accessibility fixes; names no colour and no font |
| `assets/css/shared.css` | The version picker, the notice on older versions |
| `assets/vendor/flexsearch/`, `licenses/` | The pinned search library, and the licences of what every site ships |

## Release a version

A new minor or major release needs its docs: cut them in the release commit, before the tag.

```sh
site/shared/versions.py cut 1.4.0   # content/ becomes versions/v1.4/, the latest; commit it with the release
site/shared/check.sh
```

The deploy runs on the tag and stops when the docs of that minor are missing. A patch release needs nothing: the deploy
reads its number and date from the tag. When a patch changed what the docs say, copy them again with
`versions.py cut 1.4.1 --docs`.

To correct a page of a released version, edit it in `versions/vX.Y/content/`, and in `content/` where the next version
says the same. Then run the workflow by hand.

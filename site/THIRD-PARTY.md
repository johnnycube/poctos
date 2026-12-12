# Third-party software and fonts in the poctos website

What the built site contains that the project did not write, under which licence, and where the licence text is.
The built site serves the texts under `/licenses/` and `/fonts/`, and its page `/licences/` links to each of them.

| What | Version | Where it is | Licence | Licence text |
| --- | --- | --- | --- | --- |
| [Hextra](https://github.com/imfing/hextra), the Hugo theme: templates, styles, scripts and built-in icons | v0.13.0 | `_vendor/github.com/imfing/hextra/` | MIT | `shared/licenses/hextra-MIT.txt`, served as `/licenses/hextra-MIT.txt` |
| [Tailwind CSS](https://github.com/tailwindlabs/tailwindcss), compiled into Hextra's stylesheet | v4.3.0 | `_vendor/github.com/imfing/hextra/assets/css/compiled/main.css` | MIT | `shared/licenses/tailwindcss-MIT.txt`, served as `/licenses/tailwindcss-MIT.txt` |
| [Heroicons](https://github.com/tailwindlabs/heroicons), among the icons Hextra brings; the pages contain the icons they use as inline SVG | v1, outlined | `_vendor/github.com/imfing/hextra/data/icons.yaml` | MIT | `shared/licenses/heroicons-MIT.txt`, served as `/licenses/heroicons-MIT.txt` |
| [FlexSearch](https://github.com/nextapps-de/flexsearch), the search | 0.8.143 | `shared/assets/vendor/flexsearch/` | Apache License 2.0 | `shared/assets/vendor/flexsearch/LICENSE`, served as `/licenses/flexsearch-Apache-2.0.txt` |
| Atkinson Hyperlegible Next, the typeface | as in `ui-kit` | `static/fonts/atkinson_next_*.ttf` | SIL Open Font License 1.1 | `static/fonts/AtkinsonHyperlegibleNext-OFL.txt` |
| Atkinson Hyperlegible Mono, the monospace typeface | the subset `ui-kit` had before JetBrains Mono Nerd Font Mono | `static/fonts/atkinson_mono_*.ttf` | SIL Open Font License 1.1 | `static/fonts/AtkinsonHyperlegibleMono-OFL.txt` |

Hugo builds the site and is not part of it.

The Hugo module vendors only the folders a build needs, so the `LICENSE` files of Hextra, Tailwind CSS and Heroicons
are not in `_vendor/`. The three files in `shared/licenses/` are the texts of their repositories; the one of Hextra is that
of v0.13.0. Take them again from the release when the theme is updated.

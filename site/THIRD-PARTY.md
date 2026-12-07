# Third-party software and fonts in the poctos website

What the built site contains that the project did not write, under which licence, and where the licence text is.
The built site serves the texts under `/licenses/` and `/fonts/`.

| What | Version | Where it is | Licence | Licence text |
| --- | --- | --- | --- | --- |
| [Hextra](https://github.com/imfing/hextra), the Hugo theme: templates, styles, scripts and built-in icons | v0.13.0 | `_vendor/github.com/imfing/hextra/` | MIT | `licenses/hextra-MIT.txt`, served as `/licenses/hextra-MIT.txt` |
| Tailwind CSS, compiled into Hextra's stylesheet | v4.3.0 | `_vendor/github.com/imfing/hextra/assets/css/compiled/main.css` | MIT | Not in this repository. The stylesheet keeps Tailwind's licence comment |
| [FlexSearch](https://github.com/nextapps-de/flexsearch), the search | 0.8.143 | `assets/vendor/flexsearch/` | Apache License 2.0 | `assets/vendor/flexsearch/LICENSE`, served as `/licenses/flexsearch-Apache-2.0.txt` |
| Atkinson Hyperlegible Next, the typeface | as in `ui-kit` | `static/fonts/atkinson_next_*.ttf` | SIL Open Font License 1.1 | `static/fonts/AtkinsonHyperlegibleNext-OFL.txt` |
| Atkinson Hyperlegible Mono, the monospace typeface | as in `ui-kit` | `static/fonts/atkinson_mono_*.ttf` | SIL Open Font License 1.1 | `static/fonts/AtkinsonHyperlegibleMono-OFL.txt` |

Hugo builds the site and is not part of it.

The Hugo module vendors only the folders a build needs, so Hextra's own `LICENSE` file is not in `_vendor/`.
`licenses/hextra-MIT.txt` is the MIT License with the copyright holder that the theme's `theme.toml` names.
When the theme is updated, compare it with the `LICENSE` file of that release.

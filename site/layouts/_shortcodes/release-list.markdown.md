{{- /* The release-list shortcode in the Markdown of a page. docs/markdown.html makes the addresses absolute. */ -}}
{{- range $i, $page := .Page.RegularPages.ByWeight }}{{ if $i }}
{{ end }}- [{{ .Title }}]({{ .RelPermalink }}){{ end -}}

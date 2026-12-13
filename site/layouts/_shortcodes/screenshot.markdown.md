{{- /* The screenshot shortcode in the Markdown of a page: an image link with its text alternative. Parameters as in screenshot.html. */ -}}
{{- $src := .Get "src" -}}
{{- $folder := cond (eq site.Version.Name "next") "screenshots" (printf "versions/%s/screenshots" site.Version.Name) -}}
{{- $img := resources.Get (printf "%s/%s" $folder $src) -}}
{{- if not $img -}}
  {{- errorf "screenshot %q not found under assets/%s (%s)" $src $folder .Position -}}
{{- end -}}
![{{ replaceRE `([\[\]])` `\$1` (.Get "alt") }}]({{ $img.Permalink }})
{{- with .Get "caption" }}

{{ . }}
{{- end -}}

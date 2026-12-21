package main

import (
	"html/template"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"

	"github.com/skip2/go-qrcode"
)

var discordPage = template.Must(template.ParseFS(pages, "web/discord.html"))
var discordState = regexp.MustCompile(`^chordly_[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$`)

type handoffImage struct {
	Size int
	Path string
}

// The phone holds the PKCE verifier. No polling, external QR service or code store.
// The fragment is read locally on the phone and removed before the user continues.
func handoffURL(raw string) string {
	if len(raw) > 4096 {
		return ""
	}
	q, err := url.ParseQuery(raw)
	if err != nil || len(q["state"]) != 1 || !discordState.MatchString(q.Get("state")) ||
		len(q["code"]) != 1 || q.Get("code") == "" || len(q.Get("code")) > 512 || q.Has("error") ||
		(q.Has("iss") && (len(q["iss"]) != 1 || q.Get("iss") != "https://discord.com")) {
		return ""
	}
	return "https://chordly.duckdns.org/discord/callback#" + url.Values{"state": q["state"], "code": q["code"]}.Encode()
}

func discordCallback(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("X-Robots-Tag", "noindex, nofollow")
	var img handoffImage
	if target := handoffURL(r.URL.RawQuery); target != "" {
		if qr, err := qrcode.New(target, qrcode.Medium); err == nil {
			matrix := qr.Bitmap()
			img.Size = len(matrix)
			var path strings.Builder
			for y, row := range matrix {
				for x, black := range row {
					if black {
						path.WriteString("M" + strconv.Itoa(x) + " " + strconv.Itoa(y) + "h1v1h-1z")
					}
				}
			}
			img.Path = path.String()
		}
	}
	_ = discordPage.Execute(w, img)
}

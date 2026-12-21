package main

import (
	"bytes"
	"chordly.local/server/config"
	"context"
	"encoding/json"
	"fmt"
	qrcode "github.com/skip2/go-qrcode"
	"io"
	"net/http"
	"regexp"
	"strings"
	"sync"
	"time"
)

const githubRepo = "izalmakestuff/Chordly"
const releaseAPI = "https://api.github.com/repos/" + githubRepo + "/releases/latest"
const releaseBase = "https://github.com/" + githubRepo + "/releases/download/"

var versionRE = regexp.MustCompile(`^v[0-9]+\.[0-9]+\.[0-9]+$`)
var digestRE = regexp.MustCompile(`^sha256:[a-f0-9]{64}$`)

type androidFile struct {
	ABI   string `json:"abi"`
	Name  string `json:"name"`
	URL   string `json:"url"`
	Bytes int64  `json:"bytes"`
	SHA   string `json:"sha256"`
}
type appRelease struct {
	Reports []string      `json:"reports,omitempty"`
	Status  string        `json:"status"`
	Tag     string        `json:"version,omitempty"`
	Files   []androidFile `json:"files,omitempty"`
}
type githubRelease struct {
	Body       string `json:"body"`
	Draft      bool
	Prerelease bool
	Tag        string `json:"tag_name"`
	Assets     []struct {
		Name, State, Digest string
		URL                 string `json:"browser_download_url"`
		Size                int64
	}
}

func selectRelease(r githubRelease) appRelease {
	result := appRelease{Status: "pending"}
	if r.Draft || r.Prerelease || !versionRE.MatchString(r.Tag) {
		return result
	}
	for _, abi := range []string{"arm64-v8a", "universal", "armeabi-v7a", "x86_64"} {
		name := "Chordly-" + r.Tag
		if abi != "universal" {
			name += "_" + abi
		}
		name += ".apk"
		for _, a := range r.Assets {
			if a.Name != name || a.State != "uploaded" || a.Size <= 0 || a.URL != releaseBase+r.Tag+"/"+name || !digestRE.MatchString(a.Digest) {
				continue
			}
			result.Status = "ready"
			result.Tag = r.Tag
			if abi == "universal" {
				// Read only exact, hash-bound declarations. Never render release notes as HTML.
				for _, provider := range []string{"VirusTotal", "MetaDefender"} {
					for _, line := range strings.Split(r.Body, "\n") {
						if strings.EqualFold(strings.TrimSpace(line), provider+" "+a.Digest) {
							result.Reports = append(result.Reports, provider)
							break
						}
					}
				}
			}
			result.Files = append(result.Files, androidFile{abi, name, a.URL, a.Size, strings.TrimPrefix(a.Digest, "sha256:")})
			break
		}
	}
	return result
}

func fetchRelease(ctx context.Context, client *http.Client) appRelease {
	bad := appRelease{Status: "unavailable"}
	req, _ := http.NewRequestWithContext(ctx, "GET", releaseAPI, nil)
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("User-Agent", "Chordly-downloads")
	res, e := client.Do(req)
	if e != nil {
		return bad
	}
	defer res.Body.Close()
	if res.StatusCode == 404 {
		return appRelease{Status: "pending"}
	}
	if res.StatusCode != 200 {
		return bad
	}
	b, e := io.ReadAll(io.LimitReader(res.Body, 512*1024+1))
	var r githubRelease
	if e != nil || len(b) > 512*1024 || json.Unmarshal(b, &r) != nil {
		return bad
	}
	return selectRelease(r)
}

type releaseCache struct {
	sync.Mutex
	until      time.Time
	value      appRelease
	refreshing bool
	client     *http.Client
}

func (c *releaseCache) current() appRelease {
	c.Lock()
	if time.Now().Before(c.until) || c.refreshing {
		v := c.value
		c.Unlock()
		if v.Status == "" {
			return appRelease{Status: "checking"}
		}
		return v
	}
	c.refreshing = true
	c.Unlock()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	result := fetchRelease(ctx, c.client)
	c.Lock()
	defer c.Unlock()
	c.refreshing = false
	c.value = result
	c.until = time.Now().Add(10 * time.Minute)
	if result.Status == "unavailable" {
		c.until = time.Now().Add(2 * time.Minute)
	}
	return result
}

var homeHTML = asset("index.html", "text/html")

func homePage(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Vary", "Accept")
	if strings.Contains(r.Header.Get("Accept"), "application/json") && !strings.Contains(r.Header.Get("Accept"), "text/html") {
		handleRoot(w, r)
		return
	}
	homeHTML(w, r)
}

func registerSite(m *http.ServeMux) {
	cache := &releaseCache{client: &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}}
	registerDownloads(m, cache)
	m.HandleFunc("GET /discord/callback", discordCallback)
	m.HandleFunc("GET /discord.js", asset("discord.js", "text/javascript"))
	for _, page := range []string{"privacy", "terms", "disclaimer"} {
		m.HandleFunc("GET /"+page, asset(page+".html", "text/html"))
	}
	m.HandleFunc("GET /api/v1/android", func(w http.ResponseWriter, r *http.Request) {
		jsonResponse(w, 200, cache.current())
	})
	for name, mime := range map[string]string{"site.css": "text/css", "site.js": "text/javascript", "mark.svg": "image/svg+xml", "cover.webp": "image/webp", "bold.ttf": "font/ttf", "regular.ttf": "font/ttf", "OFL.txt": "text/plain", "drift.mp3": "audio/mpeg"} {
		data, err := pages.ReadFile("web/" + name)
		if err != nil {
			panic(err)
		}
		m.HandleFunc("GET /"+name, func(w http.ResponseWriter, r *http.Request) {
			w.Header().Set("Content-Type", mime)
			w.Header().Set("Cache-Control", "public,max-age=3600")
			http.ServeContent(w, r, name, time.Time{}, bytes.NewReader(data))
		})
	}
	origin := config.PublicOrigin
	if origin == "" {
		origin = "https://chordly.duckdns.org"
	}
	code, err := qrcode.Encode(fmt.Sprintf("%s/#download", origin), qrcode.Medium, 280)
	if err != nil {
		panic(err)
	}
	m.HandleFunc("GET /android-qr.png", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/png")
		w.Write(code)
	})
}

func registerDownloads(m *http.ServeMux, cache *releaseCache) {
	m.HandleFunc("GET /download", func(w http.ResponseWriter, r *http.Request) {
		release := cache.current()
		for _, file := range release.Files {
			if file.ABI == "universal" && release.Status == "ready" {
				if digest := r.URL.Query().Get("sha256"); digest != "" && digest != file.SHA {
					http.Error(w, "The release changed. Refresh the Chordly download page before downloading.", http.StatusConflict)
					return
				}
				http.Redirect(w, r, file.URL, http.StatusFound)
				return
			}
		}
		w.Header().Set("Retry-After", "120")
		http.Error(w, "The Chordly download is currently unavailable. Please return to the website and try again later.", http.StatusServiceUnavailable)
	})
}

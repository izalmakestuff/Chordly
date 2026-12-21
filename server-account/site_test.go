package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

type releaseTransport func(*http.Request) (*http.Response, error)

func (f releaseTransport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

func TestDownloadFiltering(t *testing.T) {
	file := func(n string) string {
		return fmt.Sprintf(`{"name":"%s","browser_download_url":"%sv2.0.1/%s","state":"uploaded","size":501,"digest":"sha256:%s"}`, n, releaseBase, n, strings.Repeat("a", 64))
	}
	body := `{"tag_name":"v2.0.1","assets":[` + file("Chordly-v2.0.1.apk") + "," + file("Chordly-v2.0.1_arm64-v8a.apk") + "," + file("ChordlyTV-v2.0.1.apk") + "," + file("app-prod-debug.apk") + "]}"
	var calls atomic.Int32
	mock := func(status int, data string) *http.Client {
		return &http.Client{Transport: releaseTransport(func(r *http.Request) (*http.Response, error) {
			calls.Add(1)
			if r.URL.String() != releaseAPI {
				t.Error("unexpected repo")
			}
			return &http.Response{StatusCode: status, Body: io.NopCloser(strings.NewReader(data))}, nil
		})}
	}
	cache := &releaseCache{client: mock(200, body)}
	var group sync.WaitGroup
	for i := 0; i < 30; i++ {
		group.Go(func() { cache.current() })
	}
	group.Wait()
	v := cache.current()
	if calls.Load() != 1 || v.Status != "ready" || len(v.Files) != 2 || v.Files[0].ABI != "arm64-v8a" || v.Files[1].ABI != "universal" {
		t.Fatalf("invalid release %+v", v)
	}
	for _, input := range []string{strings.ReplaceAll(body, "github.com", "example.org"), strings.ReplaceAll(body, "sha256:", ""), strings.ReplaceAll(body, "uploaded", "new"), strings.Replace(body, "{", `{"prerelease":true,`, 1), strings.Replace(body, "{", `{"draft":true,`, 1)} {
		if result := fetchRelease(context.Background(), mock(200, input)); result.Status != "pending" {
			t.Fatal(result)
		}
	}
	for status, want := range map[int]string{404: "pending", 500: "unavailable", 403: "unavailable", 200: "unavailable"} {
		if v := fetchRelease(context.Background(), mock(status, "bad json")); v.Status != want {
			t.Fatal(v)
		}
	}
}

func TestSite(t *testing.T) {
	handler := routes()
	for _, item := range []struct{ url, accept, kind string }{{"/", "text/html", "text/html"}, {"/", "application/json", "application/json"}, {"/api/status", "", "application/json"}, {"/site.js", "", "text/javascript"}, {"/android-qr.png", "", "image/png"}, {"/cover.webp", "", "image/webp"}, {"/healthz", "", "application/json"}, {"/drift.mp3", "", "audio/mpeg"}} {
		r := httptest.NewRequest("GET", item.url, nil)
		r.Header.Set("Accept", item.accept)
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, r)
		if w.Code != 200 || w.Body.Len() == 0 || !strings.HasPrefix(w.Header().Get("Content-Type"), item.kind) {
			t.Fatal(item, w.Code)
		}
	}
}

func TestWebsiteSingleDownload(t *testing.T) {
	cache := &releaseCache{until: time.Now().Add(time.Hour)}
	m := http.NewServeMux()
	registerDownloads(m, cache)
	url := releaseBase + "v1.2.3/Chordly-v1.2.3.apk"
	specific := androidFile{ABI: "special", URL: "wrong"}
	all := androidFile{ABI: "universal", URL: url}
	for _, tc := range []struct {
		status   string
		files    []androidFile
		code     int
		location string
	}{
		{"pending", nil, 503, ""}, {"unavailable", nil, 503, ""}, {"ready", []androidFile{specific}, 503, ""},
		{"ready", []androidFile{specific, all}, 302, url},
	} {
		cache.value = appRelease{Status: tc.status, Files: tc.files}
		w := httptest.NewRecorder()
		m.ServeHTTP(w, httptest.NewRequest("GET", "/download", nil))
		if w.Code != tc.code || w.Header().Get("Location") != tc.location {
			t.Fatalf("unexpected download response %d %s", w.Code, w.Header().Get("Location"))
		}
	}
}

func TestWebsiteScanReports(t *testing.T) {
	hash := strings.Repeat("b", 64)
	name := "Chordly-v2.0.0.apk"
	var release githubRelease
	body := fmt.Sprintf(`{"tag_name":"v2.0.0","assets":[{"name":"%s","browser_download_url":"%sv2.0.0/%s","state":"uploaded","size":501,"digest":"sha256:%s"}]}`, name, releaseBase, name, hash)
	if err := json.Unmarshal([]byte(body), &release); err != nil {
		t.Fatal(err)
	}
	release.Body = "VirusTotal sha256:" + hash + "\r\nMetaDefender sha256:" + strings.Repeat("a", 64)
	v := selectRelease(release)
	if len(v.Reports) != 1 || v.Reports[0] != "VirusTotal" {
		t.Fatal(v)
	}
	release.Body += "\nMetaDefender sha256:" + hash
	if len(selectRelease(release).Reports) != 2 {
		t.Fatal("missing second report")
	}
	m := http.NewServeMux()
	registerDownloads(m, &releaseCache{until: time.Now().Add(time.Hour), value: v})
	for sha, status := range map[string]int{hash: 302, strings.Repeat("a", 64): 409} {
		w := httptest.NewRecorder()
		m.ServeHTTP(w, httptest.NewRequest("GET", "/download?sha256="+sha, nil))
		if w.Code != status {
			t.Fatal(w.Code)
		}
	}
}

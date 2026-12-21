package main

import (
	"chordly.local/server/config"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestPinnedModels(t *testing.T) {
	old, base := config.PinnedModels, config.ModelBase
	defer func() { config.PinnedModels, config.ModelBase = old, base }()
	config.PinnedModels = true
	config.ModelBase = ""
	for _, m := range manifest {
		w := httptest.NewRecorder()
		routes().ServeHTTP(w, httptest.NewRequest("GET", "/api/models/"+m.ID+"/download", nil))
		if w.Code != 307 || w.Header().Get("Location") != pinnedModels+m.Filename {
			t.Fatal(m.ID)
		}
	}
}
func TestTimedGateway(t *testing.T) {
	old, lib, legacy, g := config.Lyrics, lrclibURL, upstream, modern
	defer func() {
		config.Lyrics, lrclibURL, upstream, modern = old, lib, legacy, g
		lrState.next = time.Time{}
		legacyState.next = time.Time{}
	}()
	mock := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/get" {
			w.WriteHeader(403)
			return
		}
		if r.URL.Query().Get("artist_name") != "A & B" {
			t.Error("bad encoding")
		}
		raw := "lines:\n- text: One two\n  start_ms: 1200\n  end_ms: 2300\n  words:\n  - {text: One, start_ms: 1200, end_ms: 1700}\n  - {text: two, start_ms: 1900, end_ms: 2300}"
		title := r.URL.Query().Get("track_name")
		if title == "Bad" {
			raw = "broken: ["
		}
		json.NewEncoder(w).Encode(map[string]any{"title": title, "trackName": title, "artistName": "A & B", "duration": 60, "hasWordSync": true, "lyricsfile": raw, "syncedLyrics": "[00:01.20]One two"})
	}))
	defer mock.Close()
	config.Lyrics = true
	lrclibURL = mock.URL + "/get"
	upstream = mock.URL + "/"
	modern = newGateway()
	h := routes()
	check := func(title string, status int, match string) {
		r := httptest.NewRequest("GET", "/api/v2/lyrics?videoId=example0001&artist=A+%26+B&duration=60&title="+title, nil)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != status || !strings.Contains(w.Body.String(), match) {
			t.Fatalf("%d %s", w.Code, w.Body.String())
		}
	}
	check("", 400, "invalid_track")
	check("Good", 200, `"endMs":1700`)
	check("Good", 200, `"syncType":"WORD"`)
	check("Bad", 200, `"syncType":"LINE"`)
	if time.Until(legacyState.next) < time.Minute {
		t.Fatal("403 backoff")
	}
	if strings.Contains(httpGroup("/api/v2/lyrics?title=private", 502), "private") {
		t.Fatal("metrics leaked query")
	}
}

func TestOverlappingVocals(t *testing.T) {
	lines := timedLines("lines:\n- {text: Harmony, start_ms: 1500, end_ms: 2300}\n- {text: Lead, start_ms: 1300, end_ms: 2200}", 60)
	if len(lines) != 2 || lines[0].Text != "Lead" {
		t.Fatal("overlapping lines dropped")
	}
}

func TestWordOnsets(t *testing.T) {
	raw := "lines:\n- text: One two three\n  start_ms: 1000\n  end_ms: 2800\n  words:\n  - {text: One, start_ms: 1000}\n  - {text: two, start_ms: 1330, end_ms: 1560}\n  - {text: three, start_ms: 1700}"
	lines := timedLines(raw, 60)
	if len(lines) != 1 || len(lines[0].Words) != 3 {
		t.Fatal("missing onset-only lyrics")
	}
	for i, end := range []int{1330, 1560, 2800} {
		if lines[0].Words[i].End != end {
			t.Errorf("word %d end", i)
		}
	}
	if len(timedLines(strings.Replace(raw, "1330", "910", 1), 60)[0].Words) != 0 {
		t.Fatal("backward timestamps")
	}
}
func TestLabelMetadata(t *testing.T) {
	q := recording(query{Artist: "NoCopyrightSounds", Title: "Robin Hustin x TobiMorrow - Light It Up (feat. Jex) [NCS Release]"})
	if q.Title != "Light It Up" || q.Artist != "Robin Hustin" {
		t.Fatal(q)
	}
}

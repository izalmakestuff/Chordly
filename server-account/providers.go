package main

import (
	"chordly.local/server/config"
	"context"
	"encoding/json"
	"net/http"
	"regexp"
	"strings"
	"sync"
	"time"
)

type model struct {
	ID        string `json:"id"`
	Name      string `json:"name"`
	Filename  string `json:"filename"`
	Size      int    `json:"size"`
	SHA       string `json:"sha256"`
	Version   string `json:"version"`
	URL       string `json:"downloadUrl"`
	Available bool   `json:"available"`
}

var manifest = []model{
	{"beat", "Beat tracker", "beat_this_final0_q8.onnx", 23138816, "7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd", "1", "", false},
	{"vocals", "Vocal tracker", "vocals_umxhq_int8.onnx", 9054206, "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb", "1", "", false},
	{"stems", "Karaoke", "stems_scnet_q8.onnx", 26844182, "2b7ea1b451dc18a4c51d25ffbd4e4b3d4570bd9a1798425ba421f05b29abede5", "1", "", false},
}

const pinnedModels = "https://github.com/kushagrasinghx/BitChord/releases/download/v1.11.1/model_"

func modelURL(m model) string {
	if config.ModelBase != "" {
		return config.ModelBase + "/v" + m.Version + "/" + m.Filename
	}
	if config.PinnedModels {
		return pinnedModels + m.Filename
	}
	return ""
}

func models(w http.ResponseWriter, r *http.Request) {
	if !config.Models {
		jsonError(w, 503, "disabled", "Models disabled")
		return
	}
	id := r.PathValue("id")
	list := append([]model(nil), manifest...)
	for i := range list {
		m := &list[i]
		target := modelURL(*m)
		m.Available = target != ""
		if m.Available {
			m.URL = config.PublicOrigin + "/api/models/" + m.ID + "/download"
		}
		if m.ID == id {
			if strings.HasSuffix(r.URL.Path, "/download") {
				if !m.Available {
					jsonError(w, 503, "unavailable", "No storage configured")
					return
				}
				downloads.Add(1)
				http.Redirect(w, r, target, 307)
				return
			}
			jsonResponse(w, 200, m)
			return
		}
	}
	if id != "" {
		jsonError(w, 404, "unknown_model", "Unknown model")
		return
	}
	jsonResponse(w, 200, map[string]any{"version": 1, "models": list})
}

var videoID = regexp.MustCompile("^[a-zA-Z0-9_-]{11}$")
var upstream = "https://api-lyrics.simpmusic.org/v1/"
var client = &http.Client{Timeout: 4 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}

type result struct {
	kind   string
	status int
	body   []byte
	until  time.Time
	done   chan struct{}
}
type gateway struct {
	sync.Mutex
	entries    map[string]*result
	pending    map[string]*result
	used, fail int
	retry      time.Time
}

func newGateway() *gateway {
	return &gateway{entries: make(map[string]*result), pending: make(map[string]*result)}
}

var cache = newGateway()
var modern = newGateway()

func lyrics(w http.ResponseWriter, r *http.Request) {
	if !config.Lyrics {
		count("Lyrics disabled")
		jsonError(w, 503, "disabled", "Lyrics disabled")
		return
	}
	id := r.PathValue("video")
	g := cache
	var q query
	if r.URL.Path == "/api/v2/lyrics" {
		var ok bool
		q, ok = readQuery(r)
		if !ok {
			jsonError(w, 400, "invalid_track", "Expected videoId, title, artist and duration in seconds")
			return
		}
		key, _ := json.Marshal(q)
		id = string(key)
		g = modern
	} else if !videoID.MatchString(id) {
		jsonError(w, 400, "invalid_video", "Expected 11 characters")
		return
	}
	lookups.Add(1)

	g.Lock()
	x := g.entries[id]
	if x != nil && time.Now().Before(x.until) {
		hits.Add(1)
		g.Unlock()
	} else {
		if x != nil {
			g.used -= len(x.body)
			delete(g.entries, id)
		}
		x = g.pending[id]
		if x == nil {
			if len(g.pending) >= 4 || time.Now().Before(g.retry) {
				g.Unlock()
				jsonError(w, 503, "busy", "Try later")
				return
			}
			x = &result{done: make(chan struct{})}
			g.pending[id] = x
			go g.fetch(id, x, q)
		}
		g.Unlock()
		select {
		case <-r.Context().Done():
			return
		case <-x.done:
		}
	}
	if x.status != 200 {
		jsonError(w, x.status, "lyrics_unavailable", "Try the next provider")
		return
	}
	w.Header().Set("Content-Type", "application/json")
	if x.kind != "" {
		count(x.kind + " lyrics")
	}
	w.Write(x.body)
}
func (g *gateway) fetch(id string, x *result, q query) {
	x.status = 502
	defer func() {
		g.Lock()
		defer g.Unlock()
		delete(g.pending, id)
		if x.status >= 500 {
			g.fail++
			if g.fail >= 3 {
				g.retry = time.Now().Add(30 * time.Second)
				g.fail = 0
			}
		} else {
			g.fail = 0
			ttl := config.CacheSeconds
			if x.status == 404 {
				ttl = min(ttl, 30)
			}
			if ttl > 0 && config.CacheBytes > 0 && len(x.body) <= config.CacheBytes {
				for len(g.entries) >= 256 || g.used+len(x.body) > config.CacheBytes {
					var key string
					for k, v := range g.entries {
						if key == "" || v.until.Before(g.entries[key].until) {
							key = k
						}
					}
					g.used -= len(g.entries[key].body)
					delete(g.entries, key)
				}
				x.until = time.Now().Add(time.Duration(ttl) * time.Second)
				g.entries[id] = x
				g.used += len(x.body)
			}
		}
		close(x.done)
	}()
	if q.Video != "" {
		resolve(q, x)
		return
	}
	b, status := legacyState.get(context.Background(), upstream+id)
	if status == 404 {
		x.status = 404
		return
	}
	if status != 200 {
		return
	}
	var doc struct {
		Success bool              `json:"success"`
		Data    []json.RawMessage `json:"data"`
	}
	if json.Unmarshal(b, &doc) != nil {
		return
	}
	if !doc.Success || len(doc.Data) == 0 {
		x.status = 404
		return
	}
	x.body = b
	x.status = 200
}

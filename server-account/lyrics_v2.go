package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/url"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode/utf8"

	"go.yaml.in/yaml/v3"
)

var lrclibURL = "https://lrclib.net/api/get"
var richStamp = regexp.MustCompile(`(<|&lt;)\d{1,3}:\d{2}[.:]\d{2,3}(>|&gt;)`)
var lineStamp = regexp.MustCompile(`\[\d{1,3}:\d{2}[.:]\d{2,3}\]`)

type lyricWord struct {
	Text  string `json:"text"`
	Start int    `yaml:"start_ms" json:"startMs"`
	End   int    `yaml:"end_ms" json:"endMs"`
}
type lyricLine struct {
	lyricWord `yaml:",inline"`
	Words     []lyricWord `json:"words,omitempty"`
}
type track struct {
	Duration int         `json:"duration"`
	Rich     string      `json:"richSyncLyrics,omitempty"`
	Synced   string      `json:"syncedLyrics,omitempty"`
	Plain    string      `json:"plainLyrics,omitempty"`
	Lines    []lyricLine `json:"lines,omitempty"`
}

func (t track) quality() int {
	for _, l := range t.Lines {
		if len(l.Words) > 0 {
			return 3
		}
	}
	if richStamp.MatchString(t.Rich) && lineStamp.MatchString(t.Rich) {
		return 3
	}
	if lineStamp.MatchString(t.Synced) {
		return 2
	}
	if strings.TrimSpace(t.Plain) != "" {
		return 1
	}
	return 0
}
func timedLines(raw string, seconds int) []lyricLine {
	var doc struct{ Lines []lyricLine }
	if yaml.Unmarshal([]byte(raw), &doc) != nil || len(doc.Lines) > 1200 {
		return nil
	}
	sort.SliceStable(doc.Lines, func(i, j int) bool { return doc.Lines[i].Start < doc.Lines[j].Start })
	for i := range doc.Lines {
		l := &doc.Lines[i]
		if l.Start < 0 || l.End <= l.Start || l.End > (seconds+4)*1000 || len(l.Words) > 256 {
			return nil
		}
		last := l.Start
		for j := range l.Words {
			w := &l.Words[j]
			// Lyricsfile may supply only word onsets. Keep explicit gaps, and
			// close the last word at the line boundary rather than the next verse.
			if w.End == 0 {
				w.End = l.End
				if j+1 < len(l.Words) {
					w.End = l.Words[j+1].Start
				}
			}
			if w.Start < last || w.End <= w.Start || w.End > l.End || strings.TrimSpace(w.Text) == "" {
				l.Words = nil
				break
			}
			last = w.Start
		}
	}
	return doc.Lines
}

type query struct {
	Video, Title, Artist string
	Duration             int
}

func readQuery(r *http.Request) (query, bool) {
	v := r.URL.Query()
	n, _ := strconv.Atoi(v.Get("duration"))
	q := query{v.Get("videoId"), strings.TrimSpace(v.Get("title")), strings.TrimSpace(v.Get("artist")), n}
	valid := func(s string) bool {
		return len(s) > 0 && len(s) <= 384 && utf8.ValidString(s) && !strings.ContainsAny(s, "\x00\r\n")
	}
	return q, videoID.MatchString(q.Video) && valid(q.Title) && valid(q.Artist) && n > 0 && n <= 14400
}

type providerState struct {
	sync.Mutex
	calls, failures, elapsed int64
	last                     int
	next                     time.Time
}

var lrState, legacyState providerState
var librarySlot = make(chan struct{}, 1)

func (p *providerState) snapshot() map[string]any {
	p.Lock()
	defer p.Unlock()
	return map[string]any{"calls": p.calls, "errors": p.failures, "lastStatus": p.last, "meanMs": p.elapsed / max(1, p.calls), "cooldownSec": max(0, int(time.Until(p.next).Seconds()))}
}
func (p *providerState) get(ctx context.Context, target string) (body []byte, status int) {
	if p == &lrState {
		select {
		case librarySlot <- struct{}{}:
			defer func() { <-librarySlot }()
		case <-ctx.Done():
			return nil, 503
		}
		p.Lock()
		delay := time.Until(p.next)
		p.Unlock()
		if delay > 0 && delay <= 750*time.Millisecond {
			select {
			case <-time.After(delay):
			case <-ctx.Done():
				return nil, 503
			}
		}
	}
	start := time.Now()
	p.Lock()
	if start.Before(p.next) {
		p.Unlock()
		return nil, 503
	}
	if p == &lrState {
		p.next = start.Add(750 * time.Millisecond)
	}
	p.Unlock()
	retry := time.Duration(0)
	defer func() {
		p.Lock()
		defer p.Unlock()
		p.calls++
		p.last = status
		p.elapsed += time.Since(start).Milliseconds()
		if status != 200 && status != 404 {
			p.failures++
		}
		if status == 403 {
			retry = time.Hour
		}
		if next := time.Now().Add(retry); next.After(p.next) {
			p.next = next
		}
	}()
	req, err := http.NewRequestWithContext(ctx, "GET", target, nil)
	if err != nil {
		return nil, 502
	}
	req.Header.Set("User-Agent", "Chordly/1.2.1 (https://chordly.duckdns.org/)")
	req.Header.Set("Accept", "application/json")
	res, err := client.Do(req)
	if err != nil {
		if ctx.Err() != nil {
			return nil, 504
		}
		return nil, 502
	}
	defer res.Body.Close()
	if res.StatusCode == 429 {
		retry = time.Minute
		h := res.Header.Get("Retry-After")
		if n, e := strconv.Atoi(h); e == nil && n > 0 {
			retry = time.Duration(min(n, 86400)) * time.Second
		} else if t, e := http.ParseTime(h); e == nil {
			retry = max(retry, time.Until(t))
		}
	}
	if res.StatusCode != 200 {
		return nil, res.StatusCode
	}
	b, e := io.ReadAll(io.LimitReader(res.Body, 262145))
	if e != nil || len(b) > 262144 {
		return nil, 502
	}
	return b, 200
}

var labelCredit = regexp.MustCompile(`(?i)\s+(?:x|&|feat\.?|ft\.?)\s+|,\s+`)
var featured = regexp.MustCompile(`(?i)\s*[(\[]feat(?:uring)?\.? [^])]+[)\]]\s*$`)

// A label upload often credits the actual artist before the song title.
// Only trust that structure on an identified label channel.
func recording(q query) query {
	label := strings.ToLower(strings.ReplaceAll(q.Artist, " ", ""))
	if label == "ncs" || label == "nocopyrightsounds" {
		credit, name, ok := strings.Cut(q.Title, " - ")
		if ok && !strings.EqualFold(credit, "NCS") && !strings.EqualFold(credit, "NoCopyrightSounds") {
			name, _, _ = strings.Cut(name, " | ")
			name, _, _ = strings.Cut(name, " [NCS")
			q.Title = strings.TrimSpace(name)
			q.Artist = strings.TrimSpace(labelCredit.Split(credit, 2)[0])
		}
	}
	q.Title = featured.ReplaceAllString(q.Title, "")
	return q
}
func library(ctx context.Context, q query) (track, int) {
	q = recording(q)
	params := url.Values{"track_name": {q.Title}, "artist_name": {q.Artist}, "duration": {strconv.Itoa(q.Duration)}}
	b, status := lrState.get(ctx, lrclibURL+"?"+params.Encode())
	if status != 200 {
		return track{}, status
	}
	var d struct {
		TrackName, ArtistName, PlainLyrics, SyncedLyrics, Lyricsfile string
		Duration                                                     float64
		HasWordSync, Instrumental                                    bool
	}
	if json.Unmarshal(b, &d) != nil {
		return track{}, 502
	}
	if d.Instrumental || d.Duration <= 0 || math.Abs(d.Duration-float64(q.Duration)) > 2 || !strings.EqualFold(d.TrackName, q.Title) || !strings.EqualFold(d.ArtistName, q.Artist) {
		return track{}, 404
	}
	t := track{Duration: q.Duration, Plain: d.PlainLyrics, Synced: d.SyncedLyrics}
	if d.HasWordSync {
		t.Lines = timedLines(d.Lyricsfile, q.Duration)
	}
	if t.quality() == 0 {
		return track{}, 404
	}
	return t, 200
}

func resolve(q query, x *result) {
	ctx, cancel := context.WithTimeout(context.Background(), 4900*time.Millisecond)
	defer cancel()
	first, stop := context.WithTimeout(ctx, 4*time.Second)
	best, status := library(first, q)
	stop()
	source := "LRCLIB"
	if best.quality() < 3 {
		b, s := legacyState.get(ctx, upstream+q.Video)
		var d struct {
			Success bool
			Data    []track
		}
		if s == 200 {
			if json.Unmarshal(b, &d) != nil {
				s = 502
			} else {
				s = 404
				if d.Success {
					for _, t := range d.Data {
						t.Lines = nil
						if math.Abs(float64(t.Duration)-float64(q.Duration)) <= 3 && t.quality() > best.quality() {
							best = t
							source = "video ID provider"
						}
					}
				}
			}
		}
		if status == 404 && s != 404 && s != 403 && s != 503 {
			status = s
		}
	}
	rank := best.quality()
	if rank == 0 {
		x.status = 502
		if status == 404 {
			x.status = 404
		}
		return
	}
	x.kind = []string{"", "PLAIN", "LINE", "WORD"}[rank]
	x.body, _ = json.Marshal(map[string]any{"success": true, "source": source, "syncType": x.kind, "data": []track{best}})
	if len(x.body) > 262144 {
		x.status = 502
		x.body = nil
		return
	}
	x.status = 200
}

var counters = struct {
	sync.Mutex
	data map[string]int64
}{data: map[string]int64{}}

func count(key string) { counters.Lock(); counters.data[key]++; counters.Unlock() }
func counts() map[string]int64 {
	counters.Lock()
	defer counters.Unlock()
	out := map[string]int64{}
	for k, v := range counters.data {
		out[k] = v
	}
	return out
}
func httpGroup(path string, code int) string {
	for _, s := range []string{"lyrics", "models", "history", "presence", "parties", "admin", "invite", "stats", "android"} {
		if strings.Contains(path, "/"+s) {
			return fmt.Sprintf("%s HTTP %d", s, code)
		}
	}
	return fmt.Sprintf("Other HTTP %d", code)
}

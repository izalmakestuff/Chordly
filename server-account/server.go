package main

import (
	"chordly.local/server/codes"
	"chordly.local/server/config"
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"embed"
	"encoding/hex"
	qrcode "github.com/skip2/go-qrcode"
	"html/template"
	"log"
	"net"
	"net/http"
	"net/url"
	"os"
	"os/signal"
	"regexp"
	"runtime"
	"strings"
	"sync/atomic"
	"syscall"
	"time"
)

//go:embed web/*
var pages embed.FS
var inviteTemplate = template.Must(template.ParseFS(pages, "web/invite.html"))
var started = time.Now()
var stopping atomic.Bool
var sockets, requests, failures, elapsed, downloads, lookups, hits, driftReports atomic.Int64
var adminHash []byte
var fp = regexp.MustCompile("^(?:[A-F0-9]{2}:){31}[A-F0-9]{2}$")

func validateConfig() {
	if config.Bind == "" {
		config.Bind = "127.0.0.1"
	}
	if !net.ParseIP(config.Bind).IsLoopback() {
		log.Fatal("Bind to loopback behind HTTPS proxy")
	}
	if config.Admin {
		var err error
		adminHash, err = hex.DecodeString(os.Getenv("ADMIN_TOKEN_SHA256"))
		if err != nil || len(adminHash) != 32 {
			log.Fatal("admin token digest required")
		}
	}
	if config.Fingerprint != "" && !fp.MatchString(config.Fingerprint) {
		log.Fatal("invalid certificate fingerprint")
	}
	for _, s := range []string{config.PublicOrigin, config.Download, config.ModelBase} {
		if s == "" {
			continue
		}
		u, e := url.Parse(s)
		if e != nil || u.Scheme != "https" || u.Hostname() == "" || u.User != nil || u.RawQuery != "" || u.Fragment != "" {
			log.Fatal("expected HTTPS URL without credentials or query")
		}
	}
	if config.RequestsPerMinute < 1 || config.MaxSockets < 1 || config.MaxParties < 1 || config.MaxMembers < 1 || config.StateHeartbeatMs < 100 || config.PresenceIntervalSec < 1 || config.PresenceGraceSec < 0 || config.CacheBytes < 0 || config.CacheSeconds < 0 || config.PresenceMaxEntries < 1 || config.RateLimitMaxEntries < 1 || config.PresenceRateLimitMaxIPs < 1 {
		log.Fatal("invalid capacity or interval")
	}
}
func run(s *http.Server) {
	s.MaxHeaderBytes = 16384
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	go func() {
		if err := s.ListenAndServe(); err != http.ErrServerClosed {
			log.Fatal(err)
		}
	}()
	<-ctx.Done()
	stopping.Store(true)
	end, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	for _, code := range hubInst.ActiveCodes() {
		hubInst.DropParty(code)
	}
	if s.Shutdown(end) != nil {
		s.Close()
	}
}

type meter struct {
	http.ResponseWriter
	path string
}

func (m meter) WriteHeader(n int) {
	if n >= 400 {
		failures.Add(1)
		count(httpGroup(m.path, n))
	}
	m.ResponseWriter.WriteHeader(n)
}
func extras(m *http.ServeMux) http.Handler {
	m.HandleFunc("/api/v1/history", historyHandler)
	m.HandleFunc("POST /api/parties/{code}/close", closeRoom)
	m.HandleFunc("GET /invite/{code}/qr.png", qr)
	m.HandleFunc("GET /.well-known/assetlinks.json", links)
	m.HandleFunc("GET /api/models", models)
	m.HandleFunc("GET /api/models/manifest", models)
	m.HandleFunc("GET /api/models/{id}", models)
	m.HandleFunc("GET /api/models/{id}/download", models)
	m.HandleFunc("GET /api/v2/lyrics", lyrics)
	m.HandleFunc("GET /api/v1/lyrics/{video}", lyrics)
	if config.Admin {
		m.HandleFunc("GET /admin", asset("admin.html", "text/html"))
		m.HandleFunc("GET /admin/metrics", metrics)
	}
	m.HandleFunc("GET /ui.css", asset("ui.css", "text/css"))
	m.HandleFunc("GET /ui.js", asset("ui.js", "text/javascript"))
	slots := make(chan struct{}, 64)
	next := corsMiddleware(m)
	limit := newIPRateLimiter(time.Minute, config.RequestsPerMinute, 2048)

	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Cache-Control", "no-store")
		h.Set("Referrer-Policy", "no-referrer")
		h.Set("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
		path := r.URL.Path
		if !strings.HasPrefix(path, "/ws/") {
			w = meter{w, path}
		}
		if stopping.Load() {
			jsonError(w, 503, "shutdown", "Restarting")
			return
		}
		if path != "/api/presence" && !limit.Allow(clientIP(r)) {
			jsonError(w, 429, "rate_limited", "Try later")
			return
		}
		if strings.HasPrefix(path, "/ws/") {
			if sockets.Add(1) > int64(config.MaxSockets) {
				sockets.Add(-1)
				jsonError(w, 503, "capacity", "Busy")
				return
			}
			defer sockets.Add(-1)
			next.ServeHTTP(w, r)
			return
		}
		select {
		case slots <- struct{}{}:
			defer func() { <-slots }()
		default:
			jsonError(w, 503, "busy", "Try later")
			return
		}
		t := time.Now()
		defer func() { elapsed.Add(time.Since(t).Microseconds()); requests.Add(1) }()

		next.ServeHTTP(w, r)
	})
}
func closeRoom(w http.ResponseWriter, r *http.Request) {
	p := store.Find(codes.Normalise(r.PathValue("code")))
	if p == nil {
		jsonError(w, 404, "no_such_party", "Unknown party")
		return
	}
	p.Lock()
	m, e := p.Authenticate(parseBearerToken(r))
	ok := e == nil && m.IsHost
	p.Unlock()
	if !ok {
		jsonError(w, 403, "host_required", "Host only")
		return
	}
	store.Drop(p.Code)
	hubInst.Broadcast(p.Code, map[string]string{"type": "bye", "reason": "closed"}, "")
	hubInst.DropParty(p.Code)
	jsonResponse(w, 200, map[string]bool{"ok": true})
}
func asset(name, kind string) http.HandlerFunc {
	b, err := pages.ReadFile("web/" + name)
	if err != nil {
		panic(err)
	}
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", kind+"; charset=utf-8")
		w.Write(b)
	}
}
func links(w http.ResponseWriter, r *http.Request) {
	if config.Fingerprint == "" {
		jsonResponse(w, 200, []any{})
		return
	}
	jsonResponse(w, 200, []any{map[string]any{"relation": []string{"delegate_permission/common.handle_all_urls"}, "target": map[string]any{"namespace": "android_app", "package_name": "io.github.izalmakestuff.chordly", "sha256_cert_fingerprints": []string{config.Fingerprint}}}})
}
func link(code string) string {
	if config.PublicOrigin != "" {
		return config.PublicOrigin + "/invite/" + code
	}
	return "chordly://party/" + code
}
func qr(w http.ResponseWriter, r *http.Request) {
	c := codes.Normalise(r.PathValue("code"))
	if store.Find(c) == nil {
		http.NotFound(w, r)
		return
	}
	b, e := qrcode.Encode(link(c), qrcode.Medium, 256)
	if e != nil {
		http.Error(w, "QR unavailable", 500)
		return
	}
	w.Header().Set("Content-Type", "image/png")
	w.Write(b)
}
func handleInviteLanding(w http.ResponseWriter, r *http.Request) {
	c := codes.Normalise(r.PathValue("code"))
	download := config.Download
	if download == "" {
		download = "/#download"
	}
	data := map[string]any{"Code": c, "Link": link(c), "Download": download}
	status := 200
	if len(c) != codes.CodeLength {
		status = 400
		data["Error"] = "Invalid invitation"
	} else if p := store.Find(c); p == nil {
		status = 404
		data["Error"] = "Party ended or unavailable"
	} else {
		p.Lock()
		data["Count"] = len(p.Members)
		data["Max"] = p.MaxMembers
		p.Unlock()
		deep := "chordly://party/" + c
		if config.PublicOrigin != "" {
			deep += "?server=" + url.QueryEscape(config.PublicOrigin)
		}
		data["Deep"] = template.URL(deep)
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(status)
	inviteTemplate.Execute(w, data)
}

var auth = newIPRateLimiter(time.Minute, 10, 512)

func metrics(w http.ResponseWriter, r *http.Request) {
	// Check authorization here too so alternate URL spellings cannot skip it.
	token := parseBearerToken(r)
	d := sha256.Sum256([]byte(token))
	if len(token) < 32 || subtle.ConstantTimeCompare(d[:], adminHash) != 1 {
		if !auth.Allow(clientIP(r)) {
			jsonError(w, 429, "rate_limited", "Try later")
			return
		}
		jsonError(w, 401, "unauthorized", "Administrator token required")
		return
	}
	var mem runtime.MemStats
	runtime.ReadMemStats(&mem)
	var u syscall.Rusage
	syscall.Getrusage(syscall.RUSAGE_SELF, &u)
	n := requests.Load()
	l := lookups.Load()
	jsonResponse(w, 200, map[string]any{"version": "1.3.4",
		"counters": counts(), "providers": map[string]any{"LRCLIB": lrState.snapshot(), "video ID provider": legacyState.snapshot()},
		"modelsConfigured": config.Models && modelURL(manifest[0]) != "", "lyricsEnabled": config.Lyrics, "presenceEnabled": config.PresenceEnabled,
		"historyEnabled": vault != nil, "historySaves": historySaves.Load(), "historyReads": historyReads.Load(), "historyDeletes": historyDeletes.Load(), "uptimeSec": int(time.Since(started).Seconds()), "android": presenceTracker.Counts().Android, "parties": store.Len(), "members": store.MemberCount(), "sockets": sockets.Load(), "heapMiB": float64(mem.Alloc) / 1048576, "cpuSec": float64(u.Utime.Nano()+u.Stime.Nano()) / 1e9, "requests": n, "errors": failures.Load(), "meanMs": float64(elapsed.Load()) / float64(max(1, n)) / 1000, "redirects": downloads.Load(), "lyrics": l, "hitPercent": 100 * float64(hits.Load()) / float64(max(1, l)), "driftReports": driftReports.Load(), "goroutines": runtime.NumGoroutine()})
}

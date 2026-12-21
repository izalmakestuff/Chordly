package main

import (
	"chordly.local/server/config"
	"crypto/sha256"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func TestServices(t *testing.T) {
	prev, admin, base, authKey := config.Models, config.Admin, config.ModelBase, adminHash
	defer func() { config.Models, config.Admin, config.ModelBase, adminHash = prev, admin, base, authKey }()
	config.Models = true
	config.Admin = true
	config.ModelBase = ""
	token := strings.Repeat("test", 12)
	sum := sha256.Sum256([]byte(token))
	adminHash = sum[:]
	h := routes()
	call := func(method, path, body, key string, status int) *httptest.ResponseRecorder {
		r := httptest.NewRequest(method, path, strings.NewReader(body))
		w := httptest.NewRecorder()
		if key != "" {
			r.Header.Set("Authorization", "Bearer "+key)
		}
		h.ServeHTTP(w, r)
		if w.Code != status {
			t.Fatalf("%s: %d %s", path, w.Code, w.Body.String())
		}
		return w
	}
	call("GET", "/admin/metrics", "", "", 401)
	call("GET", "/admin/metrics", "", token, 200)
	call("GET", "/api/models/beat/download", "", "", 503)
	call("GET", "/api/models/absent", "", "", 404)
	config.ModelBase = "https://assets.example.org"
	for _, m := range manifest {
		r := call("GET", "/api/models/"+m.ID+"/download", "", "", 307)
		if r.Header().Get("Location") != config.ModelBase+"/v1/"+m.Filename {
			t.Fatal("redirect")
		}
	}
	createLimiter = newIPRateLimiter(time.Minute, 5, 10)
	r := call("POST", "/api/parties", `{"userId":"one","deviceId":"test","displayName":"Alex"}`, "", 201)
	var m struct{ Code, Token string }
	if json.Unmarshal(r.Body.Bytes(), &m) != nil || m.Code == "" {
		t.Fatal("create")
	}
	path := "/api/parties/" + m.Code
	call("GET", path+"/preview", "", "", 200)
	if !strings.HasPrefix(call("GET", "/invite/"+m.Code+"/qr.png", "", "", 200).Body.String(), "\x89PNG") {
		t.Fatal("qr")
	}
	call("POST", path+"/close", "", "", 403)
	call("POST", path+"/close", "", m.Token, 200)
	call("GET", path+"/preview", "", "", 404)
}
func TestGateway(t *testing.T) {
	old, u, g := config.Lyrics, upstream, cache
	defer func() { config.Lyrics, upstream, cache = old, u, g }()
	var n atomic.Int32
	mock := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		n.Add(1)
		time.Sleep(10 * time.Millisecond)
		if strings.Contains(r.URL.Path, "miss") {
			w.WriteHeader(404)
			return
		}
		if strings.Contains(r.URL.Path, "fail") {
			w.WriteHeader(500)
			return
		}
		w.Write([]byte(`{"success":true,"data":[{"duration":60,"syncedLyrics":"[00:03.00]Example"}]}`))
	}))
	defer mock.Close()
	upstream = mock.URL + "/"
	cache = newGateway()
	h := routes()
	check := func(id string, status int) {
		r := httptest.NewRequest("GET", "/api/v1/lyrics/"+id, nil)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != status {
			t.Errorf("%s: %d", id, w.Code)
		}
	}
	config.Lyrics = false
	check("example0001", 503)
	config.Lyrics = true
	check("x", 400)
	var wg sync.WaitGroup
	for range 12 {
		wg.Go(func() { check("example0001", 200) })
	}
	wg.Wait()
	check("example0001", 200)
	if n.Load() != 1 {
		t.Fatal("cache or coalescing")
	}
	check("missing0001", 404)
	for _, id := range []string{"failure0001", "failure0002", "failure0003"} {
		check(id, 502)
	}
	check("example0002", 503)
}

package main

import (
	"bytes"
	"encoding/base64"
	bolt "go.etcd.io/bbolt"
	"net/http/httptest"
	"testing"
	"time"
)

func TestHistory(t *testing.T) {
	path := t.TempDir() + "/h.db"
	open := func() {
		var err error
		vault, err = bolt.Open(path, 0600, nil)
		if err != nil {
			t.Fatal(err)
		}
	}
	defer func() {
		if vault != nil {
			vault.Close()
			vault = nil
		}
	}()
	data := bytes.Repeat([]byte{1}, 128)
	call := func(method string, k byte, p []byte, want int) {
		t.Helper()
		r := httptest.NewRequest(method, "/api/v1/history", bytes.NewReader(p))
		if k > 0 {
			r.Header.Set("Authorization", "Bearer "+base64.RawURLEncoding.EncodeToString(bytes.Repeat([]byte{k}, 32)))
		}
		w := httptest.NewRecorder()
		historyHandler(w, r)
		if w.Code != want || (want == 200 && !bytes.Equal(data, w.Body.Bytes())) {
			t.Fatalf("%s %d want %d", method, w.Code, want)
		}
	}
	call("GET", 1, nil, 503)
	open()
	call("GET", 0, nil, 401)
	call("PUT", 1, bytes.Repeat([]byte{1}, 32769), 400)
	call("POST", 1, nil, 405)
	call("PUT", 1, data, 204)
	vault.Close()
	open()
	call("GET", 2, nil, 404)
	call("GET", 1, nil, 200)
	call("DELETE", 1, nil, 204)
	call("GET", 1, nil, 404)
}

func TestNewHistoryLimit(t *testing.T) {
	oldNew, oldWrites := newBackups, backupWrites
	newBackups = newIPRateLimiter(time.Hour, 1, 32)
	backupWrites = newIPRateLimiter(time.Minute, 12, 32)
	db, err := bolt.Open(t.TempDir()+"/test.db", 0600, nil)
	if err != nil {
		t.Fatal(err)
	}
	vault = db
	defer func() { db.Close(); vault = nil; newBackups = oldNew; backupWrites = oldWrites }()
	for i, k := range []byte{1, 2, 1} {
		r := httptest.NewRequest("PUT", "/api/v1/history", bytes.NewReader(bytes.Repeat([]byte{1}, 55)))
		r.Header.Set("Authorization", "Bearer "+base64.RawURLEncoding.EncodeToString(bytes.Repeat([]byte{k}, 32)))
		w := httptest.NewRecorder()
		historyHandler(w, r)
		if w.Code != []int{204, 429, 204}[i] {
			t.Fatal(w.Code)
		}
	}
}

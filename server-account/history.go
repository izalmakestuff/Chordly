package main

import (
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"io"
	"net/http"
	"os"
	"strings"
	"sync/atomic"
	"time"

	bolt "go.etcd.io/bbolt"
)

// Chordly only stores opaque AES-GCM envelopes. A separate, independent
// random access key selects the row. No Google identifiers enter the API.
var vault *bolt.DB
var historySaves, historyReads, historyDeletes atomic.Int64
var histories = []byte("history-v1")
var fullHistory = errors.New("history capacity reached")
var newBackups = newIPRateLimiter(time.Hour, 8, 4096)
var backupWrites = newIPRateLimiter(time.Minute, 12, 4096)
var limitedHistory = errors.New("backup rate limit")

func initVault() (err error) {
	if os.Getenv("CHORDLY_HISTORY") != "1" {
		return nil
	}
	path := os.Getenv("CHORDLY_HISTORY_PATH")
	if path == "" {
		path = "/var/lib/chordly/history.db"
	}
	vault, err = bolt.Open(path, 0600, &bolt.Options{Timeout: time.Second})
	return err
}

func historyHandler(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	if vault == nil {
		w.WriteHeader(503)
		return
	}
	raw, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
	key, err := base64.RawURLEncoding.Strict().DecodeString(raw)
	if !ok || len(raw) != 43 || err != nil || len(key) != 32 {
		w.WriteHeader(401)
		return
	}
	id := sha256.Sum256(key)
	var out []byte
	switch r.Method {
	case "GET":
		err = vault.View(func(tx *bolt.Tx) error {
			b := tx.Bucket(histories)
			if b != nil {
				out = append(out, b.Get(id[:])...)
			}
			return nil
		})
	case "PUT", "DELETE":
		if !backupWrites.Allow(clientIP(r)) {
			w.WriteHeader(429)
			return
		}
		var data []byte
		if r.Method == "PUT" {
			data, err = io.ReadAll(http.MaxBytesReader(w, r.Body, 32768))
			if err != nil || len(data) < 30 || data[0] != 1 {
				w.WriteHeader(400)
				return
			}
		}
		err = vault.Update(func(tx *bolt.Tx) error {
			b, e := tx.CreateBucketIfNotExists(histories)
			if e != nil {
				return e
			}
			if r.Method == "DELETE" {
				return b.Delete(id[:])
			}
			if b.Get(id[:]) == nil {
				if !newBackups.Allow(clientIP(r)) {
					return limitedHistory
				}
				if b.Stats().KeyN >= 2048 {
					return fullHistory
				}
			}
			return b.Put(id[:], data)
		})
	default:
		w.Header().Set("Allow", "GET, PUT, DELETE")
		w.WriteHeader(405)
		return
	}
	if errors.Is(err, limitedHistory) {
		w.WriteHeader(429)
		return
	}
	if errors.Is(err, fullHistory) {
		w.WriteHeader(507)
		return
	}
	if err != nil {
		w.WriteHeader(500)
		return
	}
	if r.Method != "GET" {
		if r.Method == "DELETE" {
			historyDeletes.Add(1)
		} else {
			historySaves.Add(1)
		}
		w.WriteHeader(204)
		return
	}
	if len(out) == 0 {
		w.WriteHeader(404)
		return
	}
	w.Header().Set("Content-Type", "application/octet-stream")
	historyReads.Add(1)
	w.Write(out)
}

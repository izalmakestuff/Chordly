package main

import (
	"net/http/httptest"
	"strings"
	"testing"
)

func TestDiscordHandoff(t *testing.T) {
	const state = "state=chordly_12345678-1234-1234-1234-123456789012"
	const good = state + "&code=test%2Bvalue%26encoded&iss=https%3A%2F%2Fdiscord.com&extra=ignored"
	if handoffURL(good) != "https://chordly.duckdns.org/discord/callback#code=test%2Bvalue%26encoded&"+state {
		t.Fatal("unexpected QR destination")
	}
	for _, query := range []string{"", state, good + "&code=b", good + "&error=denied", good + "&" + state, good + "&iss=other", state + "&code=x&iss=other", "state=x&code=y", state + "&code=" + strings.Repeat("a", 513)} {
		if handoffURL(query) != "" {
			t.Fatal("invalid reply produced a QR")
		}
	}
	handler := routes()
	for _, query := range []string{"", good, state + "&error=denied"} {
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, httptest.NewRequest("GET", "/discord/callback?"+query, nil))
		if w.Code != 200 || w.Header().Get("Cache-Control") != "no-store" || w.Header().Get("Referrer-Policy") != "no-referrer" ||
			strings.Contains(w.Body.String(), `id="handoff"`) != (query == good) || strings.Contains(w.Body.String(), "test%2Bvalue") {
			t.Fatal("unexpected callback page")
		}
	}
}

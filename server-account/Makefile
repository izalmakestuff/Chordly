export GOFLAGS=-mod=vendor -buildvcs=false
export GOPROXY=off
export GOTOOLCHAIN=local
.PHONY: test race build benchmark
test:
	go vet ./...
	go test ./...
race:
	go test -race ./...
build:
	mkdir -p dist
	CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -ldflags="-s -w" -o dist/chordly-linux-amd64 .
	CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags="-s -w" -o dist/chordly-linux-arm64 .
	cd dist && sha256sum chordly-linux-* > SHA256SUMS
benchmark: build
	python3 tools/loopback.py dist/chordly-linux-amd64

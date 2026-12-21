#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
[[ $EUID == 0 ]] || { echo "Run with sudo bash"; exit 1; }
[[ $(uname -m) == x86_64 ]] || exit 1
unit=/etc/systemd/system/chordly.service
envfile=/etc/chordly/server.env
app=/opt/chordly/chordly
origin=https://chordly.duckdns.org
systemctl is-active --quiet chordly
[[ $(systemctl show -p FragmentPath --value chordly) == "$unit" ]]
[[ -z $(systemctl show -p DropInPaths --value chordly) ]] || { echo "Custom service overrides detected. Review manually."; exit 1; }
grep -Fxq "ExecStart=$app" "$unit"
grep -Fxq "EnvironmentFile=$envfile" "$unit"
grep -Fxq 'DynamicUser=yes' "$unit"
[[ -f $app && -f $envfile && ! -L $envfile && ! -L $app && ! -L $unit ]]
curl -fsS --max-time 5 http://127.0.0.1:8787/healthz >/dev/null
work=$(mktemp -d /opt/chordly/.upgrade.XXXXXX)
trap 'rm -rf -- "$work"' EXIT
if grep -qx '__PAYLOAD__' "$0"; then
  sed '1,/^__PAYLOAD__$/d' "$0" | base64 -d | gzip -dc > "$work/new"
else
  cp "$(dirname "$0")/../dist/chordly-linux-amd64" "$work/new"
fi
echo "5ccafc8d3fe5051a813fbc369ad31f99b676bd0a64c0b70b773d97f1da7a5d74  $work/new" | sha256sum -c -
chmod 755 "$work/new"
backup=$(mktemp -d /root/chordly-before-1.3.4.XXXXXX)
cp -p "$app" "$envfile" "$unit" "$backup/"
echo "Private backup saved in $backup"
rollback(){
  trap - ERR INT TERM
  echo "Upgrade interrupted. Restoring original service."
  systemctl stop chordly || true
  cp -p "$backup/chordly" "$app"
  cp -p "$backup/chordly.service" "$unit"
  cp -p "$backup/server.env" "$envfile"
  systemctl daemon-reload
  systemctl start chordly
  exit 1
}
trap rollback ERR INT TERM
mv -f "$work/new" "$app"
systemctl daemon-reload
systemctl restart chordly
localurl=http://127.0.0.1:8787
curl -fs --retry 6 --retry-connrefused --max-time 5 "$localurl/healthz" >/dev/null || { echo "Service health check failed"; rollback; }
curl -fsS --max-time 5 "$localurl/" > "$work/home"
grep -q 'id="download"' "$work/home"
grep -q 'id="reports"' "$work/home"
grep -Fq "https://forms.gle/92KX3wMaGvuN7hUB9" "$work/home"
test "$(curl -sS --max-time 5 -o /dev/null -w '%{http_code}' "$localurl/api/v1/history")" = 401
for page in privacy terms disclaimer discord/callback discord.js; do
  curl -fsS --max-time 5 "$localurl/$page" > "$work/page"
  test -s "$work/page"
done
grep -q 'href="/download"' "$work/home"
grep -q "fromQR" "$work/page"
trap - ERR INT TERM
echo "Chordly 1.3.4 verified locally. Existing server configuration preserved."
curl -fsS --max-time 10 "$origin/" > "$work/public"
grep -q 'href="/download"' "$work/public"
for page in privacy terms disclaimer discord/callback discord.js; do
  curl -fsS --max-time 10 "$origin/$page" > /dev/null
done
echo "Public website and policy pages verified at $origin"
exit 0

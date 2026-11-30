#!/usr/bin/env bash
# Perbaiki "token ditolak: aud beda: viza-chat".
#
# Sebabnya: kode dompet yang JALAN di VPS masih versi lama, yang hanya
# mempercayai project Firebase my-app-e7f8c. Aplikasi Viza (com.vizachat.app)
# login lewat project viza-chat, jadi setiap permintaan ditolak 401 dan suara
# Agora tidak pernah dapat token.
#
# Skrip ini: unduh index.js terbaru, pastikan daftar project memuat viza-chat,
# jalankan ulang SEMUA layanan viza, lalu buktikan lewat /health.
#
# Pakai: curl -fsSL https://raw.githubusercontent.com/exbottod/viza-chat-android/main/vps/betulkan-sesi-viza.sh -o sesi.sh && sudo bash sesi.sh
set -uo pipefail
DIR=/opt/viza-api
SUMBER=https://raw.githubusercontent.com/exbottod/viza-chat-android/main/wallet/index.js
PORTF=$(cat /var/lib/viza-port 2>/dev/null || echo 8092)

[ "$(id -u)" = 0 ] || { echo "Jalankan sebagai root (sudo)"; exit 1; }
[ -f "$DIR/index.js" ] || { echo "$DIR/index.js tidak ada, dompet Viza belum terpasang"; exit 1; }

echo "== 1/5 Cadangkan dan unduh kode terbaru =="
cp "$DIR/index.js" "$DIR/index.js.bak-$(date +%Y%m%d-%H%M%S)"
BARU="$DIR/.index-baru-$$.mjs"
curl -fsSL "$SUMBER?v=$(date +%s)" -o "$BARU" || { echo "unduh gagal"; rm -f "$BARU"; exit 1; }
node --check "$BARU" || { echo "kode baru tidak sah, dibatalkan"; rm -f "$BARU"; exit 1; }

echo "== 2/5 Pastikan daftar project memuat viza-chat =="
# Yang penting: viza-chat dipercaya. Bisa lewat PROJ utama atau daftar project lain.
if ! grep -qE 'PROJ = "viza-chat"|PROJ_LAIN = \["viza-chat"\]' "$BARU"; then
  echo "kode unduhan tidak mempercayai viza-chat, dibatalkan"; rm -f "$BARU"; exit 1
fi
mv "$BARU" "$DIR/index.js"
grep -n 'const PROJ' "$DIR/index.js" | head -3

echo "== 3/5 Cari semua layanan viza dan jalankan ulang =="
mapfile -t UNIT < <(systemctl list-units --type=service --all --no-legend --plain 2>/dev/null | awk '{print $1}' | grep -i viza || true)
if [ "${#UNIT[@]}" -eq 0 ]; then
  echo "tidak ada unit systemd bernama viza; mencoba viza-dompet saja"
  UNIT=(viza-dompet)
fi
for u in "${UNIT[@]}"; do
  systemctl restart "$u" && echo "restart $u"
done

echo "== 4/5 Tunggu server siap =="
for i in $(seq 1 25); do
  sleep 1
  curl -s --max-time 3 "http://127.0.0.1:$PORTF/health" | grep -q '"ok":1' && break
done
echo -n "health lokal: "; curl -s --max-time 6 "http://127.0.0.1:$PORTF/health"; echo

echo "== 5/5 Periksa hasil =="
H=$(curl -s --max-time 6 "http://127.0.0.1:$PORTF/health")
echo "App ID Agora aktif (6 karakter awal): $(echo "$H" | sed -n 's/.*"agoraId6":"\([^"]*\)".*/\1/p')"
if echo "$H" | grep -q '"viza-chat"'; then
  echo "OK: server sekarang mempercayai project viza-chat. Suara seharusnya sudah bisa dapat token."
else
  echo "MASIH SALAH: viza-chat belum dipercaya."
  echo "Proses yang memegang port $PORTF:"
  ss -ltnp 2>/dev/null | grep ":$PORTF" || true
  echo "Berkas yang dijalankan:"
  for p in $(pgrep -f "viza-api|viza-dompet" || true); do
    echo "  pid $p: $(tr '\0' ' ' < /proc/$p/cmdline)"
  done
  echo "Isi PROJ di berkas yang dijalankan:"
  for f in /opt/viza-api/index.js /opt/viza-api/server.js; do
    [ -f "$f" ] && echo "  $f: $(grep -n 'PROJ_LAIN' "$f" | head -1)"
  done
  echo "Kalau prosesnya memakai berkas lain, jalankan ulang skrip ini setelah memperbaiki path layanan."
fi

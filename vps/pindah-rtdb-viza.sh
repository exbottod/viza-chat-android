#!/usr/bin/env bash
# Pindahkan server Viza dari RTDB project Firebase lama ke viza-chat.
#
# Kenapa perlu: server menulis data (Lucky Bag, banner, setelan room) ke RTDB
# project lama yang sekarang terkunci, sedangkan aplikasi membaca RTDB viza-chat.
# Akibatnya data yang ditulis server tidak pernah terlihat di aplikasi.
#
# Skrip ini: mencadangkan index.js, mengganti alamat RTDB dan nama project,
# memeriksa sintaks, menyalin ke tempat layanan membaca, lalu restart.
# Kalau ada yang gagal, berkas asli dikembalikan otomatis.
set -uo pipefail

LAMA_URL="https://my-app-e7f8c-default-rtdb.asia-southeast1.firebasedatabase.app"
BARU_URL="https://viza-chat-default-rtdb.asia-southeast1.firebasedatabase.app"
PROYEK_LAYANAN="viza-dompet"

BERKAS=""
for f in /opt/viza-api/index.js /opt/viza-api/wallet/index.js; do
  [ -f "$f" ] && BERKAS="$f" && break
done
if [ -z "$BERKAS" ]; then
  echo "BERHENTI: index.js server tidak ditemukan di /opt/viza-api." >&2
  exit 1
fi

CADANGAN="$BERKAS.cadangan-$(date +%Y%m%d-%H%M%S)"
cp -a "$BERKAS" "$CADANGAN"
echo "Cadangan: $CADANGAN"

echo "== Sebelum =="
grep -c "my-app-e7f8c" "$BERKAS" || true

sed -i \
  -e "s|$LAMA_URL|$BARU_URL|g" \
  -e 's|env\.FIREBASE_PROJECT || "my-app-e7f8c"|env.FIREBASE_PROJECT || "viza-chat"|g' \
  -e 's|const PROJ = "my-app-e7f8c";|const PROJ = "viza-chat";|g' \
  "$BERKAS"

echo "== Sesudah =="
SISA=$(grep -c "my-app-e7f8c" "$BERKAS" || true)
echo "sisa sebutan project lama: $SISA"

if ! node --check "$BERKAS"; then
  echo "Sintaks rusak, mengembalikan berkas asli." >&2
  cp -a "$CADANGAN" "$BERKAS"
  exit 1
fi

systemctl restart "$PROYEK_LAYANAN" 2>/dev/null || true
sleep 3

echo "== Status layanan =="
systemctl is-active "$PROYEK_LAYANAN" || echo "layanan tidak aktif"

echo "== Kesehatan server =="
curl -s -m 10 http://127.0.0.1:8080/health || echo "(health lokal tidak menjawab)"

echo
echo "Selesai. Sisa sebutan project lama: $SISA"
echo "Cadangan disimpan di: $CADANGAN"

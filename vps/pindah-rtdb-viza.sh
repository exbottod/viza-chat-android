#!/usr/bin/env bash
# Pindahkan server Viza dari RTDB project Firebase lama ke viza-chat.
#
# Kenapa perlu: server menulis data (Lucky Bag, banner, setelan room) ke RTDB
# project lama yang sekarang terkunci, sedangkan aplikasi membaca RTDB viza-chat.
# Akibatnya data yang ditulis server tidak pernah terlihat di aplikasi.
#
# Skrip ini mencadangkan index.js, mengganti alamat RTDB dan nama project,
# memeriksa sintaks, lalu restart. Kalau penggantian teks gagal, berkas
# diperbaiki diunduh dari repo (sudah benar) sebagai cadangan terakhir.
# Bila sintaks rusak, berkas asli dikembalikan otomatis.
set -uo pipefail

LAMA="my-app-e7f8c"
BARU_URL="https://viza-chat-default-rtdb.asia-southeast1.firebasedatabase.app"
LAYANAN="viza-dompet"
SUMBER_BERSIH="https://raw.githubusercontent.com/exbottod/viza-chat-android/main/wallet/index.js"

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
echo "Berkas  : $BERKAS"
echo "Cadangan: $CADANGAN"
echo -n "Sebutan project lama sebelum: "; grep -c "$LAMA" "$BERKAS" || true

# Pemisah '@' dipakai supaya aman terhadap '||', '//' dan ':' di dalam pola.
sed -i \
  -e "s@https://${LAMA}-default-rtdb.asia-southeast1.firebasedatabase.app@${BARU_URL}@g" \
  -e "s@env\.FIREBASE_PROJECT || \"${LAMA}\"@env.FIREBASE_PROJECT || \"viza-chat\"@g" \
  -e "s@const PROJ = \"${LAMA}\";@const PROJ = \"viza-chat\";@g" \
  -e "s@APK resmi Viza memakai project ${LAMA}\.@APK resmi Viza memakai project viza-chat.@g" \
  "$BERKAS" || echo "Peringatan: sebagian penggantian teks gagal."

SISA=$(grep -c "$LAMA" "$BERKAS" || true)
echo "Sebutan project lama sesudah: $SISA"

# Cadangan terakhir: unduh berkas yang sudah bersih dari repo.
if [ "$SISA" != "0" ]; then
  echo "Masih ada sisa, mengunduh berkas bersih dari repo..."
  if curl -fsSL "$SUMBER_BERSIH" -o /tmp/index-bersih.js && node --check /tmp/index-bersih.js; then
    cp -a /tmp/index-bersih.js "$BERKAS"
    SISA=$(grep -c "$LAMA" "$BERKAS" || true)
    echo "Berkas bersih dipasang. Sisa sekarang: $SISA"
  else
    echo "Gagal mengunduh berkas bersih; memakai hasil penggantian teks."
  fi
fi

if ! node --check "$BERKAS"; then
  echo "Sintaks rusak, mengembalikan berkas asli." >&2
  cp -a "$CADANGAN" "$BERKAS"
  exit 1
fi

systemctl restart "$LAYANAN" 2>/dev/null || true

PORT=""
for p in 8092 8080 3000 8000; do
  if curl -s --max-time 3 "http://127.0.0.1:$p/health" | grep -q '"ok":1'; then PORT="$p"; break; fi
done

if [ -z "$PORT" ]; then
  echo "Layanan: $(systemctl is-active "$LAYANAN" 2>/dev/null || echo tidak aktif)"
  echo "PERHATIAN: health lokal tidak menjawab di port 8092/8080/3000/8000."
  echo "Periksa: systemctl status $LAYANAN"
else
  echo "Layanan aktif, health port $PORT:"
  curl -s --max-time 6 "http://127.0.0.1:$PORT/health" | head -c 300; echo
fi

echo
echo "Selesai. Sisa sebutan project lama: $SISA"
echo "Cadangan: $CADANGAN"

#!/usr/bin/env bash
# Pasang (deploy) panel developer Viza ke Firebase Hosting tanpa service account key.
#
# Pembuatan service account key diblokir kebijakan organisasi Google, jadi skrip ini
# memakai token login Firebase (firebase login:ci), bukan kunci layanan.
#
# Ambil token sekali di VPS:
#   npx -y firebase-tools login:ci --no-localhost
# Buka tautan yang muncul di HP, login sebagai pemilik project viza-chat, tempel kode
# balik ke terminal. Baris terakhir yang tercetak adalah tokennya.
#
# Lalu jalankan:
#   sudo FIREBASE_TOKEN='token-tadi' bash pasang-panel.sh
set -uo pipefail

TOKEN="${FIREBASE_TOKEN:-}"
PROYEK="${PROYEK:-viza-chat}"
REPO="${REPO:-exbottod/viza-chat-android}"
CABANG="${CABANG:-main}"
KERJA="$(mktemp -d /tmp/viza-panel-XXXXXX)"

if [ -z "$TOKEN" ]; then
  echo "FIREBASE_TOKEN belum diisi."
  echo "Jalankan dulu: npx -y firebase-tools login:ci --no-localhost"
  echo "Lalu: sudo FIREBASE_TOKEN='token' bash $0"
  exit 1
fi

echo "== 1/3 Unduh panel terbaru dari GitHub =="
curl -fsSL "https://codeload.github.com/$REPO/tar.gz/refs/heads/$CABANG" -o "$KERJA/repo.tar.gz" \
  || { echo "gagal mengunduh repo"; exit 1; }
tar -xzf "$KERJA/repo.tar.gz" -C "$KERJA" || { echo "gagal membuka arsip"; exit 1; }
AKAR="$(find "$KERJA" -maxdepth 1 -type d -name 'viza-chat-android-*' | head -1)"
[ -n "$AKAR" ] || { echo "isi repo tidak dikenal"; exit 1; }
[ -f "$AKAR/firebase.json" ] || { echo "firebase.json tidak ada di repo"; exit 1; }
[ -f "$AKAR/docs/panel/admin/index.html" ] || { echo "panel belum dibangun di repo"; exit 1; }
echo "panel: $(grep -o 'assets/index-[A-Za-z0-9_-]*\.js' "$AKAR/docs/panel/admin/index.html" | head -1)"

echo "== 2/3 Siapkan alat deploy =="
cd "$AKAR" || exit 1
command -v npx >/dev/null 2>&1 || { echo "npx/node tidak ada di VPS ini"; exit 1; }

echo "== 3/3 Deploy ke Firebase Hosting ($PROYEK) =="
npx -y firebase-tools@latest deploy --only hosting --project "$PROYEK" --token "$TOKEN" --non-interactive
HASIL=$?
find "$KERJA" -mindepth 1 -delete >/dev/null 2>&1
rmdir "$KERJA" >/dev/null 2>&1
if [ $HASIL -ne 0 ]; then
  echo "Deploy gagal (kode $HASIL). Periksa pesan di atas."
  exit $HASIL
fi
echo "Selesai. Buka https://$PROYEK.web.app/admin/ lalu segarkan halaman."

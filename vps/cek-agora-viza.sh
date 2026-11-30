#!/usr/bin/env bash
# Ringkas khusus suara room: kesiapan Agora di server + sebab terakhir suara
# gagal tersambung. Pendek supaya muat di layar HP.
set -u
DB=/opt/viza-api/data/viza.db

echo "== kesiapan server =="
# Port lokal bisa berbeda (Caddy bisa meneruskan ke port lain), jadi kalau
# localhost tidak menjawab, cek lewat alamat publik supaya hasilnya tetap ada.
# Utamakan port yang benar-benar dipakai layanan (/var/lib/viza-port), lalu
# alamat publik. Port lain hanya cadangan: di VPS ini ada layanan viza lama yang
# masih hidup di port lain, dan kalau itu yang terbaca hasilnya menyesatkan.
PORTV=$(cat /var/lib/viza-port 2>/dev/null || echo 8092)
H=$(curl -s -m 5 "http://127.0.0.1:$PORTV/health")
[ -z "$H" ] && H=$(curl -s -m 8 https://viza.43-156-99-4.sslip.io/health)
if [ -z "$H" ]; then
  for P in 8080 3000 3001 8787 5000; do
    H=$(curl -s -m 5 "http://127.0.0.1:$P/health")
    [ -n "$H" ] && { echo "(catatan: jawaban dari port $P, bukan port layanan $PORTV)"; break; }
  done
fi
echo "$H" | tr ',' '\n' | grep -E '"v"|"agora"|"proj"|"agoraId6"' | head -5
[ -z "$H" ] && echo "server tidak menjawab di 8080 maupun alamat publik"

echo
echo "== sebab suara gagal (laporan HP) =="
node -e '
const { DatabaseSync } = require("node:sqlite");
const db = new DatabaseSync("'"$DB"'", { readOnly: true });
db.exec("pragma busy_timeout=3000");
const r = db.prepare("select aksi, pesan, at from wallet_galat order by at desc limit 8").all();
if (!r.length) console.log("belum ada laporan");
for (const x of r) console.log(new Date(x.at).toISOString().slice(11,19), "|", x.aksi, "|", x.pesan);
' 2>/dev/null

echo
echo "Selesai."

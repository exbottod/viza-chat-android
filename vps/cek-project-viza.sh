#!/usr/bin/env bash
# Cari sisa project Firebase lama (my-app-e7f8c) di VPS.
# Project itu sudah dihapus, jadi kalau masih muncul di konfigurasi server,
# token aplikasi lama akan terus ditolak "aud beda".
set -uo pipefail
DIR=/opt/viza-api
LAMA="my-app-e7f8c"

echo "== 1. Konfigurasi di database (app_cfg) =="
node -e '
const { DatabaseSync } = require("node:sqlite");
const lama = process.argv[1];
try {
  const db = new DatabaseSync("/opt/viza-api/data/viza.db", { readOnly: true });
  const rows = db.prepare("select kunci, nilai from app_cfg").all();
  let n = 0;
  for (const r of rows) {
    const v = String(r.nilai || "");
    if (v.includes(lama)) { console.log("  " + r.kunci + " = " + v.slice(0, 90)); n++; }
  }
  console.log(n ? "  total " + n + " kunci masih menunjuk project lama" : "  bersih, tidak ada yang menunjuk project lama");
  db.close();
} catch (e) { console.log("  (database tidak terbaca: " + e.message + ")"); }
' "$LAMA" 2>/dev/null

echo "== 2. Berkas konfigurasi server =="
grep -rl "$LAMA" "$DIR" --include=*.json --include=*.env --include=*.js --include=*.cjs 2>/dev/null | grep -v "\.bak" | head -10 || echo "  bersih"

echo "== 2b. Service account yang dipakai server =="
if [ -f "$DIR/firebase-sa.json" ]; then
  node -e '
    try {
      const sa = require("/opt/viza-api/firebase-sa.json");
      console.log("  project_id   : " + (sa.project_id || "-"));
      console.log("  client_email : " + String(sa.client_email || "-").replace(/^[^@]+/, "***"));
      console.log(sa.project_id === "viza-chat" ? "  OK: service account project viza-chat" : "  SALAH: service account masih project lama, ganti dengan kunci dari project viza-chat");
    } catch (e) { console.log("  (tidak terbaca: " + e.message + ")"); }
  '
else
  echo "  tidak ada $DIR/firebase-sa.json (server memakai env FIREBASE_SA_JSON)"
fi

echo "== 3. Galat token project lama (30 terakhir) =="
node -e '
const { DatabaseSync } = require("node:sqlite");
const lama = process.argv[1];
try {
  const db = new DatabaseSync("/opt/viza-api/data/viza.db", { readOnly: true });
  const rows = db.prepare("select uid, aksi, pesan, at from wallet_galat where pesan like ? order by at desc limit 30").all("%" + lama + "%");
  const jam = (t) => new Date(Number(t)).toLocaleString("id-ID", { timeZone: "Asia/Jakarta" });
  if (!rows.length) console.log("  tidak ada");
  for (const r of rows) console.log("  " + jam(r.at) + " | " + r.aksi + " | " + r.pesan.slice(0, 100));
  const total = db.prepare("select count(*) n from wallet_galat").get().n;
  console.log("  total galat tercatat: " + total);
  db.close();
} catch (e) { console.log("  (database tidak terbaca: " + e.message + ")"); }
' "$LAMA" 2>/dev/null

echo "== 4. Project yang dipercaya server sekarang =="
H=$(curl -s --max-time 10 http://127.0.0.1:8080/health || true)
[ -z "$H" ] && H=$(curl -s --max-time 10 https://viza.43-156-99-4.sslip.io/health || true)
echo "$H" | head -c 300; echo

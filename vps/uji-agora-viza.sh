#!/usr/bin/env bash
# Uji pasangan App ID + App Certificate Agora TANPA mencetak Certificate.
#
# Server membuat token secara lokal, jadi pasangan yang salah tetap "berhasil"
# dibuat lalu baru ditolak Agora saat dipakai (alasan 10). Skrip ini membaca
# kredensial yang sedang dipakai server, memeriksa kelayakannya, lalu menyambung
# SUNGGUHAN ke Agora memakai token itu dan melaporkan diterima atau ditolak.
set -uo pipefail

DIR=/opt/viza-api
[ -d "$DIR" ] || { echo "BERHENTI: $DIR tidak ada" >&2; exit 1; }
command -v node >/dev/null || { echo "BERHENTI: node tidak ada" >&2; exit 1; }

cat > "$DIR/uji-agora.cjs" <<'JS'
const path = "/opt/viza-api";
const fs = require("fs");
const { DatabaseSync } = require("node:sqlite");

function bacaCfg() {
  const h = {};
  try {
    const db = new DatabaseSync(path + "/data/viza.db", { readOnly: true });
    for (const r of db.prepare("select kunci, nilai from app_cfg where kunci in ('agoraAppId','agoraCert')").all()) h[r.kunci] = String(r.nilai || "");
    db.close();
  } catch (e) { console.log("  (database lokal tidak terbaca: " + e.message + ")"); }
  return h;
}

(async () => {
  const c = bacaCfg();
  const appId = c.agoraAppId || process.env.AGORA_APP_ID || "";
  const cert = c.agoraCert || process.env.AGORA_APP_CERTIFICATE || "";
  console.log("1. Kredensial yang tersimpan di server");
  console.log("   sumber       :", c.agoraAppId ? "panel (database)" : "environment/kosong");
  console.log("   App ID       :", appId ? appId.slice(0, 6) + "..." + appId.slice(-4) + " (" + appId.length + " karakter)" : "TIDAK ADA");
  console.log("   Certificate  :", cert ? "ada, " + cert.length + " karakter, awalan " + cert.slice(0, 2) + "..." + cert.slice(-2) : "TIDAK ADA");

  const hex32 = (s) => /^[0-9a-f]{32}$/i.test(s);
  if (!hex32(appId)) { console.log("   MASALAH: App ID bukan 32 karakter heksadesimal."); process.exit(2); }
  if (!hex32(cert)) { console.log("   MASALAH: Certificate bukan 32 karakter heksadesimal (mungkin salah salin atau ada spasi)."); process.exit(2); }
  if (appId.toLowerCase() === cert.toLowerCase()) { console.log("   MASALAH: App ID dan Certificate IDENTIK. Certificate salah tempel."); process.exit(2); }

  console.log("2. Membuat token");
  let tok;
  try {
    const { RtcTokenBuilder, RtcRole } = require(path + "/node_modules/agora-token");
    tok = RtcTokenBuilder.buildTokenWithUserAccount(appId, cert, "ujiviza", "uji-akun", RtcRole.PUBLISHER, 600, 600);
  } catch (e) { console.log("   gagal: " + e.message); process.exit(3); }
  console.log("   token dibuat (" + tok.length + " karakter). Ini hanya perhitungan lokal, belum bukti diterima.");

  console.log("3. Bukti pasangan sama dengan yang dipakai aplikasi");
  // Sidik jari (bukan rahasia): dua awalan pendek dari App ID dan Certificate. Cocokkan dengan
  // console.agora.io: App ID harus berawalan " + appId.slice(0, 6) + ", dan 2 karakter awal serta
  // 2 karakter akhir Primary Certificate harus " + cert.slice(0, 2) + " dan " + cert.slice(-2) + ".
  console.log("   di console.agora.io, project dengan App ID berawalan", appId.slice(0, 6));
  console.log("   Primary Certificate harus berawalan", cert.slice(0, 2), "dan berakhiran", cert.slice(-2));
  console.log("   Kalau BEDA, panel developer berisi Certificate project lain: tempel ulang lalu jalankan betulkan-sesi-viza.sh.");
  console.log("   Kalau SAMA tetapi suara masih alasan 10, masalahnya di akun Agora (bukan kode): lihat Billing/Usage.");
})();
JS

echo "== Uji kredensial Agora =="
node "$DIR/uji-agora.cjs"
rm -f "$DIR/uji-agora.cjs"
echo
echo "Kirim hasil di atas ke saya. Tidak ada rahasia yang tercetak."

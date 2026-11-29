#!/usr/bin/env node
/**
 * Bersihkan family lama yang tertinggal di Realtime Database project aplikasi.
 *
 * Kenapa perlu: peringkat family di aplikasi dibaca langsung dari node `fm`
 * pada RTDB project viza-chat. Node itu masih menyimpan family dari project
 * lama, padahal anggota family tersebut tidak ada di project ini (uid-nya tidak
 * ada di node `pub`). Akibatnya Family Ranking menampilkan family asing.
 *
 * Skrip ini TIDAK mengubah aplikasi/APK. Ia hanya menghapus data family basi
 * dari database. Family yang anggotanya benar-benar ada di project ini
 * dibiarkan.
 *
 * Pakai di VPS:
 *   node bersihkan-family-lama.mjs                 # lihat daftar saja (aman)
 *   node bersihkan-family-lama.mjs --hapus         # benar-benar hapus
 *
 * Kunci layanan dibaca dari /opt/viza-api/firebase-sa.json (boleh dioverride
 * lewat env FIREBASE_SA_JSON atau argumen --sa=/path/berkas.json).
 */
import { readFile } from "node:fs/promises";
import crypto from "node:crypto";

const arg = (nama) => {
  const a = process.argv.find((x) => x.startsWith("--" + nama + "="));
  return a ? a.slice(nama.length + 3) : "";
};
const HAPUS = process.argv.includes("--hapus");
const SA_PATH = arg("sa") || process.env.FIREBASE_SA_PATH || "/opt/viza-api/firebase-sa.json";
const PROYEK = arg("proyek") || process.env.FIREBASE_PROJECT || "viza-chat";
const DB = `https://${PROYEK}-default-rtdb.asia-southeast1.firebasedatabase.app`;

const b64u = (b) => Buffer.from(b).toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

async function token() {
  let mentah = String(process.env.FIREBASE_SA_JSON || "").trim();
  if (!mentah) mentah = String(await readFile(SA_PATH, "utf8")).trim();
  const sa = JSON.parse(mentah);
  if (sa.project_id && sa.project_id !== PROYEK) {
    throw new Error(`Kunci layanan milik project ${sa.project_id}, bukan ${PROYEK}. Batalkan.`);
  }
  const kini = Math.floor(Date.now() / 1000);
  const data = b64u(JSON.stringify({ alg: "RS256", typ: "JWT", kid: sa.private_key_id })) + "." + b64u(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/firebase.database https://www.googleapis.com/auth/userinfo.email",
    aud: "https://oauth2.googleapis.com/token",
    iat: kini,
    exp: kini + 3600,
  }));
  const ttd = crypto.sign("RSA-SHA256", Buffer.from(data), sa.private_key);
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: "grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=" + encodeURIComponent(data + "." + b64u(ttd)),
  });
  const j = await r.json().catch(() => ({}));
  if (!j.access_token) throw new Error("Gagal ambil token: " + JSON.stringify(j).slice(0, 200));
  return j.access_token;
}

const ambil = async (jalur, tok) => {
  const r = await fetch(`${DB}/${jalur}.json`, { headers: { authorization: "Bearer " + tok } });
  const t = await r.text();
  if (!r.ok) throw new Error(`Baca ${jalur} gagal: ${t.slice(0, 200)}`);
  return t ? JSON.parse(t) : null;
};

const hapusNode = async (jalur, tok) => {
  const r = await fetch(`${DB}/${jalur}.json`, { method: "DELETE", headers: { authorization: "Bearer " + tok } });
  if (!r.ok) throw new Error(`Hapus ${jalur} gagal: ${(await r.text()).slice(0, 200)}`);
};

const main = async () => {
  const tok = await token();
  const fm = (await ambil("fm", tok)) || {};
  const pub = (await ambil("pub", tok)) || {};
  const uidAsli = new Set(Object.keys(pub));

  const basi = [];
  const sah = [];
  for (const [fid, f] of Object.entries(fm)) {
    if (!f || typeof f !== "object") { basi.push([fid, "(rusak)", 0, 0]); continue; }
    const anggota = Object.keys(f.members || {});
    const ada = anggota.filter((u) => uidAsli.has(u)).length;
    const baris = [fid, String(f.name ?? "?"), anggota.length, ada, Number(f.exp || 0)];
    if (ada === 0) basi.push(baris); else sah.push(baris);
  }

  console.log(`Project : ${PROYEK}`);
  console.log(`User asli di project ini: ${uidAsli.size}`);
  console.log(`Family di database      : ${Object.keys(fm).length}`);
  console.log(`  masih dipakai         : ${sah.length}`);
  for (const b of sah) console.log(`    ok   ${b[1]} (anggota ${b[2]}, ada ${b[3]})`);
  console.log(`  family lama/basi      : ${basi.length}`);
  for (const b of basi) console.log(`    basi ${b[1]} (anggota ${b[2]}, exp ${b[4]})`);

  if (!basi.length) { console.log("Tidak ada yang perlu dihapus."); return; }
  if (!HAPUS) {
    console.log("\nMode lihat saja. Jalankan ulang dengan --hapus untuk menghapus yang bertanda basi.");
    return;
  }

  const idSah = new Set(sah.map((b) => b[0]));
  for (const b of basi) await hapusNode("fm/" + b[0], tok);

  // Peta uid -> familyId juga dibersihkan supaya tidak menunjuk family yang sudah hilang.
  const fmUser = (await ambil("fmUser", tok)) || {};
  let petaDibuang = 0;
  for (const [uid, fid] of Object.entries(fmUser)) {
    if (!idSah.has(String(fid))) { await hapusNode("fmUser/" + uid, tok); petaDibuang++; }
  }

  console.log(`\nSelesai. ${basi.length} family lama dihapus, ${petaDibuang} peta anggota dibersihkan.`);
  console.log("Buka ulang layar Family Ranking di aplikasi (tidak perlu update APK).");
};

main().catch((e) => { console.error("Gagal:", e.message); process.exit(1); });

#!/usr/bin/env bash
# Cek dan rapikan dompet Viza di VPS.
#
# Pemakaian:
#   sudo bash cek-dompet-akun.sh            # 10 dompet terbesar + ringkasan
#   sudo bash cek-dompet-akun.sh 1          # lihat dompet ID 1 (angka) atau uid
#   sudo bash cek-dompet-akun.sh 1 pindah   # pindahkan saldo baris ber-uid angka ke uid akun
#   sudo bash cek-dompet-akun.sh 1 salin UID_SUMBER   # salin saldo dari uid lain ke akun ini
#
# Koin Viza TIDAK disimpan di Firebase. Semua saldo ada di tabel wallets pada
# SQLite /opt/viza-api/data/viza.db, dikunci per uid Firebase. Panel dan APK
# membaca baris yang sama, jadi kalau angkanya beda berarti uid-nya beda.
set -euo pipefail

DB="${DB:-/opt/viza-api/data/viza.db}"
RTDB="https://viza-chat-default-rtdb.asia-southeast1.firebasedatabase.app"
ARG="${1:-}"
AKSI="${2:-lihat}"
SUMBER_UID="${3:-}"

if [ "$(id -u)" -ne 0 ]; then
  echo "Jalankan dengan sudo. Contoh: sudo bash $0 ${ARG}"
  exit 1
fi
if [ ! -f "$DB" ]; then
  echo "Database dompet tidak ada di $DB"
  exit 1
fi
command -v node >/dev/null 2>&1 || { echo "node tidak ada di VPS ini"; exit 1; }

# Angka = ID pengguna, ubah ke uid lewat Realtime Database (baca publik).
UID_AKUN="$ARG"
if printf '%s' "$ARG" | grep -Eq '^[0-9]+$'; then
  echo "ID $ARG -> mencari uid..."
  UID_AKUN="$(curl -fsS --max-time 10 "$RTDB/ids/i/$ARG/uid.json" 2>/dev/null | tr -d '"' || true)"
  if [ -z "$UID_AKUN" ] || [ "$UID_AKUN" = "null" ]; then
    echo "ID $ARG belum punya uid di project viza-chat."
    exit 1
  fi
  echo "uid: $UID_AKUN"
fi

node - "$DB" "$UID_AKUN" "$AKSI" "$ARG" "$0" "$SUMBER_UID" <<'JS'
const [, , dbFile, uid, aksi, arg, namaSkrip, sumberUid] = process.argv;
const { DatabaseSync } = require("node:sqlite");
const fs = require("node:fs");
const db = new DatabaseSync(dbFile);
db.exec("PRAGMA busy_timeout=8000");

const rp = (n) => Number(n || 0).toLocaleString("id-ID");
const baris = (r) => `  uid=${r.uid}\n    coin=${rp(r.coins)}  exp=${rp(r.exp)}  vip=${r.vip}  diperbarui=${r.updated_at ? new Date(Number(r.updated_at)).toISOString() : "-"}`;

console.log("\n== 10 dompet terbesar ==");
for (const r of db.prepare("select uid, coins, exp, vip, updated_at from wallets order by coins desc limit 10").all()) {
  console.log(baris(r));
}
const total = db.prepare("select count(*) n from wallets").get();
console.log("\nJumlah baris dompet: " + total.n);

if (!uid) {
  console.log("\nSelesai. Untuk memeriksa satu akun: sudo bash " + namaSkrip + " 1");
  process.exit(0);
}

const ambil = (u) => db.prepare("select * from wallets where uid = ?").get(u);
const target = ambil(uid);
const barisAngka = ambil(String(arg));

console.log("\n== Dompet akun yang diminta ==");
if (target) console.log(baris(target));
else console.log("  uid " + uid + " BELUM punya baris dompet (saldo 0).");

if (String(arg) !== uid) {
  console.log("\n== Baris yang memakai angka ID sebagai uid (kalau ada) ==");
  if (barisAngka) console.log(baris(barisAngka));
  else console.log("  tidak ada.");
}

if (aksi !== "pindah" && aksi !== "salin") {
  console.log("\nUntuk memindahkan saldo baris ber-uid angka ke uid akun:");
  console.log("  sudo bash " + namaSkrip + " " + arg + " pindah");
  console.log("Kalau saldo ada di uid lain, salin dari uid itu:");
  console.log("  sudo bash " + namaSkrip + " " + arg + " salin UID_SUMBER");
  process.exit(0);
}

// ---- Pindahkan saldo dari baris ber-uid angka ke uid akun sebenarnya ----
const sumber = aksi === "salin" && sumberUid ? ambil(sumberUid)
  : (barisAngka && String(arg) !== uid ? barisAngka : null);
if (aksi === "salin" && sumberUid && !sumber) {
  console.log("\nuid sumber " + sumberUid + " tidak punya baris dompet.");
  process.exit(1);
}
if (!sumber) {
  console.log("\nTidak ada baris ber-uid angka yang bisa dipindahkan.");
  process.exit(0);
}
if (Number(sumber.coins || 0) === 0 && Number(sumber.exp || 0) === 0 && Number(sumber.vip || 0) === 0) {
  console.log("\nBaris angka kosong, tidak ada yang perlu dipindahkan.");
  process.exit(0);
}
if (target && (Number(target.coins || 0) > 0 || Number(target.exp || 0) > 0)) {
  console.log("\nDIBATALKAN: uid akun sudah punya saldo sendiri (coin=" + rp(target.coins) + ").");
  console.log("Kalau memang mau digabung, lakukan manual setelah memeriksa angkanya.");
  process.exit(1);
}

const cadangan = require("node:path").join(require("node:path").dirname(dbFile), "dompet-cadangan-" + Date.now() + ".json");
fs.writeFileSync(cadangan, JSON.stringify({ sumber, target: target || null }, null, 2));
console.log("\nCadangan baris disimpan di " + cadangan);

db.exec("begin immediate");
try {
  db.prepare(`insert into wallets (uid, coins, diamonds, exp, vip, vip_until, lv_claimed, inv, equip, updated_at)
    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    on conflict(uid) do update set
      coins=excluded.coins, diamonds=excluded.diamonds, exp=excluded.exp, vip=excluded.vip,
      vip_until=excluded.vip_until, lv_claimed=excluded.lv_claimed, inv=excluded.inv,
      equip=excluded.equip, updated_at=excluded.updated_at`)
    .run(uid, sumber.coins, sumber.diamonds, sumber.exp, sumber.vip, sumber.vip_until,
      sumber.lv_claimed, sumber.inv, sumber.equip, Date.now());
  // Baris lama dikosongkan supaya tidak ada saldo ganda.
  db.prepare("update wallets set coins=0, diamonds=0, exp=0, vip=0, vip_until=0, updated_at=? where uid = ?")
    .run(Date.now(), String(sumber.uid));
  db.exec("commit");
} catch (e) {
  db.exec("rollback");
  throw e;
}
console.log("\nSelesai. Dompet uid " + uid + " sekarang:");
console.log(baris(ambil(uid)));
console.log("\nBuka ulang APK (dan segarkan panel) untuk melihat angkanya.");
JS

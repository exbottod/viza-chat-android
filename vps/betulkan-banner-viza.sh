#!/usr/bin/env bash
# Perbaiki hapus banner Party di panel Viza.
#
# Masalah: panel mengirim {op:"fs_del", koleksi:"banners", id:...}, tetapi server
# dompet membaca p.jalur saja, jadi selalu berhenti di "Jalur kosong". Selain itu
# proyek Firestore default-nya my-app-e7f8c (project lama), sedangkan banner
# aplikasi ada di viza-chat. Kunci layanan VPS juga milik project lama, jadi
# Firestore viza-chat ditolak bila memakai token itu. Karena aturan Firestore
# viza-chat mengizinkan REST, banner ditangani langsung lewat REST + kunci web.
#
# Pakai: curl -fsSL https://raw.githubusercontent.com/exbottod/viza-chat-android/main/vps/betulkan-banner-viza.sh -o banner.sh && sudo bash banner.sh
set -uo pipefail
DIR=/opt/viza-api
KUNCI_WEB=AIzaSyDJaBQb0UyMOdKCpMsO_Hu7LTC3ZQ75p3k

[ "$(id -u)" = 0 ] || { echo "Jalankan sebagai root (sudo)"; exit 1; }
[ -f "$DIR/index.js" ] || { echo "$DIR/index.js tidak ada, dompet Viza belum terpasang"; exit 1; }

echo "== 1/4 Cadangkan kode lama =="
cp "$DIR/index.js" "$DIR/index.js.bak-$(date +%Y%m%d-%H%M%S)"
ls -1t "$DIR"/index.js.bak-* 2>/dev/null | head -2

echo "== 2/4 Tambal penanganan banner =="
python3 - "$DIR/index.js" "$KUNCI_WEB" <<'TAMBAL'
import io, sys
jalur, kunci = sys.argv[1], sys.argv[2]
s = io.open(jalur, encoding="utf-8").read()

if "penanganan banner Party" in s:
    print("tambalan banner sudah ada, dilewati")
    raise SystemExit(0)

anchor = '  if (op === "fs_list" || op === "fs_where" || op === "fs_get" || op === "fs_set" || op === "fs_del") {\n'
if anchor not in s:
    print("GAGAL: blok fs_list tidak ditemukan, kode berbeda dari yang diperkirakan")
    raise SystemExit(1)

tambahan = anchor + '''    // Penanganan banner Party: panel menulis banner ke RTDB viza-chat, jadi
    // daftar dan hapusnya juga di Firestore viza-chat. Panel mengirim koleksi+id,
    // bukan jalur, dan kunci layanan VPS milik project lama, maka banner
    // ditangani lewat REST viza-chat dengan kunci web.
    const jalurBanner = String(
      p.jalur || ((p.koleksi || "") + (p.id ? "/" + p.id : "")),
    ).replace(/^\\/+|\\/+$/g, "");
    if (jalurBanner === "banners" || jalurBanner.startsWith("banners/")) {
      const dasarB = "https://firestore.googleapis.com/v1/projects/viza-chat/databases/(default)/documents/";
      try {
        if (op === "fs_del") {
          const r = await fetch(dasarB + jalurBanner + "?key=" + KUNCI_FS_WEB, { method: "DELETE" });
          if (!r.ok && r.status !== 404) return gagal("Firestore " + r.status + " " + (await r.text()).slice(0, 140));
          return json({ ok: 1 });
        }
        if (op === "fs_list") {
          const r = await fetch(dasarB + jalurBanner + "?pageSize=" + batasBanner + "&key=" + KUNCI_FS_WEB);
          if (!r.ok) return gagal("Firestore " + r.status + " " + (await r.text()).slice(0, 140));
          const d = await r.json();
          return json({ ok: 1, items: (d.documents || []).map(fsDok) });
        }
      } catch (e) {
        return gagal(String(e?.message ?? e).slice(0, 160));
      }
    }
'''
s = s.replace(anchor, tambahan, 1)

# Kunci web dan batas halaman ditaruh di dekat gagal supaya bisa dipakai blok itu.
penanda = 'const gagal = (e) => json({ ok: 0, e });\n'
if penanda not in s:
    print("GAGAL: penanda gagal tidak ditemukan")
    raise SystemExit(1)
s = s.replace(penanda, penanda + 'const KUNCI_FS_WEB = "' + kunci + '";\nconst batasBanner = 200;\n', 1)
io.open(jalur, "w", encoding="utf-8").write(s)
print("tambalan banner terpasang")
TAMBAL
[ $? = 0 ] || { echo "tambal gagal, kode lama dikembalikan"; cp "$(ls -1t "$DIR"/index.js.bak-* | head -1)" "$DIR/index.js"; exit 1; }

echo "== 3/4 Periksa kode lalu jalankan ulang =="
node --check "$DIR/index.js" || { echo "kode hasil tambalan tidak sah, dikembalikan"; cp "$(ls -1t "$DIR"/index.js.bak-* | head -1)" "$DIR/index.js"; exit 1; }
systemctl restart viza-dompet
PORT=$(cat /var/lib/viza-port 2>/dev/null || echo 8092)
for i in $(seq 1 20); do
  sleep 1
  curl -s --max-time 3 "http://127.0.0.1:$PORT/health" | grep -q '"ok":1' && break
done

echo "== 4/4 Hasil =="
echo -n "health: "; curl -s --max-time 6 "http://127.0.0.1:$PORT/health" | head -c 200; echo
grep -c "Penanganan banner Party" "$DIR/index.js" | sed 's/^/tambalan banner di kode: /'
echo "Selesai. Coba hapus banner di panel sekali lagi, lalu tekan muat ulang halaman panel."

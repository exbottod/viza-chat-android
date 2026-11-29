import { useEffect, useState } from "react";
import { walletAdmin } from "../dompet.js";
import { ambilDokumen, catatLog } from "../data.js";
import { Kartu, Panel, Rangka, toast } from "../ui.jsx";

/**
 * Teks halaman unduh APK (viza-chat.web.app/download).
 * Disimpan di Firestore pengaturan/unduhan, lalu dibaca halaman unduh saat
 * dibuka, jadi kata-kata bisa diganti tanpa build ulang hosting atau APK.
 */
const AWAL = {
  judul: "Viza Chat",
  sub: "Voice chat room · unduhan resmi",
  catatan: 'Pilih sesuai HP. Kalau ragu, pakai arm64-v8a. Aktifkan "Instal dari sumber tidak dikenal" saat memasang. Setiap versi baru otomatis muncul di halaman ini.',
  ketArm64: "Untuk hampir semua HP Android sekarang",
  ketArmv7: "HP lama 32-bit",
  ketUniversal: "Semua jenis HP, berkas lebih besar",
  tombol: "Unduh",
};

export default function Unduhan() {
  const [form, setForm] = useState(AWAL);
  const [sibuk, setSibuk] = useState(false);
  const [muat, setMuat] = useState(true);

  useEffect(() => {
    ambilDokumen("pengaturan", "unduhan")
      .then((d) => { if (d) setForm({ ...AWAL, ...d }); })
      .catch(() => {})
      .finally(() => setMuat(false));
  }, []);

  const ubah = (k, v) => setForm((f) => ({ ...f, [k]: v }));

  const simpan = async () => {
    setSibuk(true);
    try {
      await walletAdmin({ op: "fs_set", jalur: "pengaturan/unduhan", data: form });
      await catatLog("Ubah teks unduhan", form.judul || "");
      toast("Teks halaman unduh tersimpan");
    } catch (e) {
      toast(String(e?.message || e), true);
    } finally { setSibuk(false); }
  };

  return (
    <Rangka judul="Teks unduhan APK" ket="Kata-kata di halaman https://viza-chat.web.app/download">
      <Panel>
        <Kartu judul="Judul dan keterangan">
          <label>Judul</label>
          <input value={form.judul} onChange={(e) => ubah("judul", e.target.value)} />
          <label>Subjudul</label>
          <input value={form.sub} onChange={(e) => ubah("sub", e.target.value)} />
          <label>Keterangan bawah</label>
          <textarea rows={4} value={form.catatan} onChange={(e) => ubah("catatan", e.target.value)} />
        </Kartu>

        <Kartu judul="Keterangan tiap pilihan">
          <label>arm64-v8a</label>
          <input value={form.ketArm64} onChange={(e) => ubah("ketArm64", e.target.value)} />
          <label>armeabi-v7a</label>
          <input value={form.ketArmv7} onChange={(e) => ubah("ketArmv7", e.target.value)} />
          <label>Universal</label>
          <input value={form.ketUniversal} onChange={(e) => ubah("ketUniversal", e.target.value)} />
          <label>Tulisan tombol</label>
          <input value={form.tombol} onChange={(e) => ubah("tombol", e.target.value)} />
        </Kartu>

        <div className="barisTombol">
          <button className="utama" disabled={sibuk || muat} onClick={simpan}>
            {sibuk ? "Menyimpan…" : "Simpan"}
          </button>
          <button onClick={() => setForm(AWAL)} disabled={sibuk}>Kembalikan awal</button>
        </div>
      </Panel>
    </Rangka>
  );
}

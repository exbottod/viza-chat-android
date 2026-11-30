import { useState } from "react";
import { deleteDoc, doc, getDoc, setDoc } from "firebase/firestore";
import { get, ref, remove, set } from "firebase/database";
import { dbViza, rtdbViza } from "../firebase.js";
import { Konfirmasi, Panel, toast } from "../ui.jsx";

/**
 * Ganti nomor ID user dalam SATU kali kerja.
 *
 * Kenapa perlu halaman sendiri: nomor ID tersimpan di tiga tempat dan kalau
 * salah satu ketinggalan, aplikasi menampilkan nomor lama (atau dua nomor
 * sekaligus). Halaman ini menulis semuanya berurutan:
 *   1. Firestore userIds/{nomor baru}  -> daftar nomor (Document ID = nomor)
 *   2. Firestore users/{uid}.userId    -> nomor resmi di profil
 *   3. Realtime Database ids/u/{uid}   -> sumber pertama yang dibaca aplikasi
 *   4. Realtime Database ids/i/{nomor} -> cermin profil publik untuk nomor itu
 *   5. Realtime Database pub/{uid}/id  -> yang dibaca sheet room dan profil orang lain
 * Nomor lama dihapus di userIds dan ids/i supaya tidak ada dua entri.
 *
 * Catatan: aplikasi menyimpan nomor di memori HP, jadi setelah ganti nomor
 * user harus menghapus data aplikasi Viza (bukan hanya cache) atau login ulang.
 */
export default function GantiId() {
  const [uid, setUid] = useState("");
  const [nomor, setNomor] = useState("");
  const [lama, setLama] = useState("");
  const [durasi, setDurasi] = useState("0");
  const [sibuk, setSibuk] = useState(false);
  const [tanya, setTanya] = useState(false);
  const [jejak, setJejak] = useState([]);

  const catat = (t) => setJejak((v) => [...v, t]);

  // Cari UID dari nomor yang sedang dipakai sekarang, supaya tidak perlu
  // menyalin UID panjang dari Firebase Console.
  const cariUid = async () => {
    const n = lama.trim();
    if (!n) return toast("Isi dulu nomor ID yang sekarang", true);
    setSibuk(true);
    try {
      const d = await getDoc(doc(dbViza, "userIds", n));
      if (d.exists() && d.get("uid")) {
        setUid(d.get("uid"));
        toast("UID untuk ID " + n + " ketemu");
      } else {
        toast("ID " + n + " tidak ada di userIds", true);
      }
    } catch (e) {
      toast("Gagal membaca: " + e.message, true);
    } finally {
      setSibuk(false);
    }
  };

  const simpan = async () => {
    const u = uid.trim();
    const baru = nomor.trim();
    if (!u || !baru) return toast("UID akun dan nomor baru wajib diisi", true);
    if (!/^[0-9]+$/.test(baru)) return toast("Nomor ID harus angka", true);
    setSibuk(true);
    setJejak([]);
    try {
      const dUser = await getDoc(doc(dbViza, "users", u));
      if (!dUser.exists()) throw new Error("Dokumen users/" + u + " tidak ada di viza-chat");
      const lamaId = String(dUser.get("userId") || "").trim();
      catat("UID " + u + " sekarang memakai ID " + (lamaId || "(kosong)"));

      const dBaru = await getDoc(doc(dbViza, "userIds", baru));
      const pemilik = dBaru.exists() ? String(dBaru.get("uid") || "") : "";
      if (pemilik && pemilik !== u) throw new Error("Nomor " + baru + " sudah dipakai UID lain: " + pemilik);

      // Isi cermin publik nomor lama disalin dulu supaya VIP, frame, medali,
      // dan nama tidak hilang dari tampilan ranking.
      let cerminLama = null;
      if (lamaId && lamaId !== baru) {
        const s = await get(ref(rtdbViza, "ids/i/" + lamaId));
        cerminLama = s.val();
      }

      // REALTIME DATABASE DULU: ini yang dibaca aplikasi, jadi nomor baru
      // langsung terlihat di sheet dan profil orang lain.
      // Tandai sebagai ID mewah: aplikasi hanya memberi gaya SID pada akun yang
      // nomornya diganti lewat panel. Masa berlaku 0 = selamanya.
      const hariMewah = Math.max(0, Math.trunc(Number(durasi || 0)));
      const nowMewah = Date.now();
      if (lamaId && lamaId !== baru) {
        const sLama = await get(ref(rtdbViza, "uidCustom/" + lamaId));
        const vLama = sLama.val();
        if (vLama && String(vLama.uid || "") === u) {
          await remove(ref(rtdbViza, "uidCustom/" + lamaId));
          catat("uidCustom/" + lamaId + " dilepas");
        }
      }
      await set(ref(rtdbViza, "uidCustom/" + baru), {
        uid: u,
        aktif: true,
        at: nowMewah,
        until: hariMewah > 0 ? nowMewah + hariMewah * 86400000 : 0,
        asli: lamaId || "",
        sumber: "panel",
      });
      catat("uidCustom/" + baru + " = " + u + (hariMewah > 0 ? " (" + hariMewah + " hari)" : " (selamanya)"));
      await set(ref(rtdbViza, "uidAliasOf/" + u), baru);
      // Penanda publik: dibaca profil, sheet room, daftar chat, dan daftar
      // pengikut langsung dari data profil, jadi gaya SID tidak bergantung pada
      // daftar uidCustom yang bisa gagal dimuat di HP.
      await set(ref(rtdbViza, "pub/" + u + "/mewah"), baru);
      await set(ref(rtdbViza, "pub/" + u + "/mewahSampai"), hariMewah > 0 ? nowMewah + hariMewah * 86400000 : 0);
      catat("pub/" + u + "/mewah = " + baru);

      await set(ref(rtdbViza, "ids/u/" + u), baru);
      catat("ids/u/" + u + " = " + baru);
      // Sheet profil di room dan layar profil orang lain membaca nomor dari
      // pub/{uid}/id. Tanpa baris ini keduanya tetap menampilkan nomor lama.
      await set(ref(rtdbViza, "pub/" + u + "/id"), baru);
      catat("pub/" + u + "/id = " + baru);
      const cerminBaru = cerminLama && typeof cerminLama === "object"
        ? { ...cerminLama, uid: u }
        : { uid: u };
      await set(ref(rtdbViza, "ids/i/" + baru), cerminBaru);
      catat("ids/i/" + baru + " diisi");
      if (lamaId && lamaId !== baru) {
        await remove(ref(rtdbViza, "ids/i/" + lamaId));
        catat("ids/i/" + lamaId + " dihapus");
      }

      // FIRESTORE menyusul: daftar nomor dan nomor resmi di users/{uid}.
      // Kalau bagian ini gagal, nomor di aplikasi sudah berganti; kegagalannya
      // dilaporkan apa adanya supaya bisa diulang tanpa mengacak yang lain.
      try {
        await setDoc(doc(dbViza, "userIds", baru), { uid: u }, { merge: true });
        catat("userIds/" + baru + " dibuat");
        await setDoc(doc(dbViza, "users", u), { userId: baru }, { merge: true });
        catat("users/" + u + ".userId = " + baru);
        if (lamaId && lamaId !== baru) {
          await deleteDoc(doc(dbViza, "userIds", lamaId));
          catat("userIds/" + lamaId + " dihapus");
        }
      } catch (eFirestore) {
        catat("GAGAL FIRESTORE: " + eFirestore.message);
        toast("ID di aplikasi sudah " + baru + ", tetapi Firestore gagal: " + eFirestore.message, true);
        return;
      }

      toast("Selesai: ID " + (lamaId || "-") + " menjadi " + baru);
    } catch (e) {
      catat("GAGAL: " + e.message);
      toast(e.message, true);
    } finally {
      setSibuk(false);
    }
  };

  return (
    <Panel
      judul="Ganti ID"
      sub="Ubah nomor ID user sekali kerja: Firestore (users & userIds) dan Realtime Database (ids) diubah bersamaan, nomor lama dihapus. UID, coin, chat, dan aset tidak berubah."
    >
      <div style={{ display: "grid", gap: 12, maxWidth: 520 }}>
        <label>
          <div className="ket">Nomor ID yang sekarang (untuk mencari UID)</div>
          <div style={{ display: "flex", gap: 8 }}>
            <input value={lama} onChange={(e) => setLama(e.target.value)} placeholder="mis. 100000" inputMode="numeric" />
            <button className="pil" onClick={cariUid} disabled={sibuk}>Cari UID</button>
          </div>
        </label>
        <label>
          <div className="ket">UID akun (terisi otomatis, boleh tempel sendiri)</div>
          <input value={uid} onChange={(e) => setUid(e.target.value)} placeholder="UID dari users/…" />
        </label>
        <label>
          <div className="ket">Nomor ID baru</div>
          <input value={nomor} onChange={(e) => setNomor(e.target.value)} placeholder="mis. 1" inputMode="numeric" />
        </label>
        <label>
          <div className="ket">Masa berlaku ID mewah (hari, 0 = selamanya)</div>
          <input value={durasi} onChange={(e) => setDurasi(e.target.value.replace(/[^0-9]/g, ""))} placeholder="mis. 30" inputMode="numeric" />
        </label>
        <div>
          <button className="tombol" disabled={sibuk} onClick={() => setTanya(true)}>Ganti sekarang</button>
        </div>
        <div className="ket">
          Nomor baru otomatis diberi gaya SID mewah di aplikasi. Kalau masa berlaku diisi, akun kembali ke ID asli (dan gaya mewahnya hilang) begitu harinya habis.
        </div>
        {jejak.length > 0 && (
          <div className="kosong" style={{ whiteSpace: "pre-wrap" }}>{jejak.join("\n")}</div>
        )}
      </div>
      <Konfirmasi
        buka={tanya}
        judul="Ganti nomor ID?"
        pesan={"UID " + (uid || "-") + " akan memakai nomor ID " + (nomor || "-") + ". Nomor lama dihapus dari userIds dan ids/i."}
        tombol="Ganti"
        sibuk={sibuk}
        onYa={async () => { setTanya(false); await simpan(); }}
        onTidak={() => setTanya(false)}
      />
    </Panel>
  );
}

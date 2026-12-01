import { useEffect, useState } from "react";
import { walletAdmin } from "../dompet.js";
import { catatLog, rupiah } from "../data.js";
import { Panel, Rangka, toast } from "../ui.jsx";

const gayaIsi = {
  width: "100%", padding: "7px 9px", background: "#181821", color: "#fff",
  border: "1px solid #2b2b3a", borderRadius: 5, fontSize: 13, boxSizing: "border-box",
};
const gayaLabel = { fontSize: 11, color: "#9a9cab", marginBottom: 3 };
const angka = (v) => Math.max(0, Math.floor(Number(String(v).replace(/[^0-9]/g, "")) || 0));

/** Singkatan seperti di aplikasi: 675k, 4.05M, 8.1M, 13.5B. */
function ringkas(n) {
  const t = (d) => String(Math.round(d * 100) / 100);
  if (n >= 1e9) return t(n / 1e9) + "B";
  if (n >= 1e6) return t(n / 1e6) + "M";
  if (n >= 1e3) return t(n / 1e3) + "k";
  return String(n);
}

/**
 * Total coin (pool) Lucky Bag. Daftar ini muncul sebagai pilihan nominal di
 * aplikasi dan dipakai server untuk memeriksa kiriman, jadi berlaku seketika
 * tanpa build ulang. Isi 2 sampai 6 nominal.
 */
export default function LuckyBag() {
  const [isi, setIsi] = useState(null);
  const [baku, setBaku] = useState([]);
  const [batas, setBatas] = useState({ min: 1000, maks: 1e12 });
  const [sibuk, setSibuk] = useState(false);
  const [galat, setGalat] = useState("");

  const muat = async () => {
    setIsi(null); setGalat("");
    try {
      const out = await walletAdmin({ op: "lb_cfg_get" });
      setIsi((out.nominal || []).map(String));
      setBaku(out.baku || []);
      setBatas({ min: Number(out.min) || 1000, maks: Number(out.maks) || 1e12 });
    } catch (e) {
      setGalat(e.message || String(e));
      setIsi(["675000", "4050000", "8100000", "13500000"]);
    }
  };
  useEffect(() => { muat(); }, []);

  const ubah = (i, v) => { const a = [...isi]; a[i] = v.replace(/[^0-9]/g, ""); setIsi(a); };
  const tambah = () => { if (isi.length < 6) setIsi([...isi, ""]); };
  const hapus = (i) => { if (isi.length > 2) setIsi(isi.filter((_, k) => k !== i)); };
  const pulihkan = () => setIsi(baku.map(String));

  const simpan = async () => {
    const daftar = [...new Set(isi.map(angka).filter((x) => x > 0))].sort((a, b) => a - b);
    if (daftar.length < 2) { toast("Isi minimal 2 nominal yang berbeda", true); return; }
    if (daftar.some((x) => x < batas.min || x > batas.maks)) {
      toast("Nominal harus antara " + rupiah(batas.min) + " dan " + rupiah(batas.maks), true);
      return;
    }
    setSibuk(true);
    try {
      const out = await walletAdmin({ op: "lb_cfg_set", nominal: daftar }, 30000);
      await catatLog("Lucky Bag", "Nominal " + (out.nominal || daftar).join(", "));
      toast("Total coin Lucky Bag tersimpan");
      await muat();
    } catch (e) {
      toast("Gagal: " + (e.message || e), true);
    } finally { setSibuk(false); }
  };

  return (
    <Panel judul="Lucky Bag"
      sub="Pilihan total coin (pool) yang tampil di aplikasi. Berlaku seketika tanpa build ulang."
      aksi={<button className="tombolBaru" onClick={simpan} disabled={sibuk || isi === null}>{sibuk ? "Menyimpan…" : "Simpan"}</button>}>
      {galat ? <div className="kosong" style={{ marginBottom: 12 }}>Belum bisa memuat dari server: {galat}</div> : null}
      {isi === null ? <Rangka baris={4} /> : (
        <>
          <div style={{ fontWeight: 600, margin: "4px 0 4px" }}>Total coin (pool)</div>
          <div style={{ fontSize: 12, color: "#9a9cab", marginBottom: 10 }}>
            Isi 2 sampai 6 nominal. Urutan otomatis dari kecil ke besar, nominal sama digabung.
            Banner terbang makin besar mengikuti urutan nominal.
          </div>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(190px, 1fr))", gap: 10, marginBottom: 14 }}>
            {isi.map((v, i) => (
              <div key={i}>
                <div style={gayaLabel}>
                  Pool {i + 1}{angka(v) ? " · tampil " + ringkas(angka(v)) + " (" + rupiah(angka(v)) + ")" : ""}
                </div>
                <div style={{ display: "flex", gap: 6 }}>
                  <input style={gayaIsi} inputMode="numeric" value={v} onChange={(e) => ubah(i, e.target.value)} />
                  <button className="tombolKecil" onClick={() => hapus(i)} disabled={isi.length <= 2} title="Hapus nominal">✕</button>
                </div>
              </div>
            ))}
          </div>
          <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
            <button className="tombolKecil" onClick={tambah} disabled={isi.length >= 6}>+ Tambah nominal</button>
            <button className="tombolKecil" onClick={pulihkan} disabled={!baku.length}>Pulihkan bawaan</button>
          </div>
          <div style={{ fontSize: 12, color: "#9a9cab", marginTop: 14 }}>
            Batas wajar: {rupiah(batas.min)} sampai {rupiah(batas.maks)} per kantong, supaya salah ketik tidak menguras saldo.
          </div>
        </>
      )}
    </Panel>
  );
}

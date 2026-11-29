package com.vizachat.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

/** Item Store yang diatur dari panel developer (disimpan di vipConfig dengan store=true). */
data class CatalogItem(
    val id: String,
    val slot: String,
    val name: String,
    val price: Long,
    val days: Long,
    val order: Long,
    val asset: VipAsset,
    /** Diisi kalau item Unique ID dikunci ke satu akun (ID angka pemilik). */
    val targetUid: String = "",
    /** Nomor ID custom yang dibawa item ini (mis. "1000"), bisa dicari di app. */
    val customId: String = "",
    /** true = dijual di Store. false = hanya kiriman panel, tetap tampil di tas. */
    val store: Boolean = true,
) {
    fun toStoreItem() = StoreItem("sx_$id", slot, name, "\uD83C\uDF81", price, days, Color(0xFFD4AF37), 0, asset)
}

object StoreCatalog {
    private val items = mutableStateMapOf<String, CatalogItem>()
    private var reg: ListenerRegistration? = null
    // UTAMA: katalog store kini dari Realtime Database (vipCfg), Firestore jadi cadangan.
    private var rtdbReg: Reg? = null
    private val fsMap = HashMap<String, CatalogItem>()
    /** Nomor ID custom yang sudah dipakai pembeli -> itemnya hilang dari Store. */
    private val idTerpakai = mutableStateMapOf<String, String>()
    private val rtdbMap = HashMap<String, CatalogItem>()
    /** Sudah pernah menerima data vipCfg dari RTDB? */
    @Volatile private var rtdbSiap = false
    /** Item yang gambarnya sudah mati (mis. file Cloudinary dihapus) -> disembunyikan. */
    private val idMati = mutableStateMapOf<String, Boolean>()
    @Volatile private var cekMatiJalan = false

    /** Periksa sekali apakah tautan gambar item masih hidup. */
    fun cekAsetMati() {
        if (cekMatiJalan) return
        cekMatiJalan = true
        GlobalScope.launch {
            for (it in items.values.toList()) {
                val u = it.asset.url
                if (u.isBlank()) {
                    if (!it.asset.hasData) idMati[it.id] = true
                    continue
                }
                if (!hidup(u)) idMati[it.id] = true
            }
        }
    }

    private suspend fun hidup(u: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val c = (java.net.URL(u).openConnection() as java.net.HttpURLConnection)
            c.requestMethod = "HEAD"
            c.instanceFollowRedirects = true
            c.connectTimeout = 6000
            c.readTimeout = 8000
            val code = c.responseCode
            c.disconnect()
            // Hanya 404/410 yang dianggap mati. Kode lain (403, 5xx, blokir sementara)
            // jangan menyembunyikan item dari Store.
            code !in 404..410
        } catch (e: Exception) {
            true // jaringan bermasalah: jangan sembunyikan item
        }
    }

    private fun apply() {
        val merged = HashMap<String, CatalogItem>()
        // Gabungkan SELALU. Dulu, begitu RTDB menjawab, Firestore dibuang total.
        // Akibatnya item yang tersimpan di Firestore saja (mis. tulisan RTDB panel
        // gagal atau anak RTDB tanpa field store) tidak pernah muncul di Store.
        // Panel menghapus item di kedua tempat, jadi menggabungkan tidak
        // memunculkan item yang sudah dihapus.
        merged.putAll(fsMap)
        merged.putAll(rtdbMap)
        merged.keys.removeAll { it.matches(Regex("^vip_\\d+_.*")) }
        if (merged.isEmpty() && items.isNotEmpty()) {
            // Jangan hapus isi yang sudah tampil hanya karena satu sumber kosong.
            return
        }
        // Pembaruan SELISIH: tulis hanya yang berubah dan hapus hanya yang hilang.
        // Dulu items.clear() lalu putAll() mengosongkan katalog sesaat walau
        // isinya sama, sehingga semua bingkai, lencana, dan medal di layar
        // dihitung "tidak ada" lalu muncul lagi: itu yang terlihat memuat ulang.
        var berubah = false
        for (k in items.keys.toList()) {
            if (!merged.containsKey(k)) { items.remove(k); berubah = true }
        }
        for ((k, v) in merged) {
            if (items[k] != v) { items[k] = v; berubah = true }
        }
        if (berubah) saveDisk(merged.values)
    }

    // Katalog disimpan juga di perangkat. Saat app dibuka / Firestore lambat
    // (kuota habis), frame & lencana kustom tetap langsung tampil tanpa nunggu.
    private fun sp() = com.google.firebase.FirebaseApp.getInstance().applicationContext
        .getSharedPreferences("store_catalog", android.content.Context.MODE_PRIVATE)
    private var diskLoaded = false

    private fun saveDisk(all: Collection<CatalogItem>) {
        try {
            val arr = org.json.JSONArray()
            for (it in all) arr.put(
                org.json.JSONObject()
                    .put("id", it.id).put("slot", it.slot).put("name", it.name)
                    .put("price", it.price).put("days", it.days).put("order", it.order)
                    .put("kind", it.asset.kind).put("url", it.asset.url)
                    .put("hasData", it.asset.hasData).put("updatedAt", it.asset.updatedAt)
                    .put("chunks", it.asset.chunks).put("store", it.store),
            )
            sp().edit().putString("catalog", arr.toString()).apply()
        } catch (e: Exception) {
        }
    }

    /** Hapus cache katalog di perangkat (dipakai kalau RTDB sudah jadi sumber utama). */
    fun bersihkanCache() {
        try { sp().edit().remove("catalog").apply() } catch (e: Exception) { }
    }

    private fun loadDisk() {
        if (diskLoaded) return
        diskLoaded = true
        try {
            val arr = org.json.JSONArray(sp().getString("catalog", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getString("id")
                items[id] = CatalogItem(
                    id, o.getString("slot"), o.getString("name"),
                    o.optLong("price"), o.optLong("days", 7L).coerceAtLeast(1L), o.optLong("order"),
                    VipAsset(
                        0, "st_$id", kindAset(o.optString("kind", "image"), o.optString("url")), o.optString("url"),
                        o.optBoolean("hasData"), o.optLong("updatedAt"), o.optInt("chunks"),
                    ),
                    store = o.optBoolean("store", true),
                )
            }
        } catch (e: Exception) {
        }
    }

    fun start(force: Boolean = false) {
        loadDisk()
        if (reg != null && !force) return
        reg?.remove()
        rtdbReg?.remove()
        // REALTIME DATABASE (utama): node vipCfg/{store_id}.
        // ID custom yang sudah dibeli (terdaftar di uidCustom) tidak dijual lagi.
        try {
            Rtdb.listen(Rtdb.ref("uidCustom")) { snap ->
                // Selisih saja, tanpa clear(): tidak ada jeda kosong yang membuat
                // layar menghitung ulang.
                val baru = HashMap<String, String>()
                for (c in snap.children) {
                    val nomor = c.key.orEmpty()
                    if (nomor.isNotBlank()) baru[nomor] = c.child("uid").getValue(String::class.java).orEmpty()
                }
                for (k in idTerpakai.keys.toList()) if (!baru.containsKey(k)) idTerpakai.remove(k)
                for ((k, v) in baru) if (idTerpakai[k] != v) idTerpakai[k] = v
            }
        } catch (e: Exception) { }
        rtdbReg = Rtdb.listen(Rtdb.ref("vipCfg"), onBatal = { jadwalUlangKatalog() }) { snap ->
            rtdbMap.clear()
            for (c in snap.children) {
                val id = c.child("id").getValue(String::class.java) ?: continue
                // Aset VIP (meta) bukan item tas. Item store=false adalah kiriman
                // panel langsung ke satu akun: tidak dijual, tapi tetap harus
                // muncul di tas pemiliknya.
                if (c.child("meta").getValue(Boolean::class.java) == true) continue
                // Tanpa field store, anggap dijual (sama seperti Firestore), supaya
                // item lama tidak hilang dari Store hanya karena field kurang.
                val dijual = if (c.hasChild("store"))
                    c.child("store").getValue(Boolean::class.java) == true else true
                val slot = c.child("slot").getValue(String::class.java) ?: continue
                val urlKatalog = c.child("url").getValue(String::class.java) ?: ""
                val asset = VipAsset(
                    0, "st_$id",
                    kindAset(c.child("kind").getValue(String::class.java) ?: "image", urlKatalog),
                    urlKatalog,
                    c.child("hasData").getValue(Boolean::class.java) ?: false,
                    c.child("updatedAt").getValue(Long::class.java) ?: 0L,
                    (c.child("chunks").getValue(Long::class.java) ?: 0L).toInt(),
                    c.child("poster").getValue(String::class.java) ?: "",
                )
                rtdbMap[id] = CatalogItem(
                    id, slot,
                    c.child("name").getValue(String::class.java) ?: id,
                    c.child("price").getValue(Long::class.java) ?: 0L,
                    (c.child("days").getValue(Long::class.java) ?: 7L).coerceAtLeast(1L),
                    c.child("order").getValue(Long::class.java) ?: 0L,
                    asset,
                    c.child("targetUid").getValue(String::class.java) ?: "",
                    c.child("customId").getValue(String::class.java) ?: "",
                    dijual,
                )
            }
            rtdbSiap = true
            apply()
            cekAsetMati()
        }
        // FIRESTORE (warisan lama): dimuat SEKALI per buka app, bukan listener
        // realtime, supaya hemat kuota baca harian Firestore.
        kotlinx.coroutines.GlobalScope.launch {
            try {
                val snap = kotlinx.coroutines.withTimeoutOrNull(6000L) {
                    FirebaseFirestore.getInstance().collection("vipConfig")
                        .get().await()
                }
                if (snap != null) {
                    val fresh = HashMap<String, CatalogItem>()
                    for (d in snap.documents) {
                        val id = d.getString("id") ?: continue
                        val slot = d.getString("slot") ?: continue
                        // Aset VIP (meta=true, id vip_<tier>_<slot>) BUKAN item toko:
                        // dipakai otomatis oleh tier VIP dan tampil di Item VIP saja.
                        if (d.getBoolean("meta") == true || id.matches(Regex("^vip_\\d+_.*"))) continue
                        val urlFs = d.getString("url") ?: ""
                        val asset = VipAsset(
                            0, "st_$id",
                            kindAset(d.getString("kind") ?: "image", urlFs),
                            urlFs,
                            d.getBoolean("hasData") ?: false,
                            d.getLong("updatedAt") ?: 0L,
                            (d.getLong("chunks") ?: 0L).toInt(),
                            d.getString("poster") ?: "",
                        )
                        fresh[id] = CatalogItem(
                            id, slot,
                            d.getString("name") ?: id,
                            d.getLong("price") ?: 0L,
                            (d.getLong("days") ?: 7L).coerceAtLeast(1L),
                            d.getLong("order") ?: 0L,
                            asset,
                            d.getString("targetUid") ?: "",
                            d.getString("customId") ?: "",
                            d.getBoolean("store") ?: true,
                        )
                    }
                    fsMap.clear()
                    fsMap.putAll(fresh)
                    apply()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
            } catch (e: Exception) {
                QuotaGuard.handle(e)
            }
        }
    }

    /** [uidPemakai] mengisi ID angka akun yang sedang melihat store, sehingga
     *  item Unique ID yang dikunci ke akun lain tidak ikut tampil. */
    /** Aset pertama yang layak dipakai untuk satu slot (cadangan tampilan). */
    fun firstAsset(slot: String): VipAsset? {
        val dariRtdb = rtdbMap.values.firstOrNull {
            it.slot == slot && (it.asset.url.isNotBlank() || it.asset.poster.isNotBlank())
        }
        if (dariRtdb != null) return dariRtdb.asset
        return items.values.firstOrNull {
            it.slot == slot && (it.asset.url.isNotBlank() || it.asset.poster.isNotBlank())
        }?.asset
    }

    fun bySlot(slot: String, uidPemakai: String? = null): List<CatalogItem> =
        items.values
            .filter { it.store }
            .filter { it.slot == slot }
            .filter { it.targetUid.isBlank() || it.targetUid == uidPemakai }
            // Item ID custom hilang dari Store begitu sudah dibeli akun lain.
            .filter { it.customId.isBlank() || idTerpakai[it.customId].isNullOrBlank() }
            // Item yang gambarnya sudah mati (file dihapus di Cloudinary) tidak dijual lagi.
            .filter { !idMati.containsKey(it.id) }
            .sortedWith(compareBy<CatalogItem>({ it.order }, { it.name }))

    /** Nomor ID custom sudah dipakai akun lain? */
    fun idSudahDipakai(customId: String): Boolean =
        customId.isNotBlank() && !idTerpakai[customId].isNullOrBlank()

    /** Aset semua item Store (untuk pemanas aset), tanpa memicu pengambilan satuan. */
    fun semuaAset(): List<VipAsset> =
        (items.values + rtdbMap.values).map { it.asset }

    fun find(itemId: String?): CatalogItem? {
        if (itemId.isNullOrBlank()) return null
        // Item baru selalu berawalan sx_, tetapi item kiriman panel versi lama
        // tersimpan tanpa awalan (mis. "lnc_xxx"). Keduanya harus dikenali,
        // kalau tidak bingkai kiriman panel tidak dipakai dan yang tampil
        // malah bingkai VIP bawaan user.
        val kunci = if (itemId.startsWith("sx_")) listOf(itemId.removePrefix("sx_")) else listOf(itemId, "sx_$itemId")
        for (key in kunci) {
            items[key]?.let { return it }
            rtdbMap[key]?.let { return it }
        }
        ambilSatu(kunci.first())
        return null
    }

    /* ---- Jaring pengaman kalau katalog belum termuat ---- */
    private val dicoba = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    @Volatile private var ulangKe = 0

    /** Listener katalog ditolak (biasanya karena dipasang sebelum login) -> pasang ulang. */
    private fun jadwalUlangKatalog() {
        if (ulangKe >= 10 || rtdbSiap) return
        ulangKe++
        kotlinx.coroutines.GlobalScope.launch {
            kotlinx.coroutines.delay(2500L)
            try {
                rtdbReg?.remove()
                rtdbReg = null
                start(force = true)
            } catch (t: Throwable) { }
        }
    }

    /** Ambil satu catatan item langsung dari Realtime Database.
     *  Dipakai saat item sudah ada di tas user tapi katalog belum memuatnya
     *  (mis. lencana yang baru dikirim panel), supaya gambarnya tetap tampil. */
    private fun ambilSatu(key: String) {
        if (key.length < 6) return
        if (dicoba.putIfAbsent(key, true) != null) return
        var reg: Reg? = null
        reg = Rtdb.listen(Rtdb.ref("vipCfg/store_$key"), onBatal = { }) { c ->
            try {
                val url = c.child("url").getValue(String::class.java) ?: ""
                val hasData = c.child("hasData").getValue(Boolean::class.java) ?: false
                if (url.isNotBlank() || hasData) {
                    val id = c.child("id").getValue(String::class.java) ?: key
                    val asset = VipAsset(
                        0, "st_$id",
                        kindAset(c.child("kind").getValue(String::class.java) ?: "image", url),
                        url, hasData,
                        c.child("updatedAt").getValue(Long::class.java) ?: 0L,
                        (c.child("chunks").getValue(Long::class.java) ?: 0L).toInt(),
                    )
                    items[id] = CatalogItem(
                        id,
                        c.child("slot").getValue(String::class.java) ?: "badge",
                        c.child("name").getValue(String::class.java) ?: id,
                        c.child("price").getValue(Long::class.java) ?: 0L,
                        (c.child("days").getValue(Long::class.java) ?: 7L).coerceAtLeast(1L),
                        c.child("order").getValue(Long::class.java) ?: 0L,
                        asset,
                        c.child("targetUid").getValue(String::class.java) ?: "",
                        c.child("customId").getValue(String::class.java) ?: "",
                    )
                }
            } finally {
                try { reg?.remove() } catch (t: Throwable) { }
            }
        }
    }
}

/** Aset bingkai yang harus dipasang di avatar: item store (sx_) dulu, lalu bingkai VIP. */
/** Nilai slot frame yang berarti pemain sengaja tidak memakai bingkai apa pun. */
const val TANPA_BINGKAI = "none"

fun frameAssetOf(frameId: String?, vip: Int, until: Long): VipAsset? {
    // Bingkai dilepas dengan sengaja: jangan jatuh ke bingkai VIP otomatis.
    if (frameId == TANPA_BINGKAI) return null
    // TIDAK memilih bingkai berarti benar-benar polos. Dulu VIP yang masih aktif
    // otomatis dipasangi bingkai VIP, jadi user yang tidak memakai bingkai tetap
    // terlihat memakai bingkai. Sekarang bingkai hanya tampil kalau dipilih.
    if (frameId.isNullOrBlank()) return null
    // Bingkai yang dipakai user MENANG. Dulu yang dicek hanya id berawalan sx_,
    // jadi bingkai kiriman panel terlewat dan bingkai VIP yang tampil.
    StoreCatalog.find(frameId)?.asset?.let { return it }
    // Bingkai VIP/SVIP bawaan tidak dipasang sendiri lagi. Dulu id vipf_N/svf_N
    // otomatis dipasang oleh sistem saat VIP aktif, jadi user yang tidak memakai
    // bingkai tetap terlihat memakai bingkai. Sekarang bingkai hanya yang dipilih
    // dari Store atau panel.
    return null
}

@Composable
fun FrameOverlay(a: VipAsset, size: Dp, diam: Boolean = false) {
    key(a.updatedAt) {
        if (diam) BingkaiDiam(a, Modifier.requiredSize(size))
        else VipMedia(a, Modifier.requiredSize(size), loop = true)
    }
}

/**
 * Bingkai versi DIAM untuk kursi mic.
 *
 * Contoh room ZEGOCLOUD terasa ringan karena tiap kursi hanya menampilkan satu
 * foto. Di Viza, bingkai berjenis SVGA/MP4 diputar berulang di tiap kursi, jadi
 * sepuluh kursi berarti sepuluh pemutar animasi yang jalan terus. Di kursi,
 * bingkai sekarang hanya gambar diam (poster, atau satu kali putar lalu berhenti),
 * sedangkan animasi penuh tetap dipakai di layar profil dan pratinjau.
 */
@Composable
fun BingkaiDiam(a: VipAsset, modifier: Modifier) {
    // Poster dipakai kalau ada (gambar diam seketika). Kalau tidak ada, animasi
    // diputar SATU kali lalu berhenti, jadi tidak ada decoder yang jalan terus di
    // sepuluh kursi sekaligus.
    VipMediaSafe(
        a, modifier, loop = false, diam = true,
        fallback = { VipMedia(a, modifier, loop = false) },
    )
}

/** Efek masuk untuk satu pesan "masuk kamar": item store yang dipakai dulu, lalu efek VIP. */
fun entryAssetOf(m: RoomMsg): VipAsset? {
    // "none" = efek masuk sengaja dilepas: tidak ada efek sama sekali, termasuk
    // tidak boleh memakai efek VIP sebagai pengganti.
    if (m.entry == TANPA_BINGKAI) return null
    // Item store (sx_) yang dipakai user HARUS menang:
    // jangan fallback ke efek VIP default kalau katalog belum termuat,
    // biarkan pemanggil mencoba lagi (mencegah efek masuk "beda-beda").
    if (m.entry.startsWith("sx_")) return StoreCatalog.find(m.entry)?.asset
    // Efek masuk SVIP (sve_N) memakai aset VIP N.
    if (m.entry.startsWith("sve_")) {
        val t = m.entry.removePrefix("sve_").toIntOrNull() ?: 0
        return if (t in 1..9) VipAssets.get(t, "entry") ?: entryAssetCadangan(t) else null
    }
    // Efek masuk VIP bawaan (vipe_N). Dulu id ini tidak dikenali sama sekali,
    // jadi user yang memasang efek masuk VIP tidak melihat apa pun saat masuk
    // room. Sekarang asetnya diambil dari tier N; kalau berkas tier itu belum
    // diisi di panel, dipakai efek masuk lain yang tersedia supaya tetap tampil.
    if (m.entry.startsWith("vipe_")) {
        val t = m.entry.removePrefix("vipe_").toIntOrNull() ?: 0
        return VipAssets.get(t, "entry") ?: entryAssetCadangan(t)
    }
    if (m.vip in 1..9) VipAssets.get(m.vip, "entry")?.let { return it }
    // Cadangan: pesan yang hanya membawa id banner (mis. "vipbn_1" / "svbn_1")
    // tetap memakai efek masuk tingkat yang sama, supaya efek masuk tidak hilang
    // hanya karena slot efek masuk belum dipakai.
    val tier = when {
        m.banner.startsWith("vipbn_") || m.banner.startsWith("svbn_") ->
            m.banner.substringAfterLast("_").toIntOrNull() ?: 0
        else -> 0
    }
    return if (tier in 1..9) VipAssets.get(tier, "entry") else null
}

/**
 * Ikon lencana: gambar/svga dari store, atau emoji untuk lencana bawaan.
 * Tinggi selalu 'size', lebar otomatis mengikuti rasio file asli,
 * jadi lencana panjang (mis. SVIP9) tampil utuh tanpa mengecil tergencet.
 */
/**
 * ID unik (slot "uid") yang sedang dipakai: tingginya sama seperti teks ID
 * bawaan, lebarnya mengikuti rasio gambar sehingga pas di semua ukuran HP.
 */
@Composable
fun UidUnikId(a: VipAsset, tinggi: Dp = 20.dp) {
    var ratio by remember(a.n, a.slot, a.updatedAt) { mutableStateOf(rasioTersimpan(a) ?: 3f) }
    val ctx = LocalContext.current
    LaunchedEffect(a.n, a.slot, a.updatedAt) {
        if (rasioTersimpan(a) == null) ratio = runCatching { measureAssetRatio(ctx, a) }.getOrNull() ?: 3f
    }
    VipMedia(a, Modifier.height(tinggi).width((tinggi.value * ratio).dp), loop = true)
}

@Composable
fun StoreBadgeIcon(item: StoreItem, size: Dp = 24.dp, diam: Boolean = false) {
    val a = item.asset
    if (a == null) {
        Text(item.emoji, fontSize = (size.value * 0.82f).sp)
        return
    }
    
    val ctx = LocalContext.current
    // Ukuran diambil dari bagian gambar yang terlihat. Lencana GIF sering
    // diekspor di kanvas persegi dengan ruang kosong di sekelilingnya, jadi
    // tanpa dipangkas dulu tampilannya jadi kecil dibanding lencana PNG.
    var isi by remember(a.n, a.slot, a.updatedAt) { mutableStateOf(isiTersimpan(a)) }
    LaunchedEffect(a.n, a.slot, a.updatedAt) {
        if (isi == null) isi = runCatching { measureIsi(ctx, a) }.getOrNull()
    }
    val u = isi
    if (u == null) {
        var ratio by remember(a.n, a.slot, a.updatedAt) { mutableStateOf(rasioTersimpan(a) ?: 2.5f) }
        LaunchedEffect(a.n, a.slot, a.updatedAt) {
            if (rasioTersimpan(a) == null) ratio = runCatching { measureAssetRatio(ctx, a) }.getOrNull() ?: 2.5f
        }
        if (diam) VipMediaSafe(a, Modifier.height(size).width((size.value * ratio).dp), loop = false, diam = true,
            fallback = { VipMedia(a, Modifier.height(size).width((size.value * ratio).dp), loop = false) })
        else VipMedia(a, Modifier.height(size).width((size.value * ratio).dp), loop = true)
    } else {
        Box(
            Modifier.height(size).width((size.value * u.ratio).dp).clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            val modBadge = Modifier.fillMaxSize().graphicsLayer {
                scaleX = u.skala
                scaleY = u.skala
            }
            if (diam) VipMediaSafe(a, modBadge, loop = false, diam = true,
                fallback = { VipMedia(a, modBadge, loop = false) })
            else VipMedia(a, modBadge, loop = true)
        }
    }
}

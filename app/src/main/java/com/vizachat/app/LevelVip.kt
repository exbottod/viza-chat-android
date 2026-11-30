package com.vizachat.app

// PERSIST_PUB

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow

// =====================================================================
//  LEVEL 1-250
// =====================================================================

const val MAX_LEVEL = 250
private const val LV39_EXP = 3_932_550_000.0   // sesuai foto: Lv.39 butuh 3.932.550.000 exp
const val LEVEL_REWARD_PER_LV = 243_000L        // Lv.40 -> 9.720.000 koin (sesuai foto)

/** Total exp yang dibutuhkan untuk MENCAPAI level n. Ubah rumus ini kalau mau tabel sendiri. */
fun expForLevel(n: Int): Long =
    if (n <= 1) 0L else Math.round(LV39_EXP * (n / 39.0).pow(2.5) / 10000.0) * 10000L

fun levelFromExp(exp: Long): Int {
    var l = 1
    while (l < MAX_LEVEL && exp >= expForLevel(l + 1)) l++
    return l
}

private val LV_COLORS = listOf(
    0xFF78909C, 0xFF26C6DA, 0xFF9CCC65, 0xFF8E44E8, 0xFFC13BE0,
    0xFFFF9800, 0xFFEF5350, 0xFFFFC107, 0xFFFF4081, 0xFF7C4DFF,
)

fun levelBrush(level: Int): Brush {
    val c = Color(LV_COLORS[(level / 10) % LV_COLORS.size])
    return Brush.horizontalGradient(listOf(c, lerp(c, Color(0xFFB04CFF), 0.45f)))
}

// =====================================================================
//  VIP 1-9
// =====================================================================

const val VIP_DAYS = 30L
private var VIP_PRICES = listOf(
    500_000L, 1_500_000L, 3_000_000L, 6_000_000L, 12_000_000L,
    25_000_000L, 50_000_000L, 100_000_000L, 250_000_000L,
)
private val VIP_COLORS = listOf(
    0xFFD2874A, 0xFFB0BEC5, 0xFFFFC107, 0xFF2ECC71, 0xFF3D8BFF,
    0xFF9B59F5, 0xFFE91E8C, 0xFFE53935, 0xFFFF9800,
)

/** Penanda perubahan harga supaya layar VIP digambar ulang setelah harga baru tiba. */
private val hargaVipVersi = androidx.compose.runtime.mutableStateOf(0)

fun vipPrice(n: Int): Long {
    hargaVipVersi.value // dibaca agar layar ikut berubah saat harga baru diambil dari server
    return VIP_PRICES[(n - 1).coerceIn(0, 8)]
}

/**
 * Ambil harga VIP terbaru dari server dompet. Harga diatur dari panel developer,
 * jadi harga bisa berubah tanpa build APK baru. Kalau server belum menjawab,
 * harga bawaan di atas yang dipakai.
 */
fun segarkanHargaVip() {
    try {
        val c = (java.net.URL("https://viza.43-156-99-4.sslip.io/vip-harga").openConnection()
            as java.net.HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
        }
        if (c.responseCode !in 200..299) return
        val teks = c.inputStream.bufferedReader().use { it.readText() }
        val arr = org.json.JSONObject(teks).optJSONArray("harga") ?: return
        if (arr.length() == 9) {
            VIP_PRICES = (0 until 9).map { i -> arr.optLong(i, VIP_PRICES[i]) }
            hargaVipVersi.value = hargaVipVersi.value + 1
        }
    } catch (e: Exception) { /* pakai harga bawaan */ }
}
fun vipColor(n: Int): Color = Color(VIP_COLORS[(n - 1).coerceIn(0, 8)])
fun vipActive(vip: Int, until: Long): Boolean = vip in 1..9 && until > System.currentTimeMillis()
fun vipBoostPercent(vip: Int): Int = 5 * vip

// =====================================================================
//  STORE / MY ITEM
// =====================================================================

data class StoreItem(
    val id: String,
    val slot: String,        // frame | bubble | badge | title
    val name: String,
    val emoji: String,
    val price: Long,
    val days: Long,
    val color: Color,
    val vip: Int = 0,        // > 0 = item eksklusif dari VIP (tidak dijual di store)
    val asset: VipAsset? = null,
)

val STORE_ITEMS = listOf(
    StoreItem("frame_gold", "frame", "Bingkai Emas", "⭕", 300_000, 7, Color(0xFFFFC107)),
    StoreItem("frame_aqua", "frame", "Bingkai Aqua", "⭕", 300_000, 7, Color(0xFF26C6DA)),
    StoreItem("frame_rose", "frame", "Bingkai Rose", "⭕", 500_000, 30, Color(0xFFFF4081)),
    StoreItem("frame_violet", "frame", "Bingkai Violet", "⭕", 500_000, 30, Color(0xFF9B59F5)),
    StoreItem("bubble_blue", "bubble", "Gelembung Biru", "💬", 200_000, 7, Color(0xFF3D8BFF)),
    StoreItem("bubble_green", "bubble", "Gelembung Hijau", "💬", 200_000, 7, Color(0xFF2ECC71)),
    StoreItem("bubble_pink", "bubble", "Gelembung Pink", "💬", 400_000, 30, Color(0xFFFF6FA5)),
    StoreItem("bubble_purple", "bubble", "Gelembung Ungu", "💬", 400_000, 30, Color(0xFF8E44E8)),
)

/** Nama item sesuai yang ditulis di panel developer, plus nomor ID untuk item Unique ID. */
private fun namaItem(item: StoreItem): String {
    val nomor = if (item.id.startsWith("sx_")) StoreCatalog.find(item.id)?.customId.orEmpty() else ""
    return if (nomor.isNotBlank()) "${item.name} \u00b7 ID $nomor" else item.name
}

fun vipItems(n: Int) = listOf(
    StoreItem("vipt_$n", "title", "Gelar VIP$n", "🏅", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("vipf_$n", "frame", "Bingkai eksklusif VIP$n", "⭕", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("vipb_$n", "bubble", "Gelembung obrolan VIP$n", "💬", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("vipe_$n", "entry", "Efek masuk VIP$n", "✨", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("vipbn_$n", "banner", "Banner efek masuk VIP$n", "🚩", 0, VIP_DAYS, vipColor(n), n),
)

fun svipItems(n: Int) = listOf(
    StoreItem("svf_$n", "frame", "Bingkai eksklusif SVIP$n", "\u2B55", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("sve_$n", "entry", "Efek masuk SVIP$n", "\u2728", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("svbn_$n", "banner", "Banner efek masuk SVIP$n", "\uD83D\uDEA9", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("svb_$n", "bubble", "Gelembung obrolan SVIP$n", "\uD83D\uDCAC", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("svbd_$n", "badge", "Lencana SVIP$n", "\uD83D\uDC51", 0, VIP_DAYS, vipColor(n), n),
    StoreItem("svm_$n", "medal", "Medal SVIP$n", "\uD83E\uDD48", 0, VIP_DAYS, vipColor(n), n),
)

private val ALL_ITEMS: List<StoreItem> by lazy { STORE_ITEMS + (1..9).flatMap { vipItems(it) } + (1..9).flatMap { svipItems(it) } }

/** Slot aset di panel admin (vipCfg/{n}_{slot}) untuk item bawaan VIP/SVIP. */
private fun vipAssetSlot(id: String, fallback: String): String = when {
    id.startsWith("vipt_") -> "title"
    id.startsWith("vipf_") -> "frame"
    id.startsWith("vipb_") -> "bubble"
    id.startsWith("vipe_") -> "entry"
    id.startsWith("vipbn_") -> "banner"
    id.startsWith("svm_") -> "medal"
    id.startsWith("svf_") -> "frame"
    id.startsWith("sve_") -> "entry"
    id.startsWith("svbn_") -> "banner"
    id.startsWith("svb_") -> "bubble"
    id.startsWith("svbd_") -> "badge"
    else -> fallback
}

fun findItem(id: String?): StoreItem? {
    if (id.isNullOrBlank()) return null
    // Item katalog (sx_) dan item kiriman panel versi lama (tanpa awalan) sama-sama
    // harus tampil di My Item, supaya lencana/bingkai kiriman tidak hilang dari tas.
    StoreCatalog.find(id)?.toStoreItem()?.let { return it }
    if (id.startsWith("sx_")) return null
    val base = ALL_ITEMS.firstOrNull { it.id == id } ?: return null
    // FIX: item bawaan VIP/SVIP sebelumnya selalu tanpa aset, jadi medali muncul
    // sebagai emoji. Sekarang aset hasil upload panel admin dipakai kalau ada.
    val n = base.vip ?: return base
    val a = VipAssets.get(n, vipAssetSlot(id, base.slot)) ?: return base
    return base.copy(asset = a)
}

/** Lencana dimatikan dulu: gambarnya belum bisa tampil benar di tas user. */
const val LENCANA_AKTIF = true

fun activeEquip(w: Wallet, slot: String): String {
    if (slot == "badge" && !LENCANA_AKTIF) return ""
    val raw = w.equip[slot].orEmpty()
    // Lencana bisa dipakai lebih dari satu sekaligus: equip["badge"] menyimpan
    // daftar id dipisah koma (sama seperti medali). Dulu satu slot hanya bisa
    // menampung satu id, jadi memasang lencana kedua otomatis melepas yang lama.
    if (slot == "badge") {
        val now = System.currentTimeMillis()
        // Aturan sama dengan medali: lencana kiriman panel (sx_) dan item bawaan VIP
        // tetap sah walau catatan inv-nya belum sinkron, supaya lencana yang sudah
        // dipasang tidak hilang dari typing bar, sheet, dan profil orang lain.
        return medalIdList(raw).filter { id ->
            val exp = w.inv[id]
            when {
                exp != null -> exp > now
                id.startsWith("sx_") || id.startsWith("svbd_") -> true
                else -> findItem(id) != null
            }
        }.joinToString(",")
    }
    val id = raw
    if (id.isBlank()) return ""
    // Penanda "sengaja tanpa bingkai": dipertahankan apa adanya supaya bingkai VIP
    // tidak otomatis menggantikan saat bingkai dilepas, termasuk di profil orang lain.
    if (slot == "frame" && id == TANPA_BINGKAI) return id
    val exp = w.inv[id]
    // Ada catatan masa aktif: ikuti catatan itu.
    if (exp != null) return if (exp > System.currentTimeMillis()) id else ""
    // Item kiriman panel (sx_) tersimpan di pub/{uid}/svipInv, bukan di dompet,
    // dan baru masuk ke inv setelah listener RTDB menyala. Tanpa ini bingkai
    // kiriman dianggap "tidak dimiliki" lalu yang tampil malah bingkai VIP.
    // Item Store tidak terkena karena sudah tercatat di inv.
    // Tidak menunggu katalog termuat: id sx_ yang sudah dipasang tetap dipakai,
    // aset digambar begitu katalog siap.
    return if (id.startsWith("sx_")) id else ""
}

/**
 * Item yang dipakai untuk efek masuk kamar. Kalau slot masih kosong (mis. pemilik
 * SVIP yang belum pernah menekan "Pakai"), pakai item tertinggi yang dimiliki
 * supaya banner dan efek masuk tetap tampil seperti yang diharapkan.
 */
fun fallbackEquip(w: Wallet, slot: String): String {
    val cur = activeEquip(w, slot)
    // "none" = sengaja dilepas. Jangan dicarikan pengganti dari isi tas.
    if (cur == TANPA_BINGKAI) return TANPA_BINGKAI
    if (cur.isNotBlank()) return cur
    // Efek masuk: kosong berarti memang tidak memakai efek. Jangan dicarikan
    // pengganti dari isi tas, karena itu membuat efek muncul tanpa dipilih.
    if (slot == "entry") return ""
    val awalan = if (slot == "banner") listOf("svbn_", "vipbn_") else listOf("sve_", "vipe_")
    val now = System.currentTimeMillis()
    return w.inv.filter { it.value > now && awalan.any { p -> it.key.startsWith(p) } }
        .maxByOrNull { it.key.substringAfterLast("_").toIntOrNull() ?: 0 }
        ?.key.orEmpty()
}

/** Item ini sedang dipakai? Lencana dicek satu per satu karena bisa banyak. */
private fun itemTerpakai(w: Wallet, slot: String, id: String): Boolean =
    if (slot == "badge") medalIdList(w.equip["badge"]).contains(id) else w.equip[slot] == id

/** Nilai equip baru setelah tombol Pakai/Lepas ditekan. */
private fun equipBaru(w: Wallet, slot: String, id: String): String {
    // Melepas bingkai menyimpan penanda tegas, bukan kosong: kosong berarti "belum
    // memilih" dan dulu membuat bingkai VIP muncul sendiri.
    // Bingkai, efek masuk, dan banner: melepas menyimpan penanda tegas "none".
    // Dulu hanya bingkai yang punya penanda, jadi efek masuk yang sudah dilepas
    // diisi lagi oleh efek VIP atau efek cadangan dan seolah tidak pernah lepas.
    if (slot == "frame" || slot == "entry" || slot == "banner") {
        return if (itemTerpakai(w, slot, id)) TANPA_BINGKAI else id
    }
    if (slot != "badge") return if (itemTerpakai(w, slot, id)) "" else id
    val kini = medalIdList(w.equip["badge"])
    val baru = if (kini.contains(id)) kini - id else kini + id
    return baru.joinToString(",")
}


fun frameBrush(id: String?): Brush {
    val c = findItem(id)?.color
    return if (c == null) Brush.sweepGradient(listOf(GoldLight, Gold, GoldDark, Gold, GoldLight))
    else Brush.sweepGradient(listOf(c, Color.White, c, c.copy(alpha = 0.6f), c))
}

fun bubbleColor(id: String?): Color =
    findItem(id)?.color?.copy(alpha = 0.6f) ?: Color(0x66000000)

// =====================================================================
//  DATA: parse wallet, repo, sinkron ke profil publik
// =====================================================================

fun parseWallet(s: DocumentSnapshot?): Wallet {
    if (s == null) return Wallet()
    val inv = (s.get("inv") as? Map<*, *>)?.mapNotNull { (k, v) ->
        val n = (v as? Number)?.toLong()
        if (k is String && n != null) k to n else null
    }?.toMap() ?: emptyMap()
    val eq = (s.get("equip") as? Map<*, *>)?.mapNotNull { (k, v) ->
        if (k is String && v is String) k to v else null
    }?.toMap() ?: emptyMap()
    return Wallet(
        coins = s.getLong("coins") ?: 0L,
        diamonds = s.getLong("diamonds") ?: 0L,
        exp = s.getLong("exp") ?: 0L,
        vip = (s.getLong("vip") ?: 0L).toInt(),
        vipUntil = s.getLong("vipUntil") ?: 0L,
        inv = inv,
        equip = eq,
        lvClaimed = s.getLong("lvClaimed") ?: 0L,
    )
}

object LvRepo {
    /**
     * Semua operasi store (beli VIP, beli item, pasang, klaim level) kini
     * dieksekusi Supabase lewat Edge Function wallet-api: saldo dicek dan
     * dipotong secara atomik di server, Firestore tidak lagi disentuh.
     */

    /** Beli / perpanjang / upgrade VIP. Harga VIP diverifikasi di server. */
    suspend fun buyVip(uid: String, tier: Int): String? {
        val r = SupaRepo.buyVip(uid, tier)
        r.wallet?.let { WalletRepo.emitBackup(uid, it) }
        return r.error
    }

    /** Beli / perpanjang item store (lencana, frame, gelembung, dsb). */
    suspend fun buyItem(uid: String, item: StoreItem): String? {
        // ID custom yang sudah dibeli akun lain tidak boleh dibeli lagi.
        val nomor = StoreCatalog.find(item.id)?.customId.orEmpty()
        if (nomor.isNotBlank() && StoreCatalog.idSudahDipakai(nomor)) return "ID $nomor sudah dibeli akun lain"
        val r = SupaRepo.buyItem(uid, item)
        r.wallet?.let { WalletRepo.emitBackup(uid, it) }
        // Unique ID: langsung didaftarkan begitu dibeli, jadi item itu hilang dari
        // Store saat itu juga dan tidak bisa dibeli orang lain.
        if (r.error == null && nomor.isNotBlank()) {
            UidAlias.klaim(nomor, uid, item.id)
        }
        return r.error
    }

    /** Pasang / lepas item ke slot (frame, bubble, badge, entry, banner, medals, ...). */
    suspend fun equip(uid: String, slot: String, id: String): String? {
        // ID custom (Unique ID): nomornya didaftarkan supaya bisa dicari di app.
        if (slot == "uid") {
            if (id.isBlank()) {
                UidAlias.lepas(uid)
            } else {
                val nomor = StoreCatalog.find(id)?.customId.orEmpty()
                val salah = if (nomor.isBlank()) null else UidAlias.klaim(nomor, uid, id)
                if (salah != null) return salah
            }
        }
        val r = SupaRepo.equip(uid, slot, id)
        r.wallet?.let { WalletRepo.emitBackup(uid, it) }
        // Lencana/medal/frame yang baru dipasang langsung dikirim ke profil
        // publik (RTDB) supaya orang lain melihatnya dalam hitungan detik.
        if (r.error == null) r.wallet?.let { PublicSync.pushFast(uid, it, profil = false) }
        return r.error
    }

    /** Klaim hadiah level (server menghitung level dari exp, reward tak bisa dimanipulasi). */
    suspend fun claimLevel(uid: String): String? {
        val r = SupaRepo.claimLevel(uid)
        r.wallet?.let { WalletRepo.emitBackup(uid, it) }
        return r.error
    }

    /** Lengkapi item VIP yang belum masuk My Item kalau ada yang hilang. */
    suspend fun backfillVip(uid: String, w: Wallet) {
        if (!vipActive(w.vip, w.vipUntil)) return
        val r = SupaRepo.backfillVip(uid)
        r.wallet?.let { WalletRepo.emitBackup(uid, it) }
    }
}

/** Salin exp, VIP & item yang dipakai ke userIds/{id} supaya pemain lain bisa melihatnya. */

// =====================================================================
//  KOMPONEN KECIL (dipakai profil, chat room, sheet profil)
// =====================================================================

private fun fmtDate(ms: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(ms))

private fun daysLeft(ms: Long): Long =
    ((ms - System.currentTimeMillis()) / 86_400_000L + 1).coerceAtLeast(1L)

@Composable
fun VipTagText(n: Int, modifier: Modifier = Modifier) {
    val c = vipColor(n)
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(c, lerp(c, Color.Black, 0.35f))))
            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) { Text(tr("👑 VIP$n"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold) }
}

/** Lencana di bawah level & nama: VIP otomatis + lencana store yang dipakai. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun BadgeRow(
    vip: Int,
    until: Long,
    badge: String,
    modifier: Modifier = Modifier,
    rataKiri: Boolean = false,
) {
    if (!LENCANA_AKTIF) return
    val on = vipActive(vip, until)
    val daftar = medalIdList(badge).mapNotNull { findItem(it) }
    if (!on && daftar.isEmpty()) return
    // Dibungkus dan rata tengah: kalau lencana banyak, barisannya pindah baris
    // dan tidak terpotong ke tepi layar.
    androidx.compose.foundation.layout.FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(
            6.dp,
            if (rataKiri) Alignment.Start else Alignment.CenterHorizontally,
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (on) VipTag(vip)
        daftar.forEach { b ->
            Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { StoreBadgeIcon(b, 24.dp) }
        }
    }
}

@Composable
fun UserBadges(u: PublicUser?, modifier: Modifier = Modifier) {
    if (u == null) return
    BadgeRow(u.vip, u.vipUntil, u.badge, modifier)
}

@Composable
fun VipBanner(u: PublicUser) {
    val on = vipActive(u.vip, u.vipUntil)
    val c = if (on) vipColor(u.vip) else Color(0xFF3B2A0A)
    Box(
        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(lerp(c, Color.Black, 0.55f), Color(0xFF1A1206))))
            .border(1.dp, Gold.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (on) "VIP${u.vip}" else "VIP", color = GoldLight, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            if (on) Text(tr("👑 s/d ${fmtDate(u.vipUntil)}"), color = Color(0xFFE0E0E0), fontSize = 12.sp)
            else Text(tr("Belum VIP"), color = Color(0xFF9A9A9A), fontSize = 12.sp)
        }
    }
}

@Composable
private fun LvTopBar(title: String, onBack: () -> Unit) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp)) {
        Text(
            "‹", color = Color.White, fontSize = 38.sp,
            modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onBack).padding(horizontal = 18.dp),
        )
        Text(tr(title), color = Color.White, fontSize = 22.sp, modifier = Modifier.align(Alignment.Center))
        Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).size(30.dp).border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text("?", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun GoldPill(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) GoldBrush else Brush.horizontalGradient(listOf(Color(0xFF555555), Color(0xFF444444))))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(tr(text), color = if (enabled) Color.Black else Color(0xFFBBBBBB), fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
private fun OrnTitle(text: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text("❦", color = color, fontSize = 22.sp)
        Spacer(Modifier.width(12.dp))
        Text(tr(text), color = Color.White, fontSize = 22.sp)
        Spacer(Modifier.width(12.dp))
        Text("❦", color = color, fontSize = 22.sp)
    }
}


// =====================================================================
//  LAYAR LEVEL USER
// =====================================================================

@Composable
fun LevelScreen(user: UserProfile, profile: ProfileData, wallet: Wallet, uid: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val level = levelFromExp(wallet.exp)
    val maxed = level >= MAX_LEVEL
    val next = if (maxed) wallet.exp else expForLevel(level + 1)
    val need = (next - wallet.exp).coerceAtLeast(0L)
    val frac = if (maxed || next <= 0L) 1f else (wallet.exp.toDouble() / next.toDouble()).toFloat().coerceIn(0f, 1f)
    val claimable = level > wallet.lvClaimed
    val teal = Color(0xFF2FD6BC)
    val nick = profile.nickname.ifBlank { user.name }

    Box(
        Modifier.fillMaxSize().blockTouches()
            .background(Brush.verticalGradient(listOf(Color(0xFF0E7C70), Color(0xFF015A55), Color(0xFF003A39)))),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            LvTopBar("Level user", onBack)
            // ---- kartu profil + progres ----
            Box(
                Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF4FE8D0), Color(0xFF22B7A3))))
                    .border(2.dp, Color(0x6642F5DC), RoundedCornerShape(26.dp)).padding(16.dp),
            ) {
                // Icon level besar (lencana kustom) pengganti perisai emoji.
                LevelBadge(level, Modifier.align(Alignment.TopEnd), height = 62.dp)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarImage(user, profile, 62.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(nick, color = Color.White, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
                            Spacer(Modifier.height(4.dp))
                            LevelBadge(level)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50)).background(Color(0x44000000)).padding(horizontal = 14.dp, vertical = 3.dp)) {
                        Text(tr("${wallet.exp}/$next"), color = Color.White, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50)).background(Color(0x55006B63))) {
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color(0xFF0E8F7F)))
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(if (maxed) "MAX" else "Lv.${level + 1}", color = Color(0xFF0B6B5F), fontSize = 20.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        buildAnnotatedString {
                            append("Masih memerlukan ")
                            withStyle(SpanStyle(color = Color(0xFFFFF176))) { append(need.toString()) }
                            append(" nilai pengalaman untuk naik level.")
                        },
                        color = Color(0xFF0B3D38), fontSize = 15.sp,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            // ---- hadiah level berikutnya ----
            Column(
                Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0B8F83)).padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        buildAnnotatedString {
                            append("Mencapai ")
                            withStyle(SpanStyle(color = Color(0xFFFFF176))) { append("Lv.${(level + 1).coerceAtMost(MAX_LEVEL)}") }
                            append(" bisa mendapatkan")
                        },
                        color = Color.White, fontSize = 20.sp, modifier = Modifier.weight(1f),
                    )
                    Text(
                        tr("Pergi naikkan level ➜"), color = Color(0xFFFFF176), fontSize = 14.sp,
                        modifier = Modifier.clickable {
                            Toast.makeText(context, tr("Kirim gift di room untuk menambah exp (1 koin = 1 exp)"), Toast.LENGTH_LONG).show()
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x3322D6C0)).padding(10.dp)) {
                    Text(tr("Tingkat level paket hadiah"), color = Color.White, fontSize = 15.sp)
                    Text(tr("Bisa diambil ketika naik level."), color = Color(0xFFD7FFF8), fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        val nl = (level + 1).coerceAtMost(MAX_LEVEL)
                        listOf(
                            "🪙" to "only coin\nx${nl * LEVEL_REWARD_PER_LV}",
                            "🚗" to "Pond cart\nx7d",
                            "🔥" to "Phoenix Yuvi\nx7d",
                            "🐉" to "Fiery dragon\nx7d",
                        ).forEach { (e, t) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                Text(e, fontSize = 40.sp)
                                Text(t, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("🛡️" to "Ikon level", "✨" to "Approach show").forEach { (e, t) ->
                        Column(
                            Modifier.width(104.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x3322D6C0)).padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(e, fontSize = 40.sp)
                            Text(t, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                GoldPill(
                    if (claimable) "Klaim hadiah level (Lv.${wallet.lvClaimed + 1}–$level)" else "Hadiah level sudah diklaim",
                    enabled = claimable, modifier = Modifier.fillMaxWidth(),
                ) {
                    AppScope.scope.launch {
                        val err = LvRepo.claimLevel(uid)
                        Toast.makeText(context, err ?: "Hadiah level diklaim!", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            // ---- ikon level ----
            Spacer(Modifier.height(18.dp))
            OrnTitle("Ikon level", teal)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                for (g in 0..25) {
                    val lo = if (g == 0) 1 else g * 10
                    val label = when {
                        g == 0 -> "Lv.1~9"
                        g == 25 -> "Lv.250"
                        else -> "Lv.$lo~${lo + 9}"
                    }
                    val reached = level >= lo
                    Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(tr(label), color = if (reached) Color.White else Color(0xFF8FBDB8), fontSize = 15.sp)
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.size(12.dp).clip(CircleShape).background(if (reached) Color(0xFF2FE6D0) else Color(0xFF5E8F8A)))
                        Spacer(Modifier.height(10.dp))
                        LevelBadge(lo.coerceAtMost(MAX_LEVEL), height = 38.dp)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            OrnTitle("Tingkat level paket hadiah", teal)
            Text(
                tr("1. Setelah mencapai level yang ditentukan, hadiah koin bisa diambil lewat tombol Klaim.\n") +
                    "2. Exp didapat dari kirim gift di room: 1 koin = 1 exp. VIP aktif mendapat bonus exp.\n" +
                    "3. Level maksimum adalah $MAX_LEVEL.",
                color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 18.dp),
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}

// =====================================================================
//  LAYAR VIP 1-9
// =====================================================================

@Composable
fun VipScreen(uid: String, wallet: Wallet, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val active = vipActive(wallet.vip, wallet.vipUntil)
    var sel by remember { mutableStateOf(if (active) wallet.vip else 1) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }          // 0 = SVIP, 1 = Item VIP
    var panelPriv by remember { mutableStateOf(false) }
    var identitas by remember { mutableStateOf<VipIdent?>(null) }
    var privTampil by remember { mutableStateOf<SvipPriv?>(null) }
    val c = vipColor(sel)
    val bgTop = lerp(Color(0xFF1C0A0C), c, 0.30f)
    val tampil = listOf("title", "frame", "bubble", "entry")
    val own = wallet.inv.keys.count { id -> vipItems(sel).any { it.id == id && it.slot in tampil } }
    val higher = active && wallet.vip > sel
    val sameTier = active && wallet.vip == sel
    // Harga bisa diubah dari panel developer; segarkan setiap layar VIP dibuka
    // supaya angka di layar tidak menunggu aplikasi ditutup dulu.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { segarkanHargaVip() }
        // Aset VIP (medali, bingkai, gelembung, efek masuk) dari panel developer.
        VipAssets.load(force = true)
    }
    val price = vipPrice(sel)

    // Gear di pojok membuka panel privilege SVIP yang dipakai juga di pengaturan.
    if (panelPriv) {
        SvipSettingsScreen(uid) { panelPriv = false }
        return
    }

    Box(
        Modifier.fillMaxSize().blockTouches()
            .background(Brush.verticalGradient(listOf(bgTop, Color(0xFF2A0F12), Color(0xFF14070A)))),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 130.dp)) {
            // ===== Bilah atas: kembali, tab SVIP/Item, saldo koin, gear privilege =====
            VipTopBar(
                tab = tab,
                coins = wallet.coins,
                onBack = onBack,
                onTab = { tab = it },
                onGear = { panelPriv = true },
            )
            VipTierChips(sel) { sel = it }

            if (tab == 0) {
                // ---- medali besar ----
                Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(200.dp).background(Brush.radialGradient(listOf(c.copy(alpha = 0.5f), Color.Transparent))))
                    val medalA = VipAssets.get(sel, "medal")
                    key(sel) {
                        VipMediaSafe(
                            medalA,
                            Modifier.size(120.dp),
                            loop = true,
                            contentScale = ContentScale.Fit,
                            fallback = { InkGlyph("medal", Modifier.size(84.dp), c) },
                        )
                    }
                }
                Text(
                    tr("SVIP"),
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Text(
                    tr("SVIP level with all premium VIP features enabled."),
                    color = Color(0xCCFFFFFF),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp),
                )

                // ---- identitas VIP ----
                VipSectionTitle("VIP Identity")
                VipIdentityGrid(sel) { id -> identitas = id }

                // ---- privilege eksklusif ----
                VipSectionTitle("Exclusive Privileges")
                VipPrivGrid(sel) { privTampil = it }

                // ---- aset milik tingkat ini ----
                VipSectionTitle("VIP Assets")
                VipAssetsRow(sel, c) { identitas = it }

                Spacer(Modifier.height(20.dp))
            } else {
                VipSectionTitle("Item VIP$sel")
                Text(
                    tr("Semua item di bawah masuk otomatis ke My Item saat SVIP$sel aktif. Tidak perlu beli terpisah."),
                    color = VC_DIM, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(6.dp))
                VipItemList(sel)
                Spacer(Modifier.height(20.dp))
            }
        }
        // ---- bar bawah (harga & beli, seperti semula) ----
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color(0xF02E1316)).border(1.dp, Color(0x88E6C47A))
                .navigationBarsPadding().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Harga: ${fmtNum(price)} koin / $VIP_DAYS hari"), color = Color(0xFFFFE9A8), fontSize = 16.sp)
                if (active) Text(tr("VIP${wallet.vip} aktif · Exp +${vipBoostPercent(wallet.vip)}% sedang dipercepat. Berlaku sampai ${fmtDate(wallet.vipUntil)}"), color = Color(0xFFE0C9C9), fontSize = 13.sp)
                else Text(tr("Exp +${vipBoostPercent(sel)}% setelah VIP$sel aktif"), color = Color(0xFFE0C9C9), fontSize = 13.sp)
            }
            Spacer(Modifier.width(10.dp))
            GoldPill(
                when {
                    sameTier -> "Perpanjang"
                    higher -> "Beli VIP$sel"
                    active -> "Upgrade VIP$sel"
                    else -> "Beli VIP$sel"
                },
                enabled = !busy,
            ) { confirm = true }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(tr("Beli VIP$sel")) },
        text = { Text(tr("Harga ${fmtNum(price)} koin untuk $VIP_DAYS hari. Lencana, bingkai, gelembung, efek masuk & banner masuk VIP$sel otomatis masuk ke My Item.")) },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                busy = true
                val tier = sel
                AppScope.scope.launch {
                    val err = LvRepo.buyVip(uid, tier)
                    if (err == null) {
                        PublicSync.push(uid)
                        Toast.makeText(context, tr("VIP$tier aktif!"), Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                    busy = false
                }
            }) { Text(tr("Beli")) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Batal")) } },
    )

    identitas?.let { id ->
        VipPreviewDialog(
            title = id.label,
            onClose = { identitas = null },
        ) {
            when (id.slot) {
                "frame" -> Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.size(90.dp).clip(CircleShape).background(Color(0xFF4A3030)))
                    key(sel) {
                        VipMediaSafe(
                            VipAssets.get(sel, "frame"),
                            Modifier.requiredSize(170.dp),
                            loop = true,
                            fallback = {
                                Box(Modifier.size(120.dp).border(7.dp, frameBrush("vipf_$sel"), CircleShape))
                            },
                        )
                    }
                }
                "bubble" -> Box(
                    Modifier.width(210.dp).height(86.dp).clip(RoundedCornerShape(16.dp))
                        .background(Brush.verticalGradient(listOf(c, lerp(c, Color.Black, 0.5f)))),
                    contentAlignment = Alignment.Center,
                ) {
                    key(sel) { VipMediaSafe(VipAssets.get(sel, "bubble"), Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) }
                    if (id.key == "color") Text(tr("Halo!"), color = Color.White, fontSize = 18.sp)
                }
                "cardbg" -> key(sel) {
                    VipMediaSafe(
                        kartuProfil(sel),
                        Modifier.width(200.dp).fillMaxHeight(),
                        loop = true,
                        contentScale = ContentScale.Crop,
                        fallback = { InkGlyph("card", Modifier.size(80.dp), c) },
                    )
                }
                else -> key(sel) {
                    VipMediaSafe(
                        VipAssets.get(sel, id.slot),
                        Modifier.fillMaxSize().padding(10.dp),
                        loop = true,
                        contentScale = ContentScale.Fit,
                        fallback = { InkGlyph(id.glyph, Modifier.size(80.dp), c) },
                    )
                }
            }
        }
    }

    privTampil?.let { pv ->
        VipPreviewDialog(title = pv.title, onClose = { privTampil = null }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(18.dp)) {
                InkGlyph(privGlyphPublic(pv.key), Modifier.size(64.dp), if (sel >= pv.minVip) VC_GOLD else Color(0x66FFFFFF))
                Spacer(Modifier.height(12.dp))
                Text(tr(pv.desc), color = Color(0xFFF4EAD6), fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(if (sel >= pv.minVip) "Terbuka di SVIP$sel" else "Terbuka mulai SVIP${pv.minVip}"),
                    color = VC_GOLD, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

// =====================================================================
//  LAYAR STORE + MY ITEM
// =====================================================================

@Composable
private fun LegacyItemPreview(item: StoreItem) {
    Box(Modifier.size(70.dp), contentAlignment = Alignment.Center) {
        val frameA = if (item.vip > 0 && item.slot == "frame") VipAssets.get(item.vip, "frame") else null
        val bubbleA = if (item.vip > 0 && item.slot == "bubble") VipAssets.get(item.vip, "bubble") else null
        val entryA = if (item.vip > 0 && item.slot == "entry") VipAssets.get(item.vip, "entry") else null
        when (item.slot) {
            "frame" -> if (frameA != null) {
                Box(Modifier.size(50.dp).clip(CircleShape).background(Color(0xFF4A3030)), contentAlignment = Alignment.Center) {
                    Text(tr("\uD83D\uDC64"), fontSize = 22.sp)
                }
                key(frameA.updatedAt) { VipFrame(item.vip, 70.dp, diam = true) }
            } else {
                Box(Modifier.size(56.dp).border(5.dp, frameBrush(item.id), CircleShape))
            }
            "bubble" -> if (bubbleA != null) {
                Box(Modifier.width(62.dp).height(36.dp), contentAlignment = Alignment.Center) {
                    key(bubbleA.updatedAt) {
                        VipMediaSafe(bubbleA, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds, diam = true,
                            fallback = {
                                Box(
                                    Modifier.matchParentSize().clip(RoundedCornerShape(10.dp))
                                        .background(item.color.copy(alpha = 0.75f))
                                        .border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                                )
                            })
                    }
                }
            } else {
                Box(Modifier.width(62.dp).height(36.dp).clip(RoundedCornerShape(10.dp)).background(item.color.copy(alpha = 0.75f)).border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(10.dp)))
            }
            "entry" -> if (entryA != null) {
                EntryPreview(item, 70.dp)
            } else {
                Text("\u2728", fontSize = 38.sp)
            }
            "title" -> VipTag(item.vip)
            else -> Text(item.emoji, fontSize = 38.sp)
        }
    }
}

/**
 * Pratinjau efek masuk di Store / My Item: TIDAK main sendiri saat daftar
 * dibuka. Animasi baru berjalan setelah tombol putar ditekan, dan berhenti
 * lagi saat diketuk.
 */
@Composable
private fun EntryPreview(item: StoreItem, size: Dp) {
    // Di daftar Item VIP animasi TIDAK diputar: dulu semua kartu memutar SVGA
    // sekaligus dan halaman jadi macet. Yang tampil hanya sampul/ikon.
    val dyn = (if (item.vip in 1..9) VipAssets.get(item.vip, vipAssetSlot(item.id, item.slot)) else null)
        ?: item.asset
        ?: findItem(item.id)?.asset
        ?: entryAssetCadangan(item.vip)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (dyn != null) {
            if (dyn.poster.isNotBlank()) {
                coil.compose.AsyncImage(
                    model = dyn.poster,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                // Belum ada sampul: pakai frame pertama berkas (mode diam).
                key(dyn.n, dyn.updatedAt) {
                    VipMediaSafe(dyn, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, diam = true)
                }
            }
        } else {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color(0x22FFFFFF)),
                contentAlignment = Alignment.Center,
            ) { Text("\u2728", fontSize = (size.value * 0.46f).sp) }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(2.dp)
                .clip(CircleShape).background(Color(0xCC000000))
                .padding(horizontal = 7.dp, vertical = 3.dp),
        ) { Text("\u25B6", color = Color.White, fontSize = 9.sp) }
    }
}

@Composable
private fun ItemPreview(item: StoreItem, size: Dp = 70.dp) {
    // Banner VIP1-9 diambil dari aset panel, tidak lagi ditanam di APK.
    if (item.slot == "banner" && item.vip in 1..9 && item.asset == null) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            VipMediaSafe(
                vipBannerAsset(item.vip),
                Modifier.fillMaxWidth().height(size),
                loop = true,
                contentScale = ContentScale.Fit,
                fallback = { Text("\uD83D\uDEA9", fontSize = (size.value * 0.4f).sp) },
                diam = true,
            )
        }
        return
    }
    val dyn = item.asset
    if (dyn == null) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) { LegacyItemPreview(item) }
        return
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when (item.slot) {
            "frame" -> {
                Box(
                    Modifier.size((size.value * 0.62f).dp).clip(CircleShape).background(Color(0xFF3B5A58)),
                    contentAlignment = Alignment.Center,
                ) { Text(tr("\uD83D\uDC64"), fontSize = (size.value * 0.28f).sp) }
                key(dyn.updatedAt) {
                    VipMediaSafe(dyn, Modifier.requiredSize(size), loop = false, diam = true,
                        fallback = {
                            Box(
                                Modifier.size(size).clip(CircleShape)
                                    .border(4.dp, frameBrush(item.id), CircleShape),
                            )
                        })
                }
            }
            "badge" -> key(dyn.updatedAt) {
                VipMediaSafe(dyn, Modifier.size((size.value * 0.8f).dp), loop = true, diam = true,
                    fallback = { Text(item.emoji, fontSize = (size.value * 0.4f).sp) })
            }
            "banner" -> key(dyn.updatedAt) {
                VipMediaSafe(dyn, Modifier.fillMaxWidth().height(size), loop = true, contentScale = ContentScale.Fit, diam = true,
                    fallback = { Text("\uD83D\uDEA9", fontSize = (size.value * 0.4f).sp) })
            }
            "entry" -> EntryPreview(item, size)
            else -> key(dyn.updatedAt) {
                VipMediaSafe(dyn, Modifier.fillMaxSize(), loop = true, diam = true,
                    fallback = { Text(item.emoji, fontSize = (size.value * 0.4f).sp) })
            }
        }
    }
}

private fun slotLabel(slot: String) = when (slot) {
    "uid" -> "Unique ID"
    "frame" -> "Bingkai"
    "bubble" -> "Gelembung"
    "badge" -> "Lencana"
    "entry" -> "Efek masuk"
    "banner" -> "Banner masuk"
    "medal" -> "Medali"
    else -> "Gelar"
}

private fun fmtShort(n: Long): String {
    fun f(x: Double, suffix: String): String {
        val t = Math.round(x * 10) / 10.0
        return (if (t == Math.floor(t)) t.toLong().toString() else t.toString()) + suffix
    }
    return when {
        n >= 1_000_000_000L -> f(n / 1e9, "B")
        n >= 1_000_000L -> f(n / 1e6, "M")
        n >= 1_000L -> f(n / 1e3, "K")
        else -> n.toString()
    }
}

private val STORE_CATS = listOf(
    Triple("frame", "Bingkai avatar", "\u2B55"),
    // Tab baru: gambar ID unik yang menggantikan teks ID bawaan.
    Triple("uid", "Unique ID", "\uD83C\uDD94"),
    Triple("entry", "Efek masuk", "\u2728"),
    Triple("banner", "Banner masuk", "\uD83D\uDEA9"),
    Triple("badge", "Lencana", "\uD83C\uDF96\uFE0F"),
    Triple("bubble", "Gelembung", "\uD83D\uDCAC"),
    Triple("medal", "Medali", "\uD83C\uDFC5"),
)

@Composable
fun StoreScreen(uid: String, wallet: Wallet, onOpenVip: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var cat by remember { mutableStateOf("frame") }
    var sel by remember { mutableStateOf<StoreItem?>(null) }
    var buying by remember { mutableStateOf<StoreItem?>(null) }
    var previewItem by remember { mutableStateOf<StoreItem?>(null) }
    val now = System.currentTimeMillis()
    LaunchedEffect(Unit) { StoreCatalog.start() }
    // Frame dan lencana bawaan tidak dijual lagi: store hanya menampilkan item
    // yang diunggah sendiri lewat panel. Gelembung bawaan tetap tampil.
    val shopItems = StoreCatalog.bySlot(cat, uid).map { it.toStoreItem() } +
        STORE_ITEMS.filter { it.slot == cat && it.slot != "frame" && it.slot != "badge" }

    Box(
        Modifier.fillMaxSize().blockTouches()
            .background(Brush.verticalGradient(listOf(Color(0xFF22C1AE), Color(0xFF0E8A82)))),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    "\u2039", color = Color.White, fontSize = 34.sp,
                    modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onBack).padding(horizontal = 8.dp),
                )
                Text(if (tab == 0) "Store" else "Ransel saya", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                Text(
                    if (tab == 0) "\uD83C\uDF92 Saya" else "\uD83D\uDECD\uFE0F Store",
                    color = Color(0xFFFFE08A), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(50))
                        .background(Color(0x55000000)).border(1.dp, Color(0xFFE8B923), RoundedCornerShape(50))
                        .clickable { tab = if (tab == 0) 1 else 0; if (tab == 1 && cat == "medal") cat = "frame"; sel = null }.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
            if (tab == 0) {
                Row(Modifier.weight(1f)) {
                    Column(
                        Modifier.width(96.dp).fillMaxHeight().background(Color(0x3300574F)).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        STORE_CATS.forEach { (k, label, emoji) ->
                            val on = cat == k
                            Column(
                                Modifier.fillMaxWidth().background(if (on) Color(0xFFFFC107) else Color.Transparent)
                                    .clickable { cat = k; sel = null }.padding(vertical = 12.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.size(58.dp).clip(CircleShape).background(Color(0xFF0B5D63)).border(2.dp, Color(0xFFE8B923), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Text(emoji, fontSize = 26.sp) }
                                Spacer(Modifier.height(4.dp))
                                Text(tr(label), color = if (on) Color(0xFF4A3300) else Color.White, fontSize = 13.sp,
                                    textAlign = TextAlign.Center, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(Brush.horizontalGradient(listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0))))
                                .border(1.5.dp, Color(0xFFE8B923), RoundedCornerShape(14.dp))
                                .clickable(onClick = onOpenVip).padding(12.dp),
                        ) {
                            Column {
                                Text(tr("\uD83D\uDC51 VIP1 \u2013 VIP9"), color = Color(0xFFFFD54F), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                Text(tr("Gelar, bingkai, gelembung, efek masuk & banner masuk eksklusif"), color = Color.White, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (shopItems.isEmpty()) {
                            Text(tr("Belum ada item di kategori ini."), color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                        }
                        shopItems.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { item ->
                                    val chosen = sel?.id == item.id
                                    Column(
                                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF0C7F7B))
                                            .border(if (chosen) 3.dp else 2.dp, if (chosen) Color(0xFFFFC107) else Color(0xFF39D3C3), RoundedCornerShape(16.dp))
                                            .clickable { sel = item },
                                    ) {
                                        Box(Modifier.fillMaxWidth().height(150.dp)) {
                                            Text(
                                                tr("${item.days} hari"), color = Color.White, fontSize = 15.sp,
                                                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                                            )
                                            // Tombol play: lihat animasi penuh sebelum membeli.
                                            Box(
                                                Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                                                    .background(Color(0x66000000)).clickable { previewItem = item },
                                                contentAlignment = Alignment.Center,
                                            ) { Text("\u25B6", color = Color.White, fontSize = 12.sp) }
                                            Box(
                                                Modifier.align(Alignment.Center).clickable { previewItem = item },
                                                contentAlignment = Alignment.Center,
                                            ) { ItemPreview(item, 110.dp) }
                                        }
                                        Text(
                                            tr(namaItem(item)), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                        )
                                        Box(
                                            Modifier.fillMaxWidth().background(if (chosen) Color(0xFFFFC107) else Color(0xFF1FC8B5)).padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                tr("\uD83E\uDE99 ${fmtShort(item.price)}"),
                                                color = if (chosen) Color(0xFF3B2A00) else Color.White,
                                                fontSize = 22.sp, fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("\uD83E\uDE99 ${fmtCompact(wallet.coins)}"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    val cur = sel
                    val owned = cur != null && (wallet.inv[cur.id] ?: 0L) > now
                    Text(
                        if (owned) "Perpanjang" else "Membeli", color = Color(0xFF3B2A00), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFD54F))
                            .clickable {
                                if (cur == null) Toast.makeText(context, tr("Pilih item dulu"), Toast.LENGTH_SHORT).show()
                                else buying = cur
                            }
                            .padding(horizontal = 34.dp, vertical = 12.dp),
                    )
                }
            } else {
                // ===== RANSEL SAYA: kategori di kiri, grid item di kanan, play = preview penuh =====
                // Hanya item yang masih aktif DAN punya gambar. Item bawaan tanpa aset
                // (tampil emoji kosong) dan item yang sudah expired tidak ditampilkan.
                // Item milik VIP Center punya id vipt_/vipf_/vipb_/vipe_/vipbn_ dan
                // hanya tampil di tab Item VIP, tidak lagi bercampur di kategori Store.
                // Item VIP dan SVIP (vip*_ / sv*_) hanya tampil di tab Item VIP,
                // supaya tidak dobel di kategori Store seperti Entry effect.
                val isVipId = { i: String ->
                    i.startsWith("vipt_") || i.startsWith("vipf_") || i.startsWith("vipb_") ||
                        i.startsWith("vipe_") || i.startsWith("vipbn_") || i.startsWith("vipm_") ||
                        i.startsWith("sve_") || i.startsWith("svf_") || i.startsWith("svb_") ||
                        i.startsWith("svbn_") || i.startsWith("svbd_") || i.startsWith("svm_") ||
                        i.startsWith("svip")
                }
                val vipLevelOf = { i: String -> i.substringAfter("_").toIntOrNull() ?: 0 }
                val mineAll = wallet.inv.filter { it.value > now }
                    .mapNotNull { (id, exp) ->
                        // Item kiriman panel tetap tampil walau katalog store belum
                        // sempat termuat di HP ini: lebih baik muncul dengan ikon
                        // bawaan daripada hilang tanpa jejak.
                        // Item yang catatannya benar-benar tidak ada di Store tidak
                        // ditampilkan: dulu semuanya dipaksa masuk tab Lencana dan
                        // muncul sebagai emoji kosong, padahal itu bingkai/efek.
                        val it = findItem(id)
                        it?.let { i -> i to exp }
                    }
                    // Gelar & medali VIP tetap disimpan, tapi hanya tampil di tab Item VIP.
                    .filter { (it.first.slot != "medal" && it.first.slot != "title") || isVipId(it.first.id) }
                    .filter { LENCANA_AKTIF || it.first.slot != "badge" }
                    // Efek masuk dan banner SVIPn memakai gambar yang SAMA dengan VIPn
                    // (satu slot di panel). Kalau keduanya dimiliki, cukup tampilkan satu
                    // kartu: versi VIP dipertahankan, versi SVIP disembunyikan.
                    .filter { (item, exp) ->
                        // Bingkai, efek masuk, banner efek, dan gelembung SVIPn memakai
                        // gambar yang SAMA dengan VIPn (satu slot di panel: vipCfg/{n}_{slot}).
                        // Kalau keduanya dimiliki, cukup tampilkan satu kartu supaya tidak
                        // muncul dobel: yang masa aktifnya paling lama yang ditampilkan.
                        val id = item.id
                        val kembar = when {
                            id.startsWith("svf_") -> "vipf_" + id.removePrefix("svf_")
                            id.startsWith("sve_") -> "vipe_" + id.removePrefix("sve_")
                            id.startsWith("svbn_") -> "vipbn_" + id.removePrefix("svbn_")
                            id.startsWith("svb_") -> "vipb_" + id.removePrefix("svb_")
                            else -> null
                        }
                        val expKembar = kembar?.let { wallet.inv[it] ?: 0L } ?: 0L
                        when {
                            kembar == null -> true
                            expKembar <= now -> true            // tidak kembar / sudah habis
                            expKembar > exp -> false            // kembar lebih lama: sembunyikan ini
                            expKembar == exp -> !id.startsWith("sv") // sama: pakai versi VIP
                            else -> true                        // ini yang lebih lama: tampilkan
                        }
                    }
                    // Item kiriman panel (sx_) selalu tampil. Item bawaan yang belum punya
                // gambar tetap disembunyikan supaya tidak muncul ikon kosong.
                .filter { it.first.id.startsWith("sx_") || run { val a = it.first.asset; a != null && (a.url.isNotBlank() || a.hasData) } }
                // Tab "Item VIP" memisahkan aset dari VIP Center (bingkai, lencana
                // glory, efek masuk, gelembung, gelar, kartu profil) dari item Store.
                val bagCats = listOf(Triple("vip", "Item VIP", "\uD83D\uDC51")) + STORE_CATS.filter { it.first != "medal" }
                val mineCat = mineAll.filter { it.first.slot == cat }
                    .sortedWith(compareBy<Pair<StoreItem, Long>>({ it.first.id }))
                Row(Modifier.weight(1f)) {
                    Column(
                        Modifier.width(96.dp).fillMaxHeight().background(Color(0x3300574F)).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        bagCats.forEach { (k, label, emoji) ->
                            val on = (if (cat == "medal") "frame" else cat) == k
                            Column(
                                Modifier.fillMaxWidth().background(if (on) Color(0xFFFFC107) else Color.Transparent)
                                    .clickable { cat = k; sel = null }.padding(vertical = 12.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.size(58.dp).clip(CircleShape).background(Color(0xFF0B5D63)).border(2.dp, Color(0xFFE8B923), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Text(emoji, fontSize = 26.sp) }
                                Spacer(Modifier.height(4.dp))
                                Text(tr(label), color = if (on) Color(0xFF4A3300) else Color.White, fontSize = 13.sp,
                                    textAlign = TextAlign.Center, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp).navigationBarsPadding()) {
                        Text(tr("Ransel saya"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        val shownCat = if (cat == "medal") "frame" else cat
                        val list = if (shownCat == "vip") {
                            mineAll.filter { isVipId(it.first.id) }
                                // Satu tingkat hanya boleh tampil satu kartu per slot aset.
                                // Bingkai, efek masuk, banner efek, dan gelembung VIP4 dan
                                // SVIP4 memakai gambar yang sama, jadi kembarnya dibuang dan
                                // yang dipertahankan adalah yang paling lama aktif.
                                .groupBy { pasangan ->
                                    vipLevelOf(pasangan.first.id).toString() + "|" +
                                        vipAssetSlot(pasangan.first.id, pasangan.first.slot)
                                }
                                .mapNotNull { (_, grup) -> grup.maxByOrNull { it.second } }
                                .sortedWith(compareBy<Pair<StoreItem, Long>>({ vipLevelOf(it.first.id) }, { it.first.slot }))
                        } else {
                            mineAll.filter { it.first.slot == shownCat && !isVipId(it.first.id) }.sortedBy { it.first.id }
                        }
                        if (shownCat == "vip") {
                            // Kartu profil VIP ikut ditampilkan di sini. Tidak perlu
                            // dipasang: kartu otomatis memakai aset sesuai tingkat SVIP.
                            val lvVip = wallet.vip
                            val kartuVip = (lvVip downTo 1).mapNotNull { n -> VipAssets.get(n, "cardbg")?.let { n to it } }
                            // Lencana glory (medal) VIP: aset per tingkat, dipakai otomatis.
                            val medalVip = (lvVip downTo 1).mapNotNull { n -> VipAssets.get(n, "medal")?.let { n to it } }
                            if (medalVip.isNotEmpty()) {
                                Text(tr("Lencana glory VIP"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    medalVip.forEach { (nv, av) ->
                                        Column(
                                            Modifier.width(96.dp).clip(RoundedCornerShape(14.dp))
                                                .background(Color(0xFF0C7F7B)).border(2.dp, Color(0xFF39D3C3), RoundedCornerShape(14.dp))
                                                .padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(Modifier.size(70.dp)) {
                                                key(av.updatedAt) {
                                                    VipMediaSafe(av, Modifier.fillMaxSize(), loop = true, contentScale = ContentScale.Fit, diam = true,
                                                        fallback = { Text("\uD83D\uDC51", fontSize = 26.sp) })
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(tr("VIP$nv"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            // Lencana glory dipasang manual supaya bisa dimatikan.
                                            val midGlory = "vipt_$nv"
                                            val pakaiGlory = medalIdList(wallet.equip["medals"]).contains(midGlory)
                                            Spacer(Modifier.height(4.dp))
                                            Box(
                                                Modifier.fillMaxWidth().background(if (pakaiGlory) Color(0xFFFFC107) else Color(0xFF1FC8B5)).padding(vertical = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                GoldPill(if (pakaiGlory) "Lepas" else "Pakai") {
                                                    AppScope.scope.launch {
                                                        val kini = medalIdList(wallet.equip["medals"])
                                                        val baru = if (kini.contains(midGlory)) kini - midGlory else kini + midGlory
                                                        val err = LvRepo.equip(uid, "medals", baru.joinToString(","))
                                                        if (err == null) PublicSync.push(uid)
                                                        Toast.makeText(context, err ?: if (pakaiGlory) "Dilepas" else "Dipakai", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            if (kartuVip.isNotEmpty()) {
                                Text(tr("Kartu profil"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    kartuVip.forEach { (nv, av) ->
                                        Column(
                                            Modifier.width(150.dp).clip(RoundedCornerShape(14.dp))
                                                .background(Color(0xFF0C7F7B)).border(2.dp, Color(0xFF39D3C3), RoundedCornerShape(14.dp))
                                                .padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x33000000))) {
                                                key(av.updatedAt) {
                                                    VipMediaSafe(av, Modifier.fillMaxSize(), loop = true, contentScale = ContentScale.Crop, diam = true,
                                                        fallback = { Text("\uD83C\uDFF7", fontSize = 24.sp) })
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(tr("Kartu profil VIP$nv"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                            // Kartu profil juga dipasang manual, jadi bisa on/off.
                                            val idKartu = "vipcard_$nv"
                                            val pakaiKartu = wallet.equip["cardbg"] == idKartu
                                            Spacer(Modifier.height(4.dp))
                                            Box(
                                                Modifier.fillMaxWidth().background(if (pakaiKartu) Color(0xFFFFC107) else Color(0xFF1FC8B5)).padding(vertical = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                GoldPill(if (pakaiKartu) "Lepas" else "Pakai") {
                                                    AppScope.scope.launch {
                                                        val err = LvRepo.equip(uid, "cardbg", if (pakaiKartu) "" else idKartu)
                                                        if (err == null) PublicSync.push(uid)
                                                        Toast.makeText(context, err ?: if (pakaiKartu) "Dilepas" else "Dipakai", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                        if (list.isEmpty()) {
                            Text(
                                if (shownCat == "vip")
                                    tr("Belum ada item VIP.\nBeli paket VIP di VIP Center untuk mendapatkan bingkai, lencana, efek masuk, dan kartu profil eksklusif.")
                                else tr("Belum ada item di kategori ini.\nBeli di Store atau beli VIP untuk mendapatkan item."),
                                color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            )
                        }
                        list.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { (item, exp) ->
                                    val used = itemTerpakai(wallet, item.slot, item.id)
                                    Column(
                                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF0C7F7B))
                                            .border(if (used) 3.dp else 2.dp, if (used) Color(0xFFFFC107) else Color(0xFF39D3C3), RoundedCornerShape(16.dp)),
                                    ) {
                                        Box(Modifier.fillMaxWidth().height(150.dp)) {
                                            Text(
                                                tr("${daysLeft(exp)} hari tersisa"), color = Color.White, fontSize = 13.sp,
                                                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                                            )
                                            // Tombol play: preview penuh (frame, efek masuk, banner, dll).
                                            Box(
                                                Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                                                    .background(Color(0x66000000)).clickable { previewItem = item },
                                                contentAlignment = Alignment.Center,
                                            ) { Text("\u25B6", color = Color.White, fontSize = 12.sp) }
                                            Box(
                                                Modifier.align(Alignment.Center).clickable { previewItem = item },
                                                contentAlignment = Alignment.Center,
                                            ) { ItemPreview(item, 110.dp) }
                                        }
                                        Text(
                                            tr(namaItem(item)), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                        Box(
                                            Modifier.fillMaxWidth().background(if (used) Color(0xFFFFC107) else Color(0xFF1FC8B5)).padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            GoldPill(if (used) "Lepas" else "Pakai") {
                                                AppScope.scope.launch {
                                                    val err = LvRepo.equip(uid, item.slot, equipBaru(wallet, item.slot, item.id))
                                                    if (err == null) PublicSync.push(uid)
                                                    Toast.makeText(context, err ?: if (used) "Dilepas" else "Dipakai", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    // ===== Dialog preview penuh (tombol play) =====
    previewItem?.let { item ->
        Dialog(onDismissRequest = { previewItem = null }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF22C1AE), Color(0xFF0E5F5A))))
                    .border(2.dp, Color(0xFFE8B923), RoundedCornerShape(20.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(item.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(slotLabel(item.slot), color = Color(0xFFD0F5EF), fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().height(if (item.slot == "banner" || item.slot == "entry") 190.dp else 260.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0x55000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    // Aset dicari ulang dari katalog/panel kalau data item belum
                    // membawa gambar, supaya pratinjau Item VIP tidak pernah kosong.
                    // Viza: aset tier dari panel (Aset & VIP) didahulukan untuk item
                    // VIP, supaya berkas SVGA tier itu yang diputar di pratinjau.
                    val a = (if (item.vip in 1..9) VipAssets.get(item.vip, vipAssetSlot(item.id, item.slot)) else null)
                        ?: item.asset
                        ?: findItem(item.id)?.asset
                        // Aset tier ini belum diisi di panel: pakai efek masuk lain
                        // yang tersedia supaya preview tetap menunjukkan sesuatu.
                        ?: (if (item.slot == "entry") entryAssetCadangan(item.vip) else null)
                    if (a != null) {
                        // Sampul PNG tampil dulu di belakang animasi: kalau SVGA/MP4
                        // lambat atau gagal dimuat, kotak preview tidak kosong.
                        if (a.poster.isNotBlank()) {
                            coil.compose.AsyncImage(
                                model = a.poster,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        // Pratinjau: hanya di sini animasi diputar (SVGA, MP4, juga
                        // WebP/GIF bergerak), karena daftar item sengaja ditampilkan
                        // diam supaya HP tidak berat.
                        key(a.updatedAt, item.id) {
                            VipMedia(
                                a, Modifier.fillMaxSize(), loop = true,
                                contentScale = if (item.slot == "frame" || item.slot == "cardbg") ContentScale.Crop else ContentScale.Fit,
                            )
                        }
                    } else {
                        ItemPreview(item, 220.dp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                val used = itemTerpakai(wallet, item.slot, item.id)
                val exp = wallet.inv[item.id] ?: 0L
                if (exp > now) {
                    GoldPill(if (used) "Lepas" else "Pakai") {
                        AppScope.scope.launch {
                            val err = LvRepo.equip(uid, item.slot, equipBaru(wallet, item.slot, item.id))
                            if (err == null) PublicSync.push(uid)
                            Toast.makeText(context, err ?: if (used) "Dilepas" else "Dipakai", Toast.LENGTH_SHORT).show()
                        }
                        previewItem = null
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    tr("Tutup"), color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { previewItem = null }.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
    }

    buying?.let { item ->
        AlertDialog(
            onDismissRequest = { buying = null },
            title = { Text(item.name) },
            text = { Text(tr("Beli seharga ${fmtNum(item.price)} koin untuk ${item.days} hari? Item masuk ke My Item.")) },
            confirmButton = {
                TextButton(onClick = {
                    buying = null
                    AppScope.scope.launch {
                        val err = LvRepo.buyItem(uid, item)
                        Toast.makeText(context, err ?: "Berhasil! Cek di Saya", Toast.LENGTH_SHORT).show()
                        if (err == null) PublicSync.push(uid)
                    }
                }) { Text(tr("Beli")) }
            },
            dismissButton = { TextButton(onClick = { buying = null }) { Text(tr("Batal")) } },
        )
    }
}

/** Salin exp, VIP & item ke userIds/{id}. Hemat kuota: cache id dokumen & lewati kalau tidak berubah. */
object PublicSync {
    private val docIds = HashMap<String, String>()
    private val lastKey = HashMap<String, String>()

    /**
     * Tulis perubahan LANGSUNG ke Realtime Database pub/{uid}, tanpa Firestore
     * dan tanpa pengecekan "sudah pernah dikirim". Dipakai tepat setelah user
     * ganti nama/foto/bio atau memasang medal/lencana/frame, supaya profil di
     * layar orang lain berubah dalam hitungan detik (RTDB mengirim ke semua
     * pendengar secara real-time).
     *
     * w = dompet terbaru (kalau null, bagian item tidak diubah).
     * profil = true kalau data identitas (nama, foto, bio, negara, gender) ikut ditulis.
     */
    suspend fun pushFast(uid: String, w: Wallet? = null, profil: Boolean = true) {
        if (uid.isBlank()) return
        try {
            val m = HashMap<String, Any?>()
            if (w != null) {
                val w2 = SvipInv.apply(uid, w)
                m["frame"] = activeEquip(w2, "frame")
                m["bubble"] = activeEquip(w2, "bubble")
                m["badge"] = activeEquip(w2, "badge")
                m["medals"] = activeMedalIds(w2).joinToString(",")
                m["cardbg"] = w2.equip["cardbg"].orEmpty()
                m["uidItem"] = activeEquip(w2, "uid")
                m["exp"] = w2.exp
                m["vip"] = w2.vip.toLong()
                m["vipUntil"] = w2.vipUntil
            }
            if (profil) {
                val me = UserCache.meLocal(uid)
                if (me != null) {
                    // Foto boleh dikosongkan (hapus foto), nama/bio hanya kalau terisi.
                    m["av"] = me.avatarB64 ?: ""
                    me.name.takeIf { it.isNotBlank() }?.let { m["name"] = it }
                    m["bio"] = me.bio
                    me.gender.takeIf { it.isNotBlank() }?.let { m["gender"] = it }
                    me.countryCode.takeIf { it.isNotBlank() }?.let { m["cc"] = it }
                    me.photoUrl?.takeIf { it.isNotBlank() }?.let { m["photo"] = it }
                }
            }
            if (m.isEmpty()) return
            // Batas dilonggarkan dan diulang sekali: jaringan lambat dulu membuat
            // lencana yang baru dipasang tidak pernah sampai ke profil orang lain.
            var terkirim = false
            for (percobaan in 1..2) {
                val hasil = kotlinx.coroutines.withTimeoutOrNull(9000L) {
                    Rtdb.ref("pub/$uid").updateChildren(m).await()
                    true
                }
                if (hasil == true) { terkirim = true; break }
            }
            if (!terkirim) {
                // Antrean tulis RTDB akan mengirim sendiri begitu jaringan pulih.
                try { Rtdb.ref("pub/$uid").updateChildren(m) } catch (e: Exception) { }
            }
            // Buang cache profil lama di HP ini supaya pembukaan berikutnya segar.
            UserCache.forget(uid)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    /** Kuota Firestore habis: dorong frame/lencana ke RTDB dari wallet cache / server cadangan,
     *  supaya profil publik (room, kursi) tetap lengkap dan tidak kosong. */
    private suspend fun pushFromCache(uid: String) {
        try {
            // Medal SVIP disimpan di pub/{uid}/svipInv, bukan di wallet. Gabungkan dulu
            // supaya medal SVIP/VIP yang dipasang ikut tampil di profil, room, dan typing.
            val w0 = WalletCache.load(uid) ?: BackupRepo.base(uid)?.toWallet() ?: return
            val w = SvipInv.apply(uid, w0)
            val frame = activeEquip(w, "frame")
            val badge = activeEquip(w, "badge")
            // PROFIL UTAMA DI RTDB: nama/ID/bio/negara/gender/foto ikut disinkronkan
            // supaya profil tampil instan tanpa menunggu Firestore.
            val me = UserCache.meLocal(uid)
            if (me == null && frame.isBlank() && badge.isBlank() && w.vip == 0) return // jangan timpa dengan data kosong
            Rtdb.ref("pub/$uid").updateChildren(
                hashMapOf<String, Any?>(
                    "exp" to w.exp, "vip" to w.vip.toLong(), "vipUntil" to w.vipUntil,
                    "frame" to frame, "bubble" to activeEquip(w, "bubble"), "badge" to badge,
                    // FIX lencana/family hilang saat kuota habis: medals, fam, ad, svip ikut
                    // tersimpan di RTDB pub supaya profil tetap tampil lengkap.
                    "medals" to activeMedalIds(w).joinToString(","),
                    "cardbg" to w.equip["cardbg"].orEmpty(),
                    "fam" to (UserCache.peek(uid)?.fam ?: ""),
                    "ad" to SvipLocal.ad(uid),
                    "svip" to SvipLocal.csv(uid),
                    // FIX avatar: foto ikut ke RTDB pub supaya chat room tetap tampil saat kuota habis.
                    "av" to (me?.avatarB64 ?: ""),
                    // PROFIL UTAMA DI RTDB: data identitas ikut ke pub.
                    "id" to officialId(uid, me?.userId),
                    "cc" to (me?.countryCode ?: "ID"),
                ).also { m ->
                    // Nilai kosong tidak boleh menimpa nama/bio/foto yang sudah tersimpan.
                    me?.name?.takeIf { it.isNotBlank() }?.let { m["name"] = it }
                    me?.bio?.takeIf { it.isNotBlank() }?.let { m["bio"] = it }
                    me?.gender?.takeIf { it.isNotBlank() }?.let { m["gender"] = it }
                    me?.photoUrl?.takeIf { it.isNotBlank() }?.let { m["photo"] = it }
                },
            ).await()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }

    /** ID RESMI akun (cache ensureUserId). Tidak pernah memakai kode room / hash email. */
    private fun officialId(uid: String, fallback: String?): String {
        val ctx = try { com.google.firebase.FirebaseApp.getInstance().applicationContext } catch (e: Exception) { null }
        val official = ctx?.let { UserDirectory.cachedId(it, uid) }
        return official ?: (fallback ?: "")
    }

    suspend fun push(uid: String) {
        if (QuotaGuard.isDown()) { pushFromCache(uid); return }
        try {
            val db = FirebaseFirestore.getInstance()
            // Dompet kini di Supabase (cache dulu, lalu server); Firestore tidak dibaca lagi.
            // Selalu ambil dari server (bukan cache lokal): exp/VIP/coin yang diubah lewat
            // panel developer harus ikut ke profil publik, jadi cache lama tidak boleh dipakai.
            val w0 = SupaRepo.get(uid, fresh = true).wallet?.also { WalletCache.save(uid, it) }
                ?: WalletCache.load(uid)
            if (w0 == null) { pushFromCache(uid); return }
            // Medal SVIP ada di pub/{uid}/svipInv; gabungkan agar ikut terkirim ke publik.
            val w = SvipInv.apply(uid, w0)
            val me = UserCache.meLocal(uid)
            // SVIP dari RTDB: segarkan cache lokal dari Realtime Database dulu
            // (sumber utama panel SVIP) supaya sinkronisasi tidak menimpa
            // toggle/iklan terbaru dengan nilai lama dari Firestore.
            SvipRepo.refreshLocal(uid)
            val svipCsv = SvipLocal.csv(uid)
            val ad = SvipLocal.ad(uid)
            // FIX family: isi ulang label family dari data family asli setiap sinkronisasi,
            // supaya owner/anggota lama juga tampil lencana & "family saya"-nya.
            var famName = ""
            try {
                val fid = kotlinx.coroutines.withTimeoutOrNull(4000L) {
                    db.collection("familyMembers").document(uid).get().await()
                }?.getString("familyId") ?: ""
                if (fid.isNotBlank()) {
                    famName = kotlinx.coroutines.withTimeoutOrNull(4000L) {
                        db.collection("families").document(fid).get().await()
                    }?.getString("name") ?: ""
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
            val data = hashMapOf<String, Any?>(
                "uid" to uid,
                "exp" to w.exp,
                "vip" to w.vip.toLong(),
                "vipUntil" to w.vipUntil,
                "frame" to activeEquip(w, "frame"),
                "bubble" to activeEquip(w, "bubble"),
                "badge" to activeEquip(w, "badge"),
                "medals" to activeMedalIds(w).joinToString(","),
                    "cardbg" to w.equip["cardbg"].orEmpty(),
                "svip" to svipCsv,
                "ad" to ad,
                "fam" to famName,
                // kalau profil (nama/bio) berubah, pub RTDB harus ikut diperbarui
                "name" to (me?.name ?: ""),
                "bio" to (me?.bio ?: ""),
            )
            val key = data.toString()
            if (lastKey[uid] == key) return
            try {
                Rtdb.ref("pub/$uid").updateChildren(
                    hashMapOf<String, Any?>(
                        "exp" to w.exp, "vip" to w.vip.toLong(), "vipUntil" to w.vipUntil,
                        "frame" to activeEquip(w, "frame"), "bubble" to activeEquip(w, "bubble"),
                        "badge" to activeEquip(w, "badge"),
                        "svip" to svipCsv,
                        // FIX lencana: medals + fam + ad ikut ke RTDB pub.
                        "medals" to activeMedalIds(w).joinToString(","),
                    "cardbg" to w.equip["cardbg"].orEmpty(),
                        "fam" to famName,
                        "ad" to ad,
                        "av" to (me?.avatarB64 ?: ""),
                        // PROFIL UTAMA DI RTDB: data identitas ikut ke pub
                        // supaya pembacaan profil tidak bergantung Firestore.
                        "id" to officialId(uid, me?.userId),
                        "cc" to (me?.countryCode ?: "ID"),
                    ).also { m ->
                        // Nilai kosong tidak boleh menimpa nama/bio/foto yang sudah tersimpan.
                        me?.name?.takeIf { it.isNotBlank() }?.let { m["name"] = it }
                        me?.bio?.takeIf { it.isNotBlank() }?.let { m["bio"] = it }
                        me?.gender?.takeIf { it.isNotBlank() }?.let { m["gender"] = it }
                        me?.photoUrl?.takeIf { it.isNotBlank() }?.let { m["photo"] = it }
                    },
                ).await()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
            var id = docIds[uid]
            if (id == null) {
                id = db.collection("userIds").whereEqualTo("uid", uid).limit(1).get().await()
                    .documents.firstOrNull()?.id ?: return
                docIds[uid] = id
            }
            db.collection("userIds").document(id).set(data, SetOptions.merge()).await()
            lastKey[uid] = key
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (QuotaGuard.isExhausted(e)) { QuotaGuard.markDown(); pushFromCache(uid) }
        }
    }
}

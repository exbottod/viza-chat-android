package com.vizachat.app

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow

// Icon tab memakai drawable: ganti file PNG di res/drawable untuk ubah tampilannya.
private data class NavItem(val label: String, val icon: Int)

private const val OV_NONE = 0
private const val OV_EDIT = 1
private const val OV_SETTINGS = 2
private const val OV_INVITE = 3
private const val OV_SEARCH = 4
private const val OV_POST = 5

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(user: UserProfile, onSignOutClick: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = listOf(
        NavItem("Party", R.drawable.ic_tab_party),
        NavItem("Moment", R.drawable.ic_tab_moment),
        NavItem("Family", R.drawable.ic_tab_family),
        NavItem("Pesan", R.drawable.ic_tab_pesan),
        NavItem("Saya", R.drawable.ic_tab_saya),
    )
    val uid = remember { FirebaseAuth.getInstance().currentUser?.uid ?: "" }
    var selected by rememberSaveable { mutableStateOf(0) }
    var overlay by rememberSaveable { mutableStateOf(OV_NONE) }
    var profile by remember { mutableStateOf(ProfileRepo.loadLocal(context, user.email)) }
    var userId by remember { mutableStateOf(UserDirectory.cachedId(context, uid) ?: "...") }
    // Room terakhir dibuka lagi dari simpanan HP, TAPI hanya kalau layar utama
    // dibuat ulang di dalam proses yang masih hidup (kembali dari WhatsApp, game,
    // atau layar diputar). Kalau aplikasi benar-benar dibuka dari awal, pengguna
    // mendarat di beranda (tab Party), bukan dilempar ke room terakhir.
    var activeRoom by remember {
        mutableStateOf(
            if (App.mulaiDingin) null
            else RoomCache.idTerakhir(context)?.let { RoomCache.info(context, it) }
        )
    }
    var minimized by remember { mutableStateOf(false) }
    // Room terbuka/tertutup menentukan apakah aplikasi boleh mengecil jadi
    // jendela kecil (Picture-in-Picture). Dibuka saat masuk room, ditutup saat keluar.
    LaunchedEffect(activeRoom?.id) {
        val id = activeRoom?.id
        RoomTerbuka.ya = id != null
        RoomTerbuka.id = id
        Pip.atur(id != null)
    }
    // Saat jendela kecil aktif, room disembunyikan (tetap hidup dan tetap bersuara)
    // dan kartu ringkas ditampilkan. Saat jendela dibuka lagi, tampilan kembali.
    var minimizedSebelumPip by remember { mutableStateOf(false) }
    LaunchedEffect(Pip.aktif) {
        if (Pip.aktif) {
            minimizedSebelumPip = minimized
            minimized = true
        } else {
            minimized = minimizedSebelumPip
        }
    }
    val myName = profile.nickname.ifBlank { user.name }
    var showWallet by remember { mutableStateOf(false) }
    var showLevel by remember { mutableStateOf(false) }
    var showVip by remember { mutableStateOf(false) }
    var showStore by remember { mutableStateOf(false) }
    var showProps by remember { mutableStateOf(false) }
    var showGlory by remember { mutableStateOf(false) }
    var sheetUid by remember { mutableStateOf<String?>(null) }
    var fullProfileUid by remember { mutableStateOf<String?>(null) }
    var followList by remember { mutableStateOf<Pair<String, String>?>(null) }
    var chatWith by remember { mutableStateOf<PublicUser?>(null) }
    var familyFull by remember { mutableStateOf(false) }
    // Coin seller: daftar penjual di Dompet dan panel seller di tab Profil.
    var showSellers by remember { mutableStateOf(false) }
    var showSellerPanel by remember { mutableStateOf(false) }
    var showAgency by remember { mutableStateOf(false) }
    var commentMoment by remember { mutableStateOf<Moment?>(null) }
    // Saldo langsung dari simpanan HP supaya angka tidak kosong/berkedip saat
    // aplikasi dibuka atau kembali dari WhatsApp; angka terbaru menyusul.
    var wallet by remember { mutableStateOf(runCatching { WalletCache.load(uid) }.getOrNull() ?: Wallet()) }
    // Tarik-ulang: dipakai tab Saya dan halaman Dompet. Semua data diambil
    // ulang dari server, bukan dari cache, supaya angkanya benar-benar baru.
    var refreshingTab by remember { mutableStateOf(false) }
    val refreshScope = rememberCoroutineScope()
    val muatUlang: () -> Unit = {
        refreshScope.launch {
            refreshingTab = true
            try {
                val w = kotlinx.coroutines.withTimeoutOrNull(15000L) { SupaRepo.get(uid, fresh = true).wallet }
                if (w != null) {
                    wallet = w
                    WalletCache.save(uid, w)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { }
            try {
                kotlinx.coroutines.withTimeoutOrNull(12000L) { PublicSync.push(uid) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { }
            refreshingTab = false
        }
    }
    // ---- cek in harian: muncul otomatis sekali sehari sesudah tanggal berganti
    var showSignin by remember { mutableStateOf(false) }
    // Dibuka manual dari logo check-in di layar Party: dialog tetap tampil
    // walau hari ini sudah cek in, isinya status sudah/belum.
    var showSigninManual by remember { mutableStateOf(false) }
    // Info kick saat user mencoba masuk room yang mem-blacklist dirinya.
    var kickNote by remember { mutableStateOf<RoomRepo.RoomBan?>(null) }
    // Layar pendaftaran (avatar, alias, ulang tahun, jenis kelamin, negara) untuk akun baru.
    var needWelcome by remember { mutableStateOf(false) }
    var welcomeChecked by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(0L) }
    var fans by remember { mutableStateOf(0L) }
    var followTick by remember { mutableStateOf(0) }
    val actions = remember {
        AppActions(
            openProfile = { sheetUid = it },
            openChat = {
                chatWith = it
                sheetUid = null
                fullProfileUid = null
            },
            openWallet = { showWallet = true },
            openFullProfile = {
                fullProfileUid = it
                sheetUid = null
            },
        )
    }

    DisposableEffect(uid) {
        val reg = if (uid.isNotEmpty()) WalletRepo.observe(uid) { wallet = it } else null
        onDispose { reg?.remove() }
    }

    LaunchedEffect(uid, selected, followTick) {
        if (uid.isNotEmpty()) {
            try {
                val c = FollowRepo.counts(uid)
                following = c.first
                fans = c.second
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
            }
        }
    }

    // Loading singkat setiap halaman dibuka: ganti tab, dompet, store, VIP
    // center, profil orang lain, family, dan halaman lain.
    // Hanya berpindah halaman yang memicu loading. Dulu banyak status ikut jadi
    // kunci, jadi loading muncul berulang dan terasa menghambat medal serta suara.
    // Loading buatan DIHAPUS. Dulu setiap pindah tab atau membuka halaman
    // dipasang layar loading 420 ms lebih dulu, jadi terasa tersendat padahal
    // isinya sudah siap di HP. Sekarang halaman langsung tampil dan geserannya
    // tetap halus.

    fun enterRoom(room: RoomInfo) {
        if (activeRoom?.id == room.id) {
            minimized = false
            return
        }
        val old = activeRoom
        // Setiap masuk room, penanda efek masuk dibersihkan supaya banner dan efek
        // masuk benar-benar diputar. Dulu penanda hanya dibersihkan saat keluar
        // lewat tombol; kalau aplikasi ditutup paksa, room tetap tercatat dan
        // efek masuk tidak pernah muncul lagi.
        EfekMasukTercatat.reset(room.id)
        // Room dijaga tetap hidup selama pemakai di dalamnya, jadi pindah ke
        // WhatsApp atau game lalu kembali tidak memuat ulang apa pun.
        RoomService.mulai(context, "Kamu masih di " + room.name)
        // Layar room langsung tampil. Semua pemeriksaan (daftar hitam & dompet)
        // jalan di belakang layar supaya tidak terasa "menunggu" saat masuk.
        activeRoom = room
        minimized = false
        // Keluar dari room lama tidak perlu ditunggu: cukup dijalankan di belakang.
        if (old != null) scope.launch { RoomRepo.leave(old.id, uid) }
        scope.launch {

            // Cek daftar hitam dan baca dompet terbaru bersamaan, bukan berurutan.
            val banJob = async(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(2500L) { RoomRepo.banOf(room.id, uid) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
            // Dompet server boleh belum termuat saat room pertama dibuka. Pakai
            // salinan di HP dulu supaya efek masuk dan banner tidak kosong.
            var w = wallet
            if (w.equip["entry"].isNullOrBlank() && w.equip["banner"].isNullOrBlank()) {
                runCatching { WalletCache.load(uid) }.getOrNull()?.let { w = it }
            }
            val perluDompet = w.equip["entry"].isNullOrBlank() && w.equip["banner"].isNullOrBlank()
            val dompetJob = if (perluDompet) async(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(2500L) { SupaRepo.get(uid, fresh = true).wallet }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            } else null

            val ban = banJob.await()
            // Owner dan admin room tidak pernah terpental dari room sendiri.
            // Kalau daftar hitam masih memuat mereka (mis. sisa uji coba kick),
            // catatannya dibersihkan supaya tidak mengunci selamanya.
            val bolehTerpental = room.ownerUid != uid && !room.isAdminRoom(uid)
            if (ban != null && bolehTerpental) {
                if (activeRoom?.id == room.id) activeRoom = null
                RoomCache.lupakan(context)
                kickNote = ban
                return@launch
            }
            if (ban != null) {
                scope.launch { runCatching { RoomRepo.unbanFromRoom(room.id, uid) } }
            }
            // Dompet dibatasi 1,2 detik saja: efek masuk sudah punya salinan di HP,
            // jadi tidak perlu menahan masuk room sampai server menjawab.
            val dompetBaru = kotlinx.coroutines.withTimeoutOrNull(1200L) { dompetJob?.await() }
            dompetBaru?.let { w = it; wallet = it }
            if (activeRoom?.id != room.id) return@launch
            RoomRepo.join(room.id, myName, if (vipActive(w.vip, w.vipUntil)) w.vip else 0, fallbackEquip(w, "entry"), fallbackEquip(w, "banner"))
        }
    }

    fun exitRoom() {
        val r = activeRoom ?: return
        // Layar langsung kembali: pembersihan keanggotaan di server dikirim di
        // latar dengan batas waktu, jadi tidak menahan tampilan saat keluar.
        activeRoom = null
        minimized = false
        EfekMasukTercatat.reset(r.id)
        RoomCache.lupakan(context)
        RoomService.hentikan(context)
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.withTimeoutOrNull(6000L) { RoomRepo.leave(r.id, uid) }
        }
    }

    // Deep link "bagikan room" (viza://room/<id>): otomatis masuk room
    // saat link dibuka dan user sudah login. Link tiap room unik (memuat ID room),
    // jadi penerima link selalu masuk ke room milik orang yang membagikan.
    // Room yang dipulihkan dari simpanan HP tetap harus jadi anggota room lagi
    // dan menyambung suara. Dulu pemulihan hanya menggambar layar, jadi suara
    // dan keanggotaan tidak tersambung.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val r = activeRoom ?: return@LaunchedEffect
        if (RoomCache.idTerakhir(context) != r.id) return@LaunchedEffect
        try {
            RoomService.mulai(context, "Kamu masih di " + r.name)
            val w = kotlinx.coroutines.withTimeoutOrNull(8000L) { SupaRepo.get(uid).wallet } ?: Wallet()
            wallet = w
            RoomRepo.join(
                r.id, myName,
                if (vipActive(w.vip, w.vipUntil)) w.vip else 0,
                fallbackEquip(w, "entry"), fallbackEquip(w, "banner"),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    // Link undangan (berisi ID user) membuka layar Undang teman dengan kode terisi.
    LaunchedEffect(InviteDeepLink.pendingCode) {
        if (!InviteDeepLink.pendingCode.isNullOrBlank()) overlay = OV_INVITE
    }

    LaunchedEffect(RoomDeepLink.pendingRoomId) {
        val rid = RoomDeepLink.pendingRoomId ?: return@LaunchedEffect
        RoomDeepLink.pendingRoomId = null
        if (activeRoom?.id == rid) {
            minimized = false
            return@LaunchedEffect
        }
        RoomRepo.getRoom(rid)?.let { enterRoom(it) }
    }

    // Cerminkan room milik sendiri ke RTDB (roomsPub) supaya muncul di tab Party
    // walau Firestore bermasalah / kuota habis.
    LaunchedEffect(uid) {
        if (uid.isEmpty()) return@LaunchedEffect
        try {
            val mine = kotlinx.coroutines.withTimeoutOrNull(6000L) { RoomRepo.findOwned(uid) }
            // Room yang disembunyikan dari panel tetap tersimpan, tapi tidak
            // dicerminkan ke daftar sampai pemiliknya membuat room lagi.
            if (mine != null && !RoomRepo.isHidden(mine.id)) RoomRepo.mirrorRoom(mine)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
    }

    // Pemantau chat: notifikasi muncul walau user sedang di tab lain / app
    // di background. CS punya channel notifikasi sendiri.
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        try { ChatWatch.start(context, uid) } catch (e: Exception) { }
    }

    // Rapikan ID user (ids/u, ids/i, pub) setiap app dibuka. Akun pemilik
    // dipaksa memakai ID 100001 supaya Customer Service selalu ketemu.
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        try {
            UserDirectory.mulaiIdMewah()
            val baru = UserDirectory.perbaikiId(context, uid)
            if (baru.isNotBlank() && baru != userId) userId = baru
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }

    // Nomor ID dipantau langsung dari Realtime Database: begitu panel developer
    // mengganti ID, tampilan di HP ikut berganti tanpa membuka ulang aplikasi.
    DisposableEffect(uid) {
        val reg = if (uid.isBlank()) null else try {
            Rtdb.listen(Rtdb.ref("ids/u/$uid")) { snap ->
                val baru = (snap.value as? String)?.takeIf { it.isNotBlank() && it != "null" }
                if (baru != null && baru != userId) {
                    userId = baru
                    context.getSharedPreferences("userid", android.content.Context.MODE_PRIVATE)
                        .edit().putString(uid, baru).apply()
                    UserCache.forget(uid)
                }
            }
        } catch (e: Exception) { null }
        onDispose { reg?.remove() }
    }

    // Sapu chat lama sekali sehari supaya chat tidak menumpuk jadi sampah.
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        try { ChatBersih.otomatis(context, uid) } catch (e: Exception) { }
    }

    // Medal SVIP disimpan di RTDB. Muat sejak awal supaya medal yang dipasang
    // tidak sempat dianggap kosong saat app baru dibuka (dulu tampak hilang).
    LaunchedEffect(uid) {
        if (uid.isNotBlank()) SvipInv.observe(uid)
    }

    // Hadiah cek-in yang tertunda (server lambat waktu klaim) dikirim ulang diam-diam.
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        try { SigninRepo.retryPending(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        // Permintaan reset nama dari panel manager diterapkan di sini.
        try { PanelStaffRepo.applyPendingNameReset(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        try { PanelStaffRepo.applyPendingPhotoReset(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }

    // Perintah reset foto juga dipantau LANGSUNG. Dulu hanya diperiksa saat
    // aplikasi dibuka, jadi reset dari panel tidak terasa sampai app ditutup.
    var resetFotoTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        try {
            val reg = Rtdb.listen(Rtdb.ref("photoReset/$uid")) { s ->
                if (s.exists()) resetFotoTick = resetFotoTick + 1
            }
            kotlinx.coroutines.awaitCancellation()
            reg.remove()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
    }
    var resetNamaTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        try {
            val reg = Rtdb.listen(Rtdb.ref("nameReset/$uid")) { s ->
                if (s.exists()) resetNamaTick = resetNamaTick + 1
            }
            kotlinx.coroutines.awaitCancellation()
            reg.remove()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
    }
    LaunchedEffect(resetNamaTick) {
        if (resetNamaTick > 0) {
            try { PanelStaffRepo.applyPendingNameReset(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
    }

    LaunchedEffect(resetFotoTick) {
        if (resetFotoTick > 0) {
            try { PanelStaffRepo.applyPendingPhotoReset(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
    }

    // Cek in harian: kalau hari ini belum klaim, tampilkan dialog otomatis.
    // Diperiksa sekali per tanggal: sesudah klaim tidak muncul lagi sampai
    // tanggal berganti (pukul 00.00), lalu muncul sekali untuk hari berikutnya.
    var signinTanggal by remember { mutableStateOf("") }
    LaunchedEffect(uid) {
        if (uid.isEmpty()) return@LaunchedEffect
        while (true) {
            val hariIni = SigninRepo.today()
            if (hariIni != signinTanggal) {
                try {
                    val cfg = SigninRepo.loadCfg()
                    val st = SigninRepo.loadState(uid)
                    if (cfg.enabled && SigninRepo.canClaim(st)) showSignin = true
                    signinTanggal = hariIni
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) { }
            }
            // Cek tiap menit apakah tanggal sudah berganti (tengah malam).
            kotlinx.coroutines.delay(60_000L)
        }
    }

    // Muat profil dari Firestore, pastikan ID pengguna (mulai 100000) ada, lalu publikasikan.
    LaunchedEffect(uid) {
        // Katalog (gift/store/VIP) dimuat PALING AWAL, tidak bergantung proses lain,
        // supaya gift bawaan selalu tampil walau Firestore limit/koneksi bermasalah.
        VipAssets.load()
        // Setelah login uid berubah: listener katalog yang dipasang sebelum login
        // ditolak database, jadi muat ulang paksa supaya lencana/frame kiriman
        // panel langsung terbaca.
        StoreCatalog.start(force = uid.isNotEmpty())
        GiftCatalog.start()
        // Pemanas aset: efek masuk, banner, bingkai, gelembung, dan lencana diunduh
        // di latar belakang begitu aplikasi terbuka, jadi saat masuk room semuanya
        // sudah siap dan tidak ada unduhan berjalan di layar room.
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                kotlinx.coroutines.delay(1500L)
                VipAssets.panaskan(StoreCatalog.semuaAset())
                // Katalog Store sering datang belakangan dari server: ulangi sekali
                // setelah jeda supaya item kiriman panel ikut dipanaskan.
                kotlinx.coroutines.delay(6000L)
                VipAssets.panaskan(StoreCatalog.semuaAset())
            } catch (e: kotlinx.coroutines.CancellationException) {
            } catch (e: Exception) {
            }
        }
        if (uid.isEmpty()) return@LaunchedEffect
        ProfileRepo.loadRemote()?.let {
            profile = it
            ProfileRepo.saveLocal(context, user.email, it)
        }
        // Akun baru wajib mengisi profil dulu. Null (tidak pasti) = jangan ganggu.
        try {
            val lokalAda = profile.gender.isNotBlank()
            val sudah = ProfileRepo.isWelcomed(uid, lokalAda)
            if (sudah == false) needWelcome = true
            else if (sudah == true && !lokalAda) { /* akun lama, biarkan */ }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
        welcomeChecked = true
        // Daftar akun: ID dibuat lewat Realtime Database; coba sampai 3x.
        // userId awalnya "..." (placeholder), jadi dianggap BELUM ADA sampai angka asli terisi.
        fun idReady() = userId.isNotBlank() && userId != "..." && userId.all { it.isDigit() }
        repeat(6) { attempt ->
            if (idReady()) return@repeat
            try {
                userId = UserDirectory.ensureUserId(context, uid)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == 5) Toast.makeText(context, tr("Gagal membuat ID: ${e.message}"), Toast.LENGTH_LONG).show()
                // Jeda pendek: biasanya percobaan kedua langsung berhasil,
                // jadi tidak perlu menahan layar 1,5 detik tiap gagal.
                else kotlinx.coroutines.delay(600L)
            }
        }
        try {
            UserDirectory.publish(context, user, profile)
            PublicSync.push(uid)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
        // SVIP offline: sinkronkan toggle yang tersimpan lokal saat kuota/koneksi kembali.
        try { SvipRepo.resync(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        // Status online (SVIP5 Hide Online Status): online = true selama app hidup,
        // otomatis false saat app mati. Hide Online = tidak menulis status sama sekali.
        try {
            val s = Rtdb.ref("status/$uid")
            if (SvipRepo.myOn(uid, "hideOnline", 5)) {
                s.removeValue()
            } else {
                s.onDisconnect().setValue(false)
                s.setValue(true).await()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }

    // Item VIP otomatis masuk My Item, termasuk VIP yang dibeli sebelumnya
    LaunchedEffect(wallet.vip, wallet.vipUntil, wallet.inv.size) {
        if (uid.isNotEmpty()) LvRepo.backfillVip(uid, wallet)
    }

    fun updateProfile(new: ProfileData) {
        profile = new
        ProfileRepo.saveLocal(context, user.email, new)
        // Langsung ke profil publik (RTDB) TANPA menunggu server lain, supaya
        // ganti nama/foto/bio terlihat di layar orang lain dalam beberapa detik.
        scope.launch {
            try { PublicSync.pushFast(uid, null, profil = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
        scope.launch {
            ProfileRepo.saveRemote(new)?.let {
                Toast.makeText(context, tr("Tersimpan di perangkat, gagal sinkron: ${it.message}"), Toast.LENGTH_LONG).show()
            }
            UserDirectory.publish(context, user, new)
            // Nama di bawah nama room ikut berganti saat profil disimpan.
            RoomRepo.syncOwnerName(uid, new.nickname.ifBlank { user.name })
        }
    }

    // Setiap aplikasi dibuka, samakan nama room dengan nama profil terbaru
    // (memperbaiki room yang namanya masih tersimpan dari versi lama).
    androidx.compose.runtime.LaunchedEffect(uid, myName) {
        if (myName.isNotBlank()) RoomRepo.syncOwnerName(uid, myName)
    }

    // Muat config background tab: cache lokal dulu (instan), lalu refresh RTDB.
    LaunchedEffect(Unit) {
        TabBgs.loadLocal(context)
        TabBgs.refresh()
    }

    // Panaskan katalog lencana dan aset VIP sejak aplikasi dibuka, supaya medal
    // dan lencana di baris mengetik serta di sheet tidak menunggu lama.
    LaunchedEffect(Unit) {
        try { StoreCatalog.start() } catch (e: Exception) { }
        try { VipAssets.load() } catch (e: Exception) { }
    }

    // Loading singkat setiap berpindah halaman, supaya transisi terasa jelas.

    CompositionLocalProvider(LocalActions provides actions) {
        Box(Modifier.fillMaxSize()) {
            // Background mengikuti tab yang sedang aktif (diatur dari Panel Developer).
            TabBackground(items[selected].label.lowercase())
            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    // Latar bilah bawah diatur dari Panel Developer: default (hitam),
                    // transparan (latar tab ikut terlihat), gambar upload, atau gradien.
                    val navCfg = TabBgs.current[NAV_KEY] ?: TabBg()
                    val navMode = navCfg.mode
                    Box(
                        Modifier.fillMaxWidth().then(
                            when (navMode) {
                                "image" -> if (navCfg.url.isBlank()) Modifier.background(Color(0xFF0B0B0B)) else Modifier
                                "gradient" -> Modifier.background(
                                    Brush.verticalGradient(
                                        listOf(
                                            parseHexColor(navCfg.c1, Color(0xFF1A0B2E)),
                                            parseHexColor(navCfg.c2, Color(0xFF0B0B0B)),
                                        )
                                    )
                                )
                                "transparan" -> Modifier.background(Color(0x44000000))
                                else -> if (selected == 4 && activeRoom == null) Modifier else Modifier.background(Color(0xFF0B0B0B))
                            }
                        ),
                    ) {
                        if (navMode == "image" && navCfg.url.isNotBlank()) {
                            AsyncImage(
                                model = navCfg.url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                            )
                            // Lapisan gelap tipis supaya ikon dan tulisan tetap terbaca.
                            Box(Modifier.matchParentSize().background(Color(0x66000000)))
                        }
                        NavigationBar(containerColor = Color.Transparent) {
                        items.forEachIndexed { index, item ->
                            NavigationBarItem(
                                selected = selected == index,
                                onClick = { if (index == 2) familyFull = true else selected = index },
                                icon = { Icon(painterResource(item.icon), contentDescription = item.label, Modifier.size(45.dp), tint = Color.Unspecified) },
                                label = { Text(tr(item.label)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.Black,
                                    selectedTextColor = Gold,
                                    indicatorColor = Color(0xFF2ED573),
                                    unselectedIconColor = Color(0xFF9A9A9A),
                                    unselectedTextColor = Color(0xFF9A9A9A),
                                ),
                            )
                        }
                        }
                    }
                },
            ) { padding ->
                // Tab profil memakai header sampai ke bawah status bar, jadi tanpa padding atas.
                val contentPadding = if (selected == 4) {
                    PaddingValues(bottom = padding.calculateBottomPadding())
                } else {
                    padding
                }
                Box(Modifier.fillMaxSize().padding(contentPadding)) {
                    // Geseran tab TANPA menggandakan halaman. Dulu memakai
                    // AnimatedContent yang menyusun dua tab sekaligus (tab lama dan
                    // tab baru) selama animasi, dan itu membuat HP berat serta
                    // tersendat. Sekarang hanya satu tab yang disusun, lalu
                    // digeser sedikit lewat lapisan gambar: ringan, tetap halus.
                    val geserTab = remember { androidx.compose.animation.core.Animatable(0f) }
                    var tabSebelum by remember { mutableStateOf(selected) }
                    LaunchedEffect(selected) {
                        val maju = selected > tabSebelum
                        tabSebelum = selected
                        geserTab.snapTo(if (maju) 0.14f else -0.14f)
                        geserTab.animateTo(0f, tween(190))
                    }
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            translationX = geserTab.value * size.width
                            alpha = 1f - (kotlin.math.abs(geserTab.value) * 1.6f).coerceIn(0f, 0.3f)
                        },
                    ) {
                    when (selected) {
                        0 -> KecilkanKonten(0.88f) {
                            PartyTab(
                                myUid = uid,
                                myName = myName,
                                onSearch = { overlay = OV_SEARCH },
                                onCheckin = { showSigninManual = true },
                                onEnterRoom = ::enterRoom,
                            )
                        }
                        1 -> KecilkanKonten(0.92f) {
                            MomentTab(
                                myUid = uid,
                                onPost = { overlay = OV_POST },
                                onComments = { commentMoment = it },
                            )
                        }
                        2 -> KecilkanKonten(0.90f) { FamilyTabScreen(myUid = uid, myName = myName, myAvatar = profile.avatarB64, myId = userId, myCoins = wallet.coins) }
                        3 -> KecilkanKonten(0.92f) { ChatListTab(myUid = uid) }
                        else -> androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                            isRefreshing = refreshingTab,
                            onRefresh = muatUlang,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                        ProfileTab(
                            user = user,
                            profile = profile,
                            userId = userId,
                            onEditClick = { overlay = OV_EDIT },
                            onInviteClick = { overlay = OV_INVITE },
                            onSettingsClick = { overlay = OV_SETTINGS },
                            onSignOutClick = onSignOutClick,
                            coins = wallet.coins,
                            following = following,
                            fans = fans,
                            onWalletClick = { showWallet = true },
                            onSellerPanelClick = { showSellerPanel = true },
                            onAgencyClick = { showAgency = true },
                            onProfileClick = { fullProfileUid = uid },
                            wallet = wallet,
                            onVipClick = { showVip = true },
                            onLevelClick = { showLevel = true },
                            onStoreClick = { showStore = true },
                            onGloryClick = { showGlory = true },
                            onPropsClick = { showProps = true },
                            onFamilyClick = { selected = 2 },
                            onFansClick = { followList = uid to FOLLOW_MODE_FANS },
                            onFollowingClick = { followList = uid to FOLLOW_MODE_FOLLOWING },
                        )
                        }
                    }
                    }
                }
            }

            // Halaman masuk dan keluar dengan geseran murah, satu komposisi saja.
            val geserLayar = remember { androidx.compose.animation.core.Animatable(0f) }
            var layarSebelum by remember { mutableStateOf(overlay) }
            LaunchedEffect(overlay) {
                val buka = overlay != OV_NONE
                val baru = layarSebelum == OV_NONE && buka
                layarSebelum = overlay
                if (buka) {
                    geserLayar.snapTo(if (baru) 0.22f else 0f)
                    geserLayar.animateTo(0f, tween(200))
                } else {
                    geserLayar.animateTo(0.22f, tween(180))
                    geserLayar.snapTo(0f)
                }
            }
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = geserLayar.value * size.width
                    alpha = 1f - (kotlin.math.abs(geserLayar.value) * 1.4f).coerceIn(0f, 0.35f)
                },
            ) {
            when (overlay) {
                OV_EDIT -> EditProfileScreen(
                    user = user,
                    userId = userId,
                    profile = profile,
                    onChange = ::updateProfile,
                    onBack = { overlay = OV_NONE },
                )
                OV_SETTINGS -> SettingsScreen(
                    user = user,
                    userId = userId,
                    onSignOut = onSignOutClick,
                    onBack = { overlay = OV_NONE },
                )
                OV_INVITE -> InviteScreen(
                    uid = uid,
                    myUserId = userId,
                    onBack = { overlay = OV_NONE },
                )
                OV_SEARCH -> UserSearchScreen(
                    myUserId = userId,
                    onBack = { overlay = OV_NONE },
                    onEnterRoom = { r -> overlay = OV_NONE; enterRoom(r) },
                )
                OV_POST -> PostMomentScreen(
                    uid = uid,
                    name = myName,
                    onBack = { overlay = OV_NONE },
                )
            }
            }

            // Halaman reward room (Koin banyak): dibuka dari ikon di dalam room
            // atau dari banner di atas tab Party.
            if (RewardRoomOpen.terbuka) {
                Box(Modifier.fillMaxSize().zIndex(40f)) {
                    RewardRoomScreen(myUid = uid, onClose = { RewardRoomOpen.terbuka = false })
                }
            }

            // Banner roket: kelihatan di mana pun, bisa diketuk untuk masuk ke room
            // yang sedang meluncurkan roket.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                RocketLiveBanner(
                    currentRoomId = activeRoom?.id,
                    onOpen = { rid -> RoomDeepLink.pendingRoomId = rid },
                )
            }

            val room = activeRoom
            if (room != null) {
                key(room.id) { AgoraRoomBridge(roomId = room.id, myUid = uid) }
                // Room TIDAK dibuang saat diminimize, hanya disembunyikan. Dulu room
                // dibuang lalu dibuat ulang saat bulatan diketuk, akibatnya layar
                // dimuat dari awal, "masuk kamar" terkirim lagi, efek masuk dan banner
                // diputar ulang, dan riwayat chat ikut hilang. Padahal kita masih di room.
                // key(room.id): pindah/masuk ulang room selalu mulai dari state bersih (tanpa draft)
                key(room.id) {
                    // Saat diminimize, room tetap hidup tetapi diperkecil jadi 0 piksel:
                    // tidak menutupi layar dan tidak menghalangi sentuhan ke tab di bawahnya.
                    // (Dulu hanya dibuat transparan lalu memblokir semua sentuhan, jadi
                    // halaman Party terlihat tetapi tidak bisa disentuh.)
                    // clipToBounds: tanpa ini frame/efek yang digambar anak room tetap
                    // tampak menempel di pojok kiri atas walau induknya 0 piksel.
                    Box(
                        (if (minimized) Modifier.size(0.dp) else Modifier.fillMaxSize())
                            .clipToBounds(),
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalRoomMinimized provides minimized) {
                            RoomScreen(
                                roomId = room.id,
                                myUid = uid,
                                myName = myName,
                                myAvatarB64 = profile.avatarB64,
                                onExit = ::exitRoom,
                                onMinimize = { minimized = true },
                                initialRoom = room,
                            )
                        }
                    }
                }
                if (minimized) {
                    FloatingRoomBubble(room = room, onClick = { minimized = false })
                }
            }

            // Dompet, Level Center, dan VIP Center diperkecil 86% supaya rapi di semua device.
            // Tab Family: masuk halaman penuh, bilah bawah dan tab lain ikut tertutup.
            if (familyFull) {
                androidx.activity.compose.BackHandler { familyFull = false }
                Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0B))) {
                    FamilyTabScreen(
                        myUid = uid, myName = myName, myAvatar = profile.avatarB64, myId = userId,
                        myCoins = wallet.coins,
                        onExit = { familyFull = false },
                        onChat = { u -> familyFull = false; chatWith = u },
                    )
                }
            }
            if (showWallet) KecilkanKonten {
                WalletScreen(
                    uid = uid,
                    wallet = wallet,
                    onRefresh = muatUlang,
                    onBack = { showWallet = false },
                    onSellerClick = { showSellers = true },
                )
            }
            if (showLevel) KecilkanKonten { LevelScreen(user = user, profile = profile, wallet = wallet, uid = uid, onBack = { showLevel = false }) }
            if (showVip) KecilkanKonten { VipScreen(uid = uid, wallet = wallet, onBack = { showVip = false }) }
            if (showGlory) GloryMedalScreen(uid = uid, wallet = wallet, onBack = { showGlory = false })
            if (showProps) {
                PropsScreen(
                    myUid = uid,
                    onBack = { showProps = false },
                    onWalletChanged = { muatUlang() },
                )
            }
            if (showSellers) {
                SellerListScreen(
                    onBack = { showSellers = false },
                    onChat = { s ->
                        chatWith = PublicUser(
                            userId = "",
                            uid = s.uid,
                            name = s.namaTampil,
                            countryCode = "ID",
                            bio = "",
                            avatarB64 = s.avatarB64,
                            photoUrl = (s.avatarUrl.ifBlank { s.photo }).takeIf { it.startsWith("http") },
                        )
                    },
                )
            }
            if (showAgency) {
                AgencyScreen(onBack = { showAgency = false })
            }
            if (showSellerPanel) {
                SellerPanelScreen(
                    myUid = uid,
                    myName = myName,
                    myPhoto = user.photoUrl ?: "",
                    onBack = { showSellerPanel = false },
                    onWalletChanged = { muatUlang() },
                )
            }
            if (showStore) {
                StoreScreen(
                    uid = uid,
                    wallet = wallet,
                    onOpenVip = {
                        showStore = false
                        showVip = true
                    },
                    onBack = { showStore = false },
                )
            }
            commentMoment?.let {
                MomentCommentsPanel(m = it, myUid = uid, myName = myName, onDismiss = { commentMoment = null })
            }
            sheetUid?.let {
                UserProfileSheet(
                    uid = it,
                    myUid = uid,
                    onDismiss = { sheetUid = null },
                    onChat = { u ->
                        chatWith = u
                        sheetUid = null
                    },
                    onFollowChanged = { followTick++ },
                    onOpenFull = {
                        fullProfileUid = it
                        sheetUid = null
                    },
                )
            }
            fullProfileUid?.let {
                OtherProfileScreen(
                    uid = it,
                    myUid = uid,
                    onBack = { fullProfileUid = null },
                    onChat = { u ->
                        chatWith = u
                        fullProfileUid = null
                    },
                    onFansClick = { followList = it to FOLLOW_MODE_FANS },
                    onFollowingClick = { followList = it to FOLLOW_MODE_FOLLOWING },
                    onEnterLiveRoom = { rid ->
                        fullProfileUid = null
                        scope.launch { RoomRepo.getRoom(rid)?.let { enterRoom(it) } }
                    },
                )
            }
            followList?.let { (fUid, fMode) ->
                FollowListScreen(
                    uid = fUid,
                    mode = fMode,
                    myUid = uid,
                    onBack = { followList = null },
                    onOpenUser = { fullProfileUid = it },
                )
            }
            // Banner cashback terpisah dari banner gift biasa.
            GlobalCashbackBanner(currentRoomId = activeRoom?.id) { quick ->
                if (quick.id.isNotBlank()) {
                    enterRoom(quick)
                }
            }
            GlobalGiftBanner(currentRoomId = activeRoom?.id) { quick ->
                if (quick.id.isNotBlank()) {
                    // Masuk SEKETIKA dari data di banner (tanpa menunggu database),
                    // lalu RoomScreen melengkapi foto/pengumuman dari RTDB/Firestore.
                    enterRoom(quick)
                    scope.launch {
                        val full = RoomRepo.getRoom(quick.id)
                        if (full != null && activeRoom?.id == full.id) activeRoom = full
                    }
                }
            }
            // Banner Lucky Bag "World": tampil di semua room dan tab, ukurannya naik
            // sesuai nominal. Ketuk = masuk ke room pengirim.
            LuckyBagGlobalBanner(currentRoomId = activeRoom?.id) { quick ->
                if (quick.id.isNotBlank()) {
                    // Masuk SEKETIKA dari data di banner, lalu room dilengkapi dari
                    // database (sama seperti banner gift).
                    enterRoom(quick)
                    scope.launch {
                        val full = RoomRepo.getRoom(quick.id)
                        if (full != null && activeRoom?.id == full.id) activeRoom = full
                    }
                }
            }
            // Banner pemenang game (terbang dari kanan ke kiri). Dipasang di
            // lapisan paling atas layar utama, jadi ikut tampil di dalam room,
            // bukan hanya di tab Party.
            GameWinBannerHost()
            // Pendaftaran akun baru: menutup seluruh layar sampai selesai diisi.
            if (needWelcome) {
                WelcomeProfileScreen(
                    user = user,
                    initial = profile,
                    onDone = { done ->
                        needWelcome = false
                        updateProfile(done)
                        scope.launch { ProfileRepo.markWelcomed(uid) }
                    },
                )
            }
            kickNote?.let { b ->
                AlertDialog(
                    onDismissRequest = { kickNote = null },
                    containerColor = Color(0xFF1E1A16),
                    title = { Text(tr("Anda telah di kick dari room ⚠️"), color = Color(0xFFFF7043), fontWeight = FontWeight.Bold) },
                    text = {
                        Text(
                            (if (b.until <= 0L) tr("Kick permanen. Owner bisa membuka kick lewat Daftar hitam.")
                            else tr("Kick sementara, ") + b.sisa() + ". " + tr("Owner bisa membuka kick lebih awal lewat Daftar hitam."))
                                + "\n\n" + tr("Room: ") + (b.name.ifBlank { tr("room ini") }),
                            color = Color(0xFFD8D3C6), fontSize = 13.sp,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { kickNote = null }) {
                            Text(tr("Oke"), color = Color(0xFFFFC65C), fontWeight = FontWeight.Bold)
                        }
                    },
                )
            }
            if (showSignin || showSigninManual) {
                SigninDialog(
                    uid = uid,
                    balance = wallet.coins,
                    vipTier = if (vipActive(wallet.vip, wallet.vipUntil)) wallet.vip else 0,
                    manual = showSigninManual,
                    onClose = { showSignin = false; showSigninManual = false },
                    onClaimed = { gained ->
                        scope.launch {
                            try {
                                wallet = SupaRepo.get(uid).wallet ?: wallet
                                WalletRepo.emitBackup(uid, wallet.copy(coins = wallet.coins + gained))
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                            }
                        }
                    },
                )
            }
            chatWith?.let {
                ChatScreen(
                    myUid = uid,
                    myName = myName,
                    myId = userId,
                    other = it,
                    onBack = { chatWith = null },
                )
            }
            // Muncul saat data internet mati: "Jaringan kurang kuat~"
            NetworkBanner()
            BanGate(uid = uid, onSignOut = onSignOutClick, onBanned = { if (activeRoom != null) exitRoom() })
            UpdateGate()
            // Banner pemenang game: terbang paling atas, jadi kelihatan di dalam
            // room maupun di semua tab lain.
            Box(Modifier.fillMaxSize().zIndex(55f)) {
                GameWinBannerHost(Modifier.align(Alignment.TopCenter))
            }
            // Jendela kecil (PiP): cukup foto dan nama room, bukan seluruh layar.
            if (Pip.aktif) {
                activeRoom?.let { r -> PipRoomCard(r) }
            }

        }
    }
}

/**
 * Isi jendela kecil (Picture-in-Picture): foto room, nama, dan penanda masih
 * tersambung. Seluruh layar lain tidak digambar supaya ringan dan tidak
 * menghalangi jendela kecil.
 */
@Composable
private fun PipRoomCard(room: RoomInfo) {
    val bmp = rememberRoomPhoto(room)
    Box(
        Modifier.fillMaxSize().background(Color.Black).zIndex(70f),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E1E1E))
                    .border(2.dp, Gold, CircleShape),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                room.name.ifBlank { tr("Room") },
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Text(tr("Masih di room"), color = Gold, fontSize = 10.sp)
        }
    }
}

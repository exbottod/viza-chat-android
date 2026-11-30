package com.vizachat.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.clickable
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pembaruan aplikasi. Setiap build menulis nomor versinya ke docs/build-info.json
 * (disajikan GitHub Pages). Saat aplikasi dibuka, nomor itu dibandingkan dengan
 * versi terpasang; kalau lebih baru, muncul dialog "Perbarui sekarang / Nanti".
 * Unduhan diambil dari link rilis terbaru, sesuai arsitektur HP.
 */
/**
 * Pemeriksa versi + pemasang pembaruan.
 *
 * Pembaruan kecil: unduh file selisih (~4 MB), gabung dengan APK terpasang,
 * periksa sidik jari, lalu pasang. Gagal di tengah jalan -> unduh APK penuh.
 */
/** Pemicu cek pembaruan manual dari halaman Tentang. */
object UpdateMinta {
    var nomor by androidx.compose.runtime.mutableStateOf(0)
        private set

    /** Paksa cek ulang: hapus tundaan "Nanti" lalu naikkan nomor pemicu. */
    fun cekSekarang(ctx: Context) {
        try {
            ctx.getSharedPreferences("app_update", Context.MODE_PRIVATE).edit()
                .remove("skip_v").remove("skip_at").apply()
        } catch (e: Exception) { }
        nomor++
    }
}

object AppUpdate {
    private const val INFO_URL = "https://raw.githubusercontent.com/exbottod/viza-chat-android/main/docs/unduh/build-info.json"
    /**
     * Pengaturan dari panel developer (menu Setting > General > App Setting):
     * versi terbaru, link unduh APK, versi minimum, dan catatan. Dibaca lebih
     * dulu daripada feed GitHub, jadi versi dan link bisa diganti dari panel
     * tanpa membangun APK baru. Kalau server tidak menjawab, feed GitHub yang
     * dipakai seperti biasa.
     */
    private const val PANEL_CFG_URL = "https://viza.43-156-99-4.sslip.io/app-cfg.json"
    private const val NOTE_URL = "https://raw.githubusercontent.com/exbottod/viza-chat-android/main/docs/unduh/update-note.txt"
    private const val REL = "https://raw.githubusercontent.com/exbottod/viza-chat-android/main/docs/unduh/patch/"
    /**
     * APK penuh disajikan VPS sendiri (tanpa login, unduhan lebih ringan
     * karena hanya untuk jenis HP yang dipakai). GitHub dipakai sebagai
     * cadangan kalau APK di VPS tertinggal dari versi yang diumumkan.
     */
    private const val VPS_UNDUH = "https://github.com/exbottod/viza-chat-android/releases/latest/download"
    private const val APK_CADANGAN = "$VPS_UNDUH/viza-chat-arm64.apk"
    /**
     * Satu alamat unduhan resmi yang selalu menunjuk rilis terbaru.
     * Hosting viza-chat.web.app mengalihkan /download ke APK arm64 rilis
     * terakhir, jadi link ini tidak perlu diganti tiap versi.
     */
    private const val UNDUH_WEB =
        "https://github.com/exbottod/viza-chat-android/releases/latest/download/viza-chat-arm64.apk"

    /** Alamat APK penuh sesuai prosesor HP: arm64, armv7, atau universal. */
    private fun apkBase(): String {
        val abi = try { android.os.Build.SUPPORTED_ABIS.toList() } catch (e: Exception) { emptyList<String>() }
        return when {
            else -> UNDUH_WEB
        }
    }

    /** versionCode aplikasi yang terpasang di HP ini. */
    private fun installedCode(ctx: Context): Long = try {
        val i = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) i.longVersionCode
        else @Suppress("DEPRECATION") i.versionCode.toLong()
    } catch (e: Exception) { 0L }

    /** Benar kalau berkas APK ini lebih baru dari versi yang terpasang. */
    private fun lebihBaru(ctx: Context, berkas: File): Boolean = try {
        val pm = ctx.packageManager
        val baru = pm.getPackageArchiveInfo(berkas.absolutePath, 0)
        val lama = pm.getPackageInfo(ctx.packageName, 0)
        fun kode(i: android.content.pm.PackageInfo?): Long {
            if (i == null) return 0L
            return if (android.os.Build.VERSION.SDK_INT >= 28) i.longVersionCode
            else @Suppress("DEPRECATION") i.versionCode.toLong()
        }
        kode(baru) > kode(lama)
    } catch (e: Exception) { false }
    private const val PATCH_URL = "https://raw.githubusercontent.com/exbottod/viza-chat-android/main/docs/unduh/patch-info.json"

    class Info(
        val version: String,
        val notes: String,
        val url: String,
        val patch: Patch? = null,
        /** Benar kalau versi terpasang di bawah versi minimum: "Nanti" disembunyikan. */
        val wajib: Boolean = false,
        /** Sidik jari APK penuh untuk jenis HP ini, untuk menolak unduhan terpotong. */
        val shaApk: String = "",
    )

    /**
     * File selisih untuk update kecil. Hanya dipakai kalau versi yang
     * terpasang sama persis dengan versi dasar patch; kalau tidak cocok,
     * aplikasi otomatis unduh APK penuh.
     */
    class Patch(val langkah: List<Langkah>) {
        /** Total ukuran semua langkah, untuk tulisan di dialog. */
        val ukuran: Long = langkah.sumOf { it.ukuran }
    }

    /** Satu bagian rantai: patch dari versi A ke versi B. */
    /**
     * Satu langkah patch. [sha256] adalah sidik jari BERKAS PATCH (untuk memastikan
     * unduhannya utuh), sedangkan [shaHasil] sidik jari APK hasil gabungan. Dulu
     * hanya ada satu nilai dan yang diperiksa APK hasil, padahal isinya sidik jari
     * berkas patch, jadi pemeriksaan selalu gagal dan unduhan kecil tidak pernah
     * dipakai. [shaHasil] kosong untuk entri lama.
     */
    class Langkah(
        val url: String,
        val ukuran: Long,
        val sha256: String,
        val shaHasil: String = "",
    )

    /** "1.0.683" -> 683. Nomor terakhir dipakai sebagai urutan build. */
    /**
     * Nilai urut versi. Angka terakhir yang sudah melewati 999 dipindah ke
     * kelompok minor, jadi "1.0.1015" dihitung sama dengan "1.1.15" dan tetap
     * lebih kecil dari "1.1.16".
     */
    fun build(v: String): Int {
        val bagian = v.trim().split('.').map { it.toIntOrNull() ?: 0 }
        val mayor = bagian.getOrElse(0) { 0 }
        var minor = bagian.getOrElse(1) { 0 }
        var patch = bagian.getOrElse(2) { 0 }
        if (patch >= 1000) { minor += patch / 1000; patch %= 1000 }
        return (mayor * 1000 + minor) * 1000 + patch
    }

    /**
     * Versi terpasang pada HP ini.
     */
    /**
     * Versi dasar tertua yang masih punya jalur unduhan kecil. Pengguna dengan
     * versi lebih tua dari ini tidak akan pernah mendapat patch, jadi dialog
     * pembaruan harus menawarkan APK penuh supaya mereka tidak tertinggal.
     */
    @Volatile
    var versiDasar: String = ""

    fun installedVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    /**
     * Ruang penyimpanan yang masih bebas, dalam MB.
     *
     * Dipakai sebelum memasang: kalau ruang hampir habis, Android menolak
     * dengan pesan "terjadi masalah saat mengurai paket" yang membingungkan.
     * Lebih baik diberi tahu sejak awal apa yang harus dibersihkan.
     */
    fun ruangBebasMb(ctx: Context): Long = try {
        val st = android.os.StatFs(ctx.filesDir.path)
        st.availableBlocksLong * st.blockSizeLong / (1024L * 1024L)
    } catch (e: Exception) { -1L }

    /** Hapus sisa berkas unduhan lama supaya tidak menumpuk di cache. */
    fun bersihkanSisa(ctx: Context) {
        try {
            val dir = File(ctx.cacheDir, "update")
            dir.listFiles()?.forEach { f -> try { f.delete() } catch (e: Exception) { } }
        } catch (e: Exception) { }
    }

    /** Sidik jari file, untuk memastikan hasil gabungan patch benar. */
    fun sha256(f: File): String = try {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    } catch (e: Exception) { "" }

    private fun kunci(): String {
        val abis = Build.SUPPORTED_ABIS.toList()
        return when {
            abis.any { it == "arm64-v8a" } -> "arm64"
            abis.any { it == "armeabi-v7a" } -> "armv7"
            else -> "universal"
        }
    }

    /**
     * Info patch untuk versi ini, atau null kalau tidak tersedia / tidak cocok.
     *
     * Manifest boleh memuat beberapa pasangan versi (dari -> ke). Kalau
     * pengguna melewatkan satu atau dua versi, aplikasi merangkai patch
     * berurutan sepanjang tersambung, jadi tetap unduh kecil, bukan APK penuh.
     */
    private fun patchInfo(versiBaru: String, versiTerpasang: String): Patch? = try {
        val c = URL(PATCH_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Cache-Control", "no-cache")
        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val kunciHp = kunci()

        // Semua pasangan disimpan sebagai daftar. Satu versi tujuan boleh
        // punya beberapa pasangan (dari versi dasar berbeda), jadi jangan
        // disimpan dalam peta berkunci versi tujuan: entri bisa saling menimpa
        // dan pengguna kehilangan unduhan kecil.
        val pasangan = ArrayList<JSONObject>()
        val arr = j.optJSONArray("patch")
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                if (e.optString("dari").isNotBlank() && e.optString("ke").isNotBlank()) pasangan.add(e)
            }
        } else {
            // Manifest bentuk lama: satu pasangan di level atas.
            val dari = j.optString("versi_lama")
            val ke = j.optString("versi_baru")
            if (dari.isNotBlank() && ke.isNotBlank()) pasangan.add(j)
        }

        versiDasar = pasangan
            .map { it.optString("dari") }
            .filter { it.isNotBlank() }
            .minByOrNull { build(it) } ?: ""

        var kini = versiTerpasang
        val langkah = ArrayList<Langkah>()
        var putaran = 0
        while (kini != versiBaru && putaran < 4) {
            // Ambil lompatan terdekat dari versi yang sedang dipegang, yang
            // benar-benar punya berkas patch untuk HP ini.
            val sambung = pasangan
                .filter { it.optString("dari") == kini }
                .filter { it.optJSONObject(kunciHp)?.optString("file")?.isNotBlank() == true }
            // Langkah langsung ke versi tujuan didahulukan, walau nama versinya
            // terlihat "turun" (mis. 1.1.51 -> 1.0.57). Setelah itu baru cari
            // lompatan terdekat yang urutannya naik.
            val calon = sambung.firstOrNull { it.optString("ke") == versiBaru }
                ?: sambung
                    .filter { it.optString("ke").let { k -> build(k) > build(kini) && build(k) <= build(versiBaru) } }
                    .minByOrNull { build(it.optString("ke")) } ?: break
            val entri = calon.optJSONObject(kunciHp) ?: break
            val nama = entri.optString("file")
            if (nama.isBlank()) break
            val tujuan = calon.optString("ke")
            langkah.add(
                Langkah(
                    REL + nama, entri.optLong("ukuran"),
                    entri.optString("sha256"), entri.optString("sha_hasil"),
                ),
            )
            kini = tujuan
            putaran++
        }
        if (kini != versiBaru || langkah.isEmpty()) null else Patch(langkah)
    } catch (e: Exception) { null }

    /** File APK yang cocok dengan HP ini (arm64, armv7, atau universal). */
    private fun apkName(): String {
        val abis = Build.SUPPORTED_ABIS.toList()
        return when {
            else -> "viza-chat-arm64.apk"
        }
    }

    /** Pengaturan panel: null kalau server belum bisa dihubungi atau isinya kosong. */
    private class CfgPanel(val versi: String, val versiMin: String, val apkUrl: String, val catatan: String)

    private fun cfgPanel(): CfgPanel? = try {
        val c = URL(PANEL_CFG_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 5000
        c.setRequestProperty("Cache-Control", "no-cache")
        val body = c.inputStream.bufferedReader().use { it.readText() }
        val j = JSONObject(body)
        val hasil = CfgPanel(
            versi = j.optString("versi").trim(),
            versiMin = j.optString("versiMin").trim(),
            apkUrl = j.optString("apkUrl").trim(),
            catatan = j.optString("catatan").trim(),
        )
        if (hasil.versi.isBlank()) null else hasil
    } catch (e: Exception) { null }

    suspend fun check(ctx: Context): Info? = withContext(Dispatchers.IO) {
        try {
            // Pengaturan panel didahulukan: versi dan link APK yang diisi owner
            // di menu Setting berlaku walau feed GitHub belum bergerak.
            val cfg = cfgPanel()
            // Feed GitHub dibaca terpisah supaya pengaturan panel tetap jalan
            // kalau halaman unduh sedang tidak bisa dihubungi.
            val j = try {
                val c = URL(INFO_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("Cache-Control", "no-cache")
                JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            } catch (e: Exception) { JSONObject() }
            val latest = (cfg?.versi ?: "").ifBlank { j.optString("versi") }
            if (latest.isBlank()) return@withContext null
            if (cfg == null && j.optString("status") != "ok") return@withContext null
            // Halaman unduh menulis versionCode APK ("kode"). Angka itu yang
            // dipakai memutuskan perlu memperbarui atau tidak, supaya penamaan
            // versi boleh berubah (mis. 1.1.51 menjadi 1.0.51) tanpa membuat
            // dialog pembaruan berhenti muncul di HP yang sudah terpasang.
            // Dua tanda dipakai bersama: versionCode (selalu naik) dan nama
            // versi. Dulu versionCode hanya dipakai kalau panel belum mengisi
            // versi, sehingga HP yang terpasang "1.1.51" menganggap "1.0.57"
            // lebih tua dan dialog pembaruan tidak pernah muncul.
            val kodeBaru = j.optLong("kode", 0L)
            val lebihKode = kodeBaru > 0L && kodeBaru > installedCode(ctx)
            val lebihNama = build(latest) > build(installedVersion(ctx))
            if (!lebihKode && !lebihNama) return@withContext null
            // Versi minimum dari panel: kalau terpasang di bawahnya, pembaruan wajib.
            val wajib = cfg != null && cfg.versiMin.isNotBlank() &&
                build(installedVersion(ctx)) < build(cfg.versiMin)
            // Catatan rilis: ambil dari daftar "fitur" bila ada.
            val notes = try {
                val arr = j.optJSONArray("fitur")
                val out = ArrayList<String>()
                if (arr != null) for (i in 0 until minOf(arr.length(), 3)) {
                    out.add(arr.getJSONObject(i).optString("nama"))
                }
                out.filter { it.isNotBlank() }.joinToString(" \u2022 ")
            } catch (e: Exception) { "" }
            // Catatan rilis ditulis sendiri dari panel. Dibaca dari cermin
            // publik (pub/_rocketCfg/updateNote) lebih dulu karena bisa
            // dibaca semua akun, lalu dari rocketCfg/updateNote, baru dari
            // daftar fitur build. Cara lama hanya membaca rocketCfg, sehingga
            // kalau rules menolak, dialog jatuh ke catatan build.
            val panelNote = try {
                kotlinx.coroutines.withTimeoutOrNull(6000L) {
                    val db = com.google.firebase.database.FirebaseDatabase.getInstance()
                    // Catatan per versi: tiap pembaruan bisa punya teks sendiri.
                    // Kalau versi ini belum punya catatan, pakai catatan umum.
                    // Titik pada nomor versi diganti "_" karena Realtime
                    // Database tidak mengizinkan "." di nama key.
                    val kunciVersi = latest.replace(".", "_")
                    val jalur = listOf(
                        "pub/_rocketCfg/notes/$kunciVersi",
                        "rocketCfg/notes/$kunciVersi",
                        "pub/_rocketCfg/updateNote",
                        "rocketCfg/updateNote",
                    )
                    var hasil = ""
                    for (j in jalur) {
                        val v = try {
                            db.getReference(j).get().await().getValue(String::class.java)
                        } catch (e: Exception) { null }
                        if (!v.isNullOrBlank()) { hasil = v; break }
                    }
                    hasil
                }?.trim().orEmpty()
            } catch (e: Exception) { "" }
            // Catatan dari file repo (docs/update-note.txt) dipakai lebih dulu
            // daripada daftar fitur otomatis. Jadi teks dialog bisa diatur
            // tanpa panel dan tanpa database.
            val catatanBuild = j.optString("catatan").trim()
            // Catatan langsung dari file (tanpa menunggu build baru): dibaca
            // dari halaman repo. Kalau panel gagal menulis ke database karena
            // rules, teks di file ini tetap tampil di dialog.
            val catatanFile = try {
                val c2 = URL(NOTE_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
                c2.connectTimeout = 6000
                c2.readTimeout = 6000
                c2.setRequestProperty("Cache-Control", "no-cache")
                c2.inputStream.bufferedReader().use { it.readText() }.trim()
            } catch (e: Exception) { "" }
            val akhir = (cfg?.catatan ?: "").ifBlank { panelNote.ifBlank {
                catatanFile.ifBlank {
                    catatanBuild.ifBlank { notes.ifBlank { "Perbaikan dan peningkatan untuk VIZA." } }
                }
            } }
            val terpasang = installedVersion(ctx)
            // Link APK dari panel dipakai apa adanya (sudah lengkap dengan
            // berkas arm64), selain itu pakai alamat bawaan sesuai jenis HP.
            val alamat = (cfg?.apkUrl ?: "").ifBlank { apkBase() }
            // Sidik jari APK penuh: unduhan yang terpotong (jaringan putus) dulu
            // tetap dianggap sah karena hanya dicek ukurannya, lalu Android
            // menolaknya dengan "Terjadi masalah saat mengurai paket".
            val shaApk = try {
                j.optJSONObject("abis")?.optJSONObject(kunci())?.optString("sha256").orEmpty()
            } catch (e: Exception) { "" }
            Info(latest, akhir, alamat, patchInfo(latest, terpasang), wajib, shaApk)
        } catch (e: Exception) { null }
    }

    /**
     * Unduh file ke folder cache update. [minimal] mencegah file rusak/terpotong
     * dianggap berhasil; untuk patch batasnya jauh lebih kecil dari APK.
     */
    private suspend fun unduh(
        ctx: Context,
        url: String,
        nama: String,
        minimal: Long,
        onProgress: (Int) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        try {
                val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
                val out = File(dir, nama)
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.instanceFollowRedirects = true
                c.connect()
                val total = c.contentLengthLong
                c.inputStream.use { ins ->
                    out.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var last = -1
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val p = (read * 100 / total).toInt()
                                if (p != last) { last = p; onProgress(p) }
                            }
                        }
                    }
                }
                if (out.length() < minimal) null else out
            } catch (e: Exception) { null }
        }

    /** Unduh APK penuh; [onProgress] 0..100. Mengembalikan file, atau null kalau gagal. */
    suspend fun download(ctx: Context, url: String, onProgress: (Int) -> Unit): File? =
        unduh(ctx, url, "VIZA-update.apk", 1_000_000L, onProgress)

    /**
     * Unduh APK penuh lalu pastikan versinya memang lebih baru. Kalau berkas
     * dari VPS ternyata versi lama (pemasangan akan ditolak Android), ambil
     * ulang dari rilis GitHub.
     */
    suspend fun downloadTerbaru(
        ctx: Context,
        url: String,
        onProgress: (Int) -> Unit,
        shaHarap: String = "",
    ): File? {
        // Unduhan dianggap sah hanya kalau versinya lebih baru DAN sidik jarinya
        // cocok dengan yang tercatat di halaman unduh.
        fun sah(f: File?): Boolean =
            f != null && lebihBaru(ctx, f) &&
                (shaHarap.isBlank() || sha256(f) == shaHarap)
        val utama = download(ctx, url, onProgress)
        if (sah(utama)) return utama
        if (utama != null) try { utama.delete() } catch (e: Exception) { }
        val cadangan = download(ctx, APK_CADANGAN, onProgress)
        if (sah(cadangan)) return cadangan
        return null
    }

    /**
     * Unduh patch lalu gabungkan dengan APK yang terpasang menjadi APK baru.
     * Kalau patch terdiri dari beberapa bagian, tiap bagian diterapkan
     * berurutan dan hasil tiap tahap diperiksa sidik jarinya. Gagal di tahap
     * mana pun -> file dibuang dan pemanggil memakai unduhan penuh.
     */
    suspend fun downloadPatch(ctx: Context, patch: Patch, onProgress: (Int) -> Unit): File? =
        withContext(Dispatchers.IO) {
            if (patch.langkah.isEmpty()) return@withContext null
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            val asli = File(ctx.applicationInfo.sourceDir)
            val total = patch.ukuran.coerceAtLeast(1L)
            var sudah = 0L
            var lama = asli
            for ((idx, step) in patch.langkah.withIndex()) {
                val mulai = sudah
                val berkas = unduh(ctx, step.url, "patch$idx.bin", 1024L) { p ->
                    val jalan = mulai + step.ukuran * p / 100L
                    onProgress((jalan * 100L / total).toInt().coerceIn(0, 99))
                } ?: return@withContext null
                // Berkas patch diperiksa dulu: unduhan yang terpotong jangan
                // sampai digabungkan.
                if (step.sha256.isNotBlank() && sha256(berkas) != step.sha256) {
                    try { berkas.delete() } catch (e: Exception) { }
                    return@withContext null
                }
                val hasil = File(dir, "VIZA-patch-$idx.apk")
                if (hasil.exists()) hasil.delete()
                val r = try {
                    BsPatch.terapkan(lama, berkas, hasil)
                } catch (e: Exception) {
                    null
                }
                try { berkas.delete() } catch (e: Exception) { }
                if (r == null || !r.ok || !hasil.exists()) {
                    if (hasil.exists()) hasil.delete()
                    return@withContext null
                }
                // Sidik jari APK hasil, bukan sidik jari berkas patch.
                if (step.shaHasil.isNotBlank() && sha256(hasil) != step.shaHasil) {
                    hasil.delete()
                    return@withContext null
                }
                // Hasil tahap sebelumnya dibuang supaya ruang tidak menumpuk.
                if (lama.absolutePath != asli.absolutePath) {
                    try { lama.delete() } catch (e: Exception) { }
                }
                lama = hasil
                sudah += step.ukuran
            }
            lama
        }

    /** Buka pemasang Android. Kalau izin "pasang dari aplikasi ini" belum ada, arahkan ke pengaturan. */
    fun install(ctx: Context, apk: File): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + ctx.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return false
            }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".updateprovider", apk)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        } catch (e: Exception) { false }
    }
}

/** Dialog pembaruan. Pasang sekali di MainScreen; muncul sendiri kalau ada versi baru. */
@Composable
fun UpdateGate() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<AppUpdate.Info?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1) }
    var error by remember { mutableStateOf("") }
    var apk by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(UpdateMinta.nomor) {
        dismissed = false
        val prefs = ctx.getSharedPreferences("app_update", Context.MODE_PRIVATE)
        // Dialog hanya muncul kalau patch kecil sudah siap. Selama patch belum
        // jadi (build masih membuat file selisih) atau tidak ada jalur patch
        // dari versi yang terpasang, dialog ditahan dan dicek ulang tiap
        // 2 menit, jadi pengguna tidak pernah disuruh unduh APK penuh 50 MB.
        var percobaan = 0
        while (percobaan < 30) {
            val found = AppUpdate.check(ctx)
            if (found == null) return@LaunchedEffect
            val kecil = found.patch
            // Versi terpasang lebih tua dari rantai patch yang tersedia:
            // tidak akan pernah ada unduhan kecil, jadi tawarkan APK penuh.
            // Tanpa ini pengguna lama tidak pernah melihat dialog pembaruan
            // dan selamanya memakai versi lama.
            val terlaluLama = AppUpdate.versiDasar.isNotBlank() &&
                AppUpdate.build(AppUpdate.installedVersion(ctx)) < AppUpdate.build(AppUpdate.versiDasar)
            // Kalau ternyata tidak ada patch untuk versi yang terpasang (misalnya
            // pengguna melewatkan beberapa versi), tetap tampilkan dialog dengan
            // APK penuh. Dulu dialog ditahan menunggu patch yang memang tidak akan
            // pernah ada, jadi pengguna tidak pernah melihat pemberitahuan update.
            if ((kecil != null && kecil.ukuran > 0) || terlaluLama || kecil == null) {
                // "Nanti" hanya menunda untuk versi yang sama selama 6 jam.
                val skipV = prefs.getString("skip_v", "") ?: ""
                val skipAt = prefs.getLong("skip_at", 0L)
                if (!found.wajib && skipV == found.version && System.currentTimeMillis() - skipAt < 6 * 3600_000L) return@LaunchedEffect
                info = found
                return@LaunchedEffect
            }
            percobaan++
            kotlinx.coroutines.delay(120_000L)
        }
    }

    val i = info ?: return
    if (dismissed) return

    // Pembaruan wajib tidak bisa ditutup dengan mengetuk di luar kotak.
    Dialog(onDismissRequest = { if (progress < 0 && !i.wajib) dismissed = true }) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF1B1B1B))
                .padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("\u2B07", color = Color(0xFFFFC21A), fontSize = 22.sp)
                Spacer(Modifier.width(12.dp))
                Text(tr("Update terbaru"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "v" + i.version + "\n" + i.notes,
                color = Color(0xFFD0D0D0),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            val kecil = i.patch
            if (kecil == null && i.patch == null) {
                Spacer(Modifier.height(8.dp))
                Text(tr("Unduhan penuh (sekali saja)"), color = Color(0xFFFFC21A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (kecil != null && kecil.ukuran > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("Unduhan kecil") + " ≈ " + "%.1f".format(kecil.ukuran / 1048576.0) + " MB" +
                        if (kecil.langkah.size > 1) " • " + kecil.langkah.size + " " + tr("bagian") else "",
                    color = Color(0xFFFFC21A),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (progress >= 0) {
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = Color(0xFFFFC21A),
                    trackColor = Color(0xFF3A3A3A),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (apk != null) tr("Unduhan selesai. Ketuk Pasang.") else tr("Mengunduh") + " " + progress + "%",
                    color = Color(0xFF9A9A9A),
                    fontSize = 12.sp,
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = Color(0xFFFF7A7A), fontSize = 12.sp)
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if ((progress < 0 || apk != null) && !i.wajib) {
                    Text(
                        tr("Nanti"),
                        color = Color(0xFFBDBDBD),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                ctx.getSharedPreferences("app_update", Context.MODE_PRIVATE).edit()
                                    .putString("skip_v", i.version)
                                    .putLong("skip_at", System.currentTimeMillis())
                                    .apply()
                                dismissed = true
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                val busy = progress in 0..99 && apk == null
                Text(
                    when {
                        apk != null -> tr("Pasang")
                        busy -> tr("Mengunduh...")
                        else -> tr("Perbarui Sekarang")
                    },
                    color = Color.Black,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (busy) Color(0xFF8A7020) else Color(0xFFFFC21A))
                        .clickable(enabled = !busy) {
                            error = ""
                            val ready = apk
                            if (ready != null) {
                                // Ruang kurang = Android menolak dengan pesan
                                // "masalah saat mengurai paket". Dicek dulu.
                                val bebas = AppUpdate.ruangBebasMb(ctx)
                                val butuh = ready.length() / (1024L * 1024L) * 2 + 100L
                                if (bebas in 0 until butuh) {
                                    error = tr("Penyimpanan HP hampir penuh. Sisakan sekitar ") +
                                        butuh + tr(" MB, lalu ketuk Pasang lagi.")
                                    return@clickable
                                }
                                if (!AppUpdate.install(ctx, ready)) {
                                    error = tr("Izinkan VIZA memasang aplikasi, lalu ketuk Pasang lagi.")
                                }
                            } else {
                                progress = 0
                                scope.launch {
                                    // Coba file selisih dulu (jauh lebih kecil). Kalau
                                    // gagal atau tidak cocok, otomatis unduh APK penuh.
                                    val kecil = i.patch
                                    var f = if (kecil != null) {
                                        AppUpdate.downloadPatch(ctx, kecil) { progress = it }
                                    } else null
                                    if (f == null) {
                                        progress = 0
                                        f = AppUpdate.downloadTerbaru(ctx, i.url, { progress = it }, i.shaApk)
                                    }
                                    if (f == null) {
                                        progress = -1
                                        error = tr("Unduhan gagal. Periksa internet lalu coba lagi.")
                                    } else {
                                        apk = f
                                        progress = 100
                                        if (!AppUpdate.install(ctx, f)) {
                                            error = tr("Izinkan VIZA memasang aplikasi, lalu ketuk Pasang lagi.")
                                        }
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 26.dp, vertical = 13.dp),
                )
            }
        }
    }
}

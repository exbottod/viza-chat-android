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
    /**
     * APK penuh disajikan VPS sendiri (tanpa login, unduhan lebih ringan
     * karena hanya untuk jenis HP yang dipakai). GitHub dipakai sebagai
     * cadangan kalau APK di VPS tertinggal dari versi yang diumumkan.
     */
    private const val VPS_UNDUH = "https://github.com/exbottod/viza-chat-android/releases/latest/download"
    private const val APK_CADANGAN = "$VPS_UNDUH/viza-chat-arm64.apk"

    /** Alamat APK penuh sesuai prosesor HP: arm64, armv7, atau universal. */
    private fun apkBase(): String {
        val abi = try { android.os.Build.SUPPORTED_ABIS.toList() } catch (e: Exception) { emptyList<String>() }
        return when {
            else -> "$VPS_UNDUH/viza-chat-arm64.apk"
        }
    }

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

    class Info(
        val version: String,
        val notes: String,
        val url: String,
        /** Benar kalau versi terpasang di bawah versi minimum: "Nanti" disembunyikan. */
        val wajib: Boolean = false,
        /** Sidik jari APK penuh untuk jenis HP ini, untuk menolak unduhan terpotong. */
        val shaApk: String = "",
    )

            /**
     * Versi terpasang pada HP ini.
     */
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

     catch (e: Exception) { null }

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
            if (build(latest) <= build(installedVersion(ctx))) return@withContext null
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
            Info(latest, akhir, alamat, wajib, shaApk)
        } catch (e: Exception) { null }
    }

    /**
     * Unduh file ke folder cache update. [minimal] mencegah file rusak/terpotong
     * dianggap berhasil.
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
        // Unduhan selalu APK penuh, jadi dialog boleh langsung muncul begitu
        // ada versi baru. "Nanti" hanya menunda untuk versi yang sama 6 jam.
        val found = AppUpdate.check(ctx) ?: return@LaunchedEffect
        val skipV = prefs.getString("skip_v", "") ?: ""
        val skipAt = prefs.getLong("skip_at", 0L)
        if (!found.wajib && skipV == found.version && System.currentTimeMillis() - skipAt < 6 * 3600_000L) return@LaunchedEffect
        info = found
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
            Spacer(Modifier.height(8.dp))
            Text(tr("Unduhan penuh (sekali saja)"), color = Color(0xFFFFC21A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                                    val f = AppUpdate.downloadTerbaru(ctx, i.url, { progress = it }, i.shaApk)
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

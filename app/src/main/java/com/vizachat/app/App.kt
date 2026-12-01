package com.vizachat.app

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder

/**
 * Application global: mendaftarkan decoder GIF untuk Coil,
 * sehingga semua AsyncImage (emote kustom dari panel developer,
 * foto profil, dsb.) otomatis memutar GIF animasi.
 */
class App : Application(), ImageLoaderFactory {

    init {
        // Harga VIP diatur dari panel developer; ambil sekali saat aplikasi mulai
        // supaya angka di layar VIP ikut berubah tanpa build baru.
        runCatching { kotlin.concurrent.thread(isDaemon = true) { segarkanHargaVip() } }
    }
    companion object {
        /** Konteks aplikasi, dipakai untuk penyimpanan lokal yang harus selalu ada. */
        @Volatile lateinit var instance: App
            private set

        /**
         * True kalau layar utama dibuka dari aplikasi yang benar-benar baru
         * dijalankan (proses baru), bukan kembali dari latar belakang.
         *
         * Dipakai supaya buka aplikasi selalu mendarat di beranda, sedangkan
         * kembali dari WhatsApp/game tetap di room yang sama.
         */
        @Volatile var mulaiDingin = true
    }

    override fun onCreate() {
        super.onCreate()
        // Simpanan database di HP diaktifkan sedini mungkin (sekali per proses).
        runCatching {
            com.google.firebase.database.FirebaseDatabase.getInstance(RTDB_URL)
                .setPersistenceEnabled(true)
        }
        instance = this
        QuotaGuard.init(this)
        bersihkanSisaVersiLama()
    }

    /**
     * Setiap APK baru dipasang, sisa data versi sebelumnya dibuang:
     * token Agora yang tersimpan per room dan token sesi yang masih di memori.
     *
     * Tanpa ini, setelah update aplikasi masih mencoba token suara lama; Agora
     * menolaknya (kode 110/17), dan yang terlihat oleh pemain hanya "suara mati"
     * padahal kuota dan server sehat. Dengan penyaring ini setiap update selalu
     * mulai dari token suara yang baru diminta ke server.
     */
    private fun bersihkanSisaVersiLama() {
        runCatching {
            val kodeSekarang = BuildConfig.VERSION_CODE
            val prefs = getSharedPreferences("viza_versi", MODE_PRIVATE)
            val kodeLama = prefs.getLong("kode", 0L)
            if (kodeLama != kodeSekarang.toLong()) {
                // Buang semua token suara tersimpan (kunci = id room).
                getSharedPreferences("agora_tok", MODE_PRIVATE).edit().clear().apply()
                // Paksa permintaan token login baru ke Google pada permintaan berikutnya.
                SesiToken.lupakan()
                prefs.edit().putLong("kode", kodeSekarang.toLong()).apply()
            }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            // Foto profil, ikon gift, dan aset VIP disimpan di HP. Tanpa cache
            // cakram yang jelas, gambar diunduh ulang setiap layar dibuka dan
            // setiap kali kembali dari aplikasi lain, sehingga aplikasi terasa
            // berat dan memakan kuota.
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(cacheDir.resolve("gambar_viza"))
                    .maxSizePercent(0.05)
                    .build()
            }
            // Alamat aset VPS tidak mengirim header cache yang konsisten, jadi
            // umur cache ditentukan aplikasi sendiri.
            .respectCacheHeaders(false)
            .crossfade(true)
            .build()
}

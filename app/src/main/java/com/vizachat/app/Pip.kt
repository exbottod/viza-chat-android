package com.vizachat.app

import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference

/**
 * Jendela kecil Android (Picture-in-Picture) selama pemakai berada di room.
 *
 * Bedanya dengan bulatan minimize di dalam aplikasi: bulatan itu hanya
 * menyembunyikan layar room saat aplikasi masih terbuka, sedangkan PiP membuat
 * room tetap terlihat ketika pemakai pindah ke WhatsApp atau game.
 */
object Pip {

    /** true saat aplikasi sedang tampil sebagai jendela kecil. */
    var aktif by mutableStateOf(false)

    @Volatile
    private var aktivitas: WeakReference<MainActivity>? = null

    fun daftar(a: MainActivity) {
        aktivitas = WeakReference(a)
    }

    fun lepas(a: MainActivity) {
        if (aktivitas?.get() === a) aktivitas = null
    }

    /**
     * Rasio 3:4 supaya foto dan nama room masih terbaca di jendela kecil.
     * Di Android 12 ke atas autoEnter membuat sistem mengecilkan aplikasi
     * sendiri begitu pemakai menekan Home, tanpa jeda.
     */
    private fun params(auto: Boolean): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return try {
            val b = PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                b.setAutoEnterEnabled(auto)
                b.setSeamlessResizeEnabled(true)
            }
            b.build()
        } catch (e: Throwable) {
            null
        }
    }

    /** Dipanggil saat room dibuka atau ditutup. */
    fun atur(boleh: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val a = aktivitas?.get() ?: return
        val p = params(boleh) ?: return
        try { a.setPictureInPictureParams(p) } catch (e: Throwable) { }
    }

    /** Cari Activity dari Context mana pun lalu masuk jendela kecil (dipakai tombol di room). */
    fun masukDari(c: android.content.Context?) {
        var ctx = c
        var kali = 0
        while (ctx is android.content.ContextWrapper && kali < 8) {
            if (ctx is MainActivity) {
                masuk(ctx)
                return
            }
            ctx = ctx.baseContext
            kali++
        }
    }

    /** Masuk jendela kecil langsung (Android 8-11, atau cadangan bila autoEnter gagal). */
    fun masuk(a: MainActivity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (a.isInPictureInPictureMode) return
        val p = params(false) ?: return
        try { a.enterPictureInPictureMode(p) } catch (e: Throwable) { }
    }
}

/** Room yang sedang terbuka; dipakai Activity untuk memutuskan boleh masuk PiP. */
object RoomTerbuka {
    @Volatile var ya: Boolean = false
    @Volatile var id: String? = null
}

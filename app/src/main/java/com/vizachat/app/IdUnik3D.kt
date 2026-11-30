package com.vizachat.app

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.material3.Text
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Nomor ID bergaya 3D beranimasi, digambar langsung (bukan berkas gambar), jadi
 * selalu ikut nomor ID terbaru yang diganti lewat panel developer.
 *
 * Tampilan: latar pil pelangi yang warnanya berjalan terus, kilau putih yang
 * menyapu dari kiri ke kanan, garis tepi emas, dan angka emas 3D dengan bayangan
 * gelap supaya tetap terbaca di atas warna terang. Tanpa warna coklat.
 *
 * Ukuran huruf memakai satuan sp, sama seperti teks ID biasa, dan lebar/tinggi
 * kanvas dihitung dari teksnya (ukuran pasti), jadi angka tidak terpotong dan
 * tidak menabrak ikon di sebelahnya.
 */
@Composable
fun IdUnik3D(id: String, ukuran: TextUnit = 16.sp, awalan: String = "SID:", animasi: Boolean = true) {
    if (id.isBlank()) return
    val teks = awalan + id
    val d = LocalDensity.current
    val px = with(d) { ukuran.toPx() }
    val padX = with(d) { 9.dp.toPx() }
    val padY = with(d) { 3.dp.toPx() }
    val tebal = px * 0.12f
    val tepi = with(d) { 1.5.dp.toPx() }

    val paint = remember(px) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = px
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val lebarTeks = remember(teks, px) { paint.measureText(teks) }
    // Batas rapat bentuk angkanya (bukan kotak font), supaya angka benar-benar
    // berada di tengah pil, bukan terlihat turun karena ruang kosong di atas huruf.
    val glyph = remember(teks, px) {
        Rect().also { paint.getTextBounds(teks, 0, teks.length, it) }
    }
    val lebarGlyph = glyph.width().toFloat()
    val tinggiGlyph = glyph.height().toFloat()

    // Ruang bayangan 3D ke kanan-bawah ikut diperhitungkan supaya hasil akhirnya
    // tetap seimbang di kiri-kanan dan atas-bawah.
    val geserBayangan = 1.5f
    val ofsX = geserBayangan * px * 0.045f
    val ofsY = geserBayangan * px * 0.05f

    val lebar = lebarGlyph + tebal * 2.5f + padX * 2f + ofsX
    val tinggi = tinggiGlyph + tebal * 2.5f + padY * 2f + ofsY
    val radius = tinggi / 2f

    // Di daftar panjang (baris chat, pencarian) animasi dimatikan supaya ringan;
    // tampilan tetap pil pelangi dengan angka emas, hanya tidak bergerak.
    val gerak = rememberInfiniteTransition(label = "id3d")
    // Pelangi berjalan: gradasi digeser terus-menerus.
    val geserA by gerak.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing)),
        label = "geser",
    )
    // Kilau mengkilap yang menyapu latar.
    val kilauA by gerak.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2100, easing = LinearEasing)),
        label = "kilau",
    )
    // Gradasi emas pada angka ikut bergerak pelan.
    val emasJalanA by gerak.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing)),
        label = "emas",
    )
    val geser = if (animasi) geserA else 0.35f
    val kilau = if (animasi) kilauA else 0.45f
    val emasJalan = if (animasi) emasJalanA else 0.5f

    val pelangi = listOf(
        Color(0xFFFF3B7F), Color(0xFFFF8A00), Color(0xFFFFE600),
        Color(0xFF3BE36B), Color(0xFF00D5FF), Color(0xFF7A5CFF), Color(0xFFFF3B7F),
    )

    Canvas(Modifier.size(with(d) { lebar.toDp() }, with(d) { tinggi.toDp() })) {
        val bentuk = CornerRadius(radius, radius)

        // 1. Latar pelangi yang berjalan.
        val geserPx = lebar * 0.75f * geser
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = pelangi,
                start = Offset(-geserPx, 0f),
                end = Offset(-geserPx + lebar * 0.9f, tinggi),
                tileMode = TileMode.Repeated,
            ),
            cornerRadius = bentuk,
        )

        // 2. Kilau putih menyapu dari kiri ke kanan.
        val kilauX = -lebar * 0.6f + (lebar * 1.9f) * kilau
        drawRoundRect(
            brush = Brush.linearGradient(
                0f to Color.Transparent,
                0.42f to Color.Transparent,
                0.5f to Color.White.copy(alpha = 0.62f),
                0.58f to Color.Transparent,
                1f to Color.Transparent,
                start = Offset(kilauX, 0f),
                end = Offset(kilauX + lebar * 0.55f, tinggi),
            ),
            cornerRadius = bentuk,
        )

        // 3. Garis tepi emas.
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFFFFF3B0), Color(0xFFFFD54A), Color(0xFFE0A31A)),
            ),
            cornerRadius = bentuk,
            style = Stroke(width = tepi),
        )

        // 4. Angka emas 3D.
        drawIntoCanvas { kanvas ->
            val nc = kanvas.nativeCanvas
            // Tengah persis, dikurangi separuh tebal bayangan.
            val x = (lebar - lebarGlyph) / 2f - glyph.left - ofsX * 0.5f
            val dasar = (tinggi - tinggiGlyph) / 2f - glyph.top - ofsY * 0.5f

            // Bayangan gelap supaya angka tetap jelas di atas warna terang.
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = 0xCC120A1E.toInt()
            for (i in 3 downTo 1) {
                nc.drawText(teks, x + i * px * 0.045f, dasar + i * px * 0.05f, paint)
            }

            // Garis tepi angka: emas tua, bukan coklat.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = px * 0.09f
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = 0xFF7A5A00.toInt()
            nc.drawText(teks, x, dasar, paint)

            // Badan angka: emas berkilau yang bergerak.
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                emasJalan * lebarTeks, 0f, emasJalan * lebarTeks + lebarTeks, tinggiGlyph,
                intArrayOf(
                    0xFFFFFDE7.toInt(), 0xFFFFE680.toInt(), 0xFFFFC42E.toInt(),
                    0xFFFFF6C8.toInt(), 0xFFFFD54A.toInt(),
                ),
                null, Shader.TileMode.CLAMP,
            )
            nc.drawText(teks, x, dasar, paint)
            paint.shader = null
        }
    }
}

/**
 * ID di tempat publik (baris chat, daftar pengikut, info room): akun yang ID-nya
 * diganti lewat panel tampil bergaya SID emas di latar pelangi, akun lain tetap
 * teks biasa. Animasi dimatikan supaya daftar panjang tetap ringan.
 */
@Composable
fun SidTeks(
    id: String,
    mewah: Boolean,
    ukuran: TextUnit = 11.sp,
    warnaBiasa: Color = Color(0xFF9A9A9A),
    awalanBiasa: String = "ID ",
) {
    if (id.isBlank()) return
    if (mewah) {
        IdUnik3D(id, ukuran, animasi = false)
    } else {
        Text(awalanBiasa + id, color = warnaBiasa, fontSize = ukuran, maxLines = 1)
    }
}

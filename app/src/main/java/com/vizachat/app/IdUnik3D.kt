package com.vizachat.app

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
 * Ukuran huruf memakai satuan sp, sama seperti teks ID biasa, sehingga angkanya
 * sebesar ID asli. Lebar dan tinggi kanvas dihitung dari teksnya (ukuran pasti,
 * bukan batas minimal), jadi tidak terpotong dan tidak menabrak ikon di sebelahnya.
 * Angka diberi latar gelap berradius supaya warna emasnya menonjol di atas foto.
 */
@Composable
fun IdUnik3D(id: String, ukuran: TextUnit = 16.sp, awalan: String = "SID:") {
    if (id.isBlank()) return
    val teks = awalan + id
    val d = LocalDensity.current
    val px = with(d) { ukuran.toPx() }
    val paint = remember(px) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = px
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val lebarTeks = remember(teks, px) { paint.measureText(teks) }
    val fm = remember(px) { paint.fontMetrics }
    val tinggiTeks = remember(px) { fm.descent - fm.ascent }

    // Ruang untuk bayangan tebal ke kanan-bawah dan garis tepi.
    val tebal = px * 0.12f
    val lebarPx = lebarTeks + tebal * 3f
    val tinggiPx = tinggiTeks + tebal * 3f

    val gerak = rememberInfiniteTransition(label = "id3d")
    // Kilau gradasi bergerak dari kiri ke kanan.
    val kilau by gerak.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "kilau",
    )

    // Sudut dibuat bulat penuh (bentuk pil) supaya tidak terlihat kotak.
    val bentuk = RoundedCornerShape(percent = 50)
    Canvas(
        Modifier
            .clip(bentuk)
            .background(
                Brush.verticalGradient(listOf(Color(0xCC1E1405), Color(0xCC0C0802))),
                bentuk,
            )
            .border(1.dp, Color(0x66FFD54A), bentuk)
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .size(with(d) { lebarPx.toDp() }, with(d) { tinggiPx.toDp() }),
    ) {
        drawIntoCanvas { kanvas ->
            val nc = kanvas.nativeCanvas
            val x = tebal * 0.5f
            val dasar = tebal * 0.5f - fm.ascent

            // 1. Bayangan tebal ke kanan-bawah: memberi ketebalan 3D.
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = 0xAA000000.toInt()
            for (i in 3 downTo 1) {
                nc.drawText(teks, x + i * px * 0.04f, dasar + i * px * 0.045f, paint)
            }

            // 2. Garis tepi cokelat gelap.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = px * 0.10f
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = 0xFF4A2D04.toInt()
            nc.drawText(teks, x, dasar, paint)

            // 3. Badan angka: gradasi emas yang bergerak.
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                kilau * lebarTeks, 0f, kilau * lebarTeks + lebarTeks, tinggiTeks,
                intArrayOf(
                    0xFFFFF6C8.toInt(), 0xFFFFD54A.toInt(), 0xFFB8791A.toInt(),
                    0xFFFFE9A3.toInt(), 0xFFFFC42E.toInt(),
                ),
                null, Shader.TileMode.CLAMP,
            )
            nc.drawText(teks, x, dasar, paint)
            paint.shader = null
        }
    }
}

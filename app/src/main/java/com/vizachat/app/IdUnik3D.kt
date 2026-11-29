package com.vizachat.app

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Nomor ID bergaya 3D beranimasi, digambar langsung oleh aplikasi (bukan berkas
 * gambar). Karena angkanya ditulis dari nomor yang sedang berlaku, hasilnya
 * selalu ikut saat panel developer mengganti ID, tanpa perlu menyiapkan gambar
 * baru untuk tiap nomor.
 *
 * Gerakannya meniru desain CSS 3D: gradasi emas bergerak, bayangan tebal ke
 * bawah, garis tepi gelap, dan badan angka yang sedikit berputar.
 */
@Composable
fun IdUnik3D(id: String, tinggi: Dp = 20.dp, emas: Boolean = true) {
    val teks = if (id.isBlank()) "" else "UID:$id"
    if (teks.isBlank()) return
    val kerapatan = LocalDensity.current
    val px = with(kerapatan) { tinggi.toPx() }
    val paint = remember(px) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = px
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.02f
        }
    }
    val lebar = remember(teks, px) { paint.measureText(teks) }
    val naik = remember(px, paint) { -paint.fontMetrics.ascent }

    val gerak = rememberInfiniteTransition(label = "id3d")
    // Kilau gradasi bergerak dari kiri ke kanan.
    val kilau by gerak.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "kilau",
    )
    // Badan angka berputar halus, memberi kesan tiga dimensi.
    val putar by gerak.animateFloat(
        initialValue = -9f,
        targetValue = 9f,
        animationSpec = infiniteRepeatable(
            tween(2400, easing = LinearEasing), RepeatMode.Reverse,
        ),
        label = "putar",
    )

    Canvas(
        Modifier
            .heightIn(tinggi)
            .widthIn(with(kerapatan) { lebar.toDp() })
            .graphicsLayer {
                rotationY = putar
                cameraDistance = 16f * density
            },
    ) {
        drawIntoCanvas { kanvas ->
            val nc = kanvas.nativeCanvas
            val w = size.width
            val h = size.height
            val dasar = (h - px) / 2f + naik

            // 1. Bayangan tebal ke bawah supaya angka terlihat punya ketebalan.
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = 0x66000000
            for (i in 3 downTo 1) {
                nc.drawText(teks, i * px * 0.045f, dasar + i * px * 0.05f, paint)
            }

            // 2. Garis tepi gelap.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = px * 0.10f
            paint.color = 0xFF3A2604.toInt()
            nc.drawText(teks, 0f, dasar, paint)

            // 3. Badan angka: gradasi emas yang bergerak (atau perak bila diminta).
            val warna = if (emas) {
                intArrayOf(
                    0xFFFFF6C8.toInt(), 0xFFFFD54A.toInt(),
                    0xFFB8791A.toInt(), 0xFFFFE9A3.toInt(), 0xFFFFC42E.toInt(),
                )
            } else {
                intArrayOf(
                    0xFFF6F9FF.toInt(), 0xFFD6E2F5.toInt(),
                    0xFF8C9AB3.toInt(), 0xFFEDF3FF.toInt(), 0xFFC3D0E6.toInt(),
                )
            }
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                kilau * w, 0f, kilau * w + w, h, warna, null, Shader.TileMode.CLAMP,
            )
            nc.drawText(teks, 0f, dasar, paint)
            paint.shader = null
        }
    }
}

package com.rezochatvoice.exceo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Penunjuk kinerja sementara: jumlah gambar per detik dan memori terpakai.
 *
 * Dipakai untuk memastikan penyebab aplikasi terasa berat: kalau angka fps
 * turun jauh di bawah 60 berarti beban gambar, kalau memori mendekati batas
 * berarti pembersihan memori yang membuat tersendat. Penunjuk ini akan
 * dihapus setelah penyebabnya ketemu.
 */
@Composable
fun InfoKinerja(modifier: Modifier = Modifier) {
    var fps by remember { mutableStateOf(0) }
    var memori by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        var jumlah = 0
        var mulai = System.nanoTime()
        while (true) {
            withFrameNanos { }
            jumlah++
            val kini = System.nanoTime()
            if (kini - mulai >= 1_000_000_000L) {
                fps = jumlah
                jumlah = 0
                mulai = kini
                val rt = Runtime.getRuntime()
                memori = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
            }
        }
    }
    Text(
        text = "fps $fps  mem $memori MB",
        color = Color(0xFF9BE15D),
        fontSize = 11.sp,
        modifier = modifier.background(Color(0xAA000000)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

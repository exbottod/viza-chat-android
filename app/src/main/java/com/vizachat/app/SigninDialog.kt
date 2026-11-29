package com.vizachat.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

// Palet pink sesuai desain: latar krem-pink, kartu putih, tombol gradasi pink.
private val PkLatar = Color(0xFFFFF5FB)
private val PkPutih = Color(0xFFFFFFFF)
private val PkTepi = Color(0xFFF0DDE9)
private val PkGaris = Color(0xFFF3A8D8)
private val PkMuda = Color(0xFFFDE3F1)
private val PkDalam = Color(0xFFE86FB4)
private val PkInk = Color(0xFF4A2C3F)
private val PkAbu = Color(0xFF9A8C95)

/** Hadiah satu hari: koin (selalu tampil), item, dan VIP. */
@Composable
private fun KartuHari(
    day: Int,
    reward: SigninReward,
    klaim: Boolean,
    aktif: Boolean,
    modifier: Modifier = Modifier,
) {
    val item = remember(reward.itemId) { findItem(reward.itemId) }
    val besar = day == 7
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (aktif) PkMuda else PkPutih)
            .border(if (aktif) 1.5.dp else 1.dp, if (aktif) PkDalam else PkTepi, RoundedCornerShape(10.dp))
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            tr("Day $day"),
            fontSize = 8.sp,
            fontWeight = if (aktif) FontWeight.Black else FontWeight.Bold,
            color = if (aktif) PkDalam else PkAbu,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        // Koin hadiah tampil di SETIAP hari (Day 1 sampai Day 7).
        Box(Modifier.height(if (besar) 26.dp else 22.dp), contentAlignment = Alignment.Center) {
            if (besar) {
                Image(
                    painterResource(R.drawable.cekin_peti),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxHeight().fillMaxWidth(),
                )
            }
            Image(
                painterResource(R.drawable.cekin_koin),
                contentDescription = tr("Koin"),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(if (besar) 15.dp else 20.dp)
                    .align(if (besar) Alignment.BottomEnd else Alignment.Center),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            fmtShort(reward.coins),
            fontSize = 7.5.sp,
            color = if (aktif) PkInk else Color(0xFF6B5B66),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        if (item != null || reward.vipTier > 0) {
            Text(
                if (reward.vipTier > 0) tr("👑 VIP") else tr("🎁"),
                fontSize = 7.sp,
                maxLines = 1,
            )
        }
        if (klaim) {
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier.size(11.dp).clip(CircleShape).background(PkDalam),
                contentAlignment = Alignment.Center,
            ) { Text("✓", color = Color.White, fontSize = 7.sp, fontWeight = FontWeight.Black) }
        }
    }
}

/**
 * Dialog cek in harian: desain pink, kartu Day 1-7 dengan koin di tiap hari,
 * label Big Reward di hari ke-7, dan tombol Claim Now.
 * [manual] = dibuka dari logo check-in di layar Party, jadi tetap terbuka
 * walau hari ini sudah cek in (hanya menampilkan status).
 */
@Composable
fun SigninDialog(
    uid: String,
    balance: Long = 0L,
    vipTier: Int = 0,
    manual: Boolean = false,
    onClose: () -> Unit,
    onClaimed: (Long) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf(SigninCfg()) }
    var st by remember { mutableStateOf(SigninState()) }
    var siap by remember { mutableStateOf(false) }
    var claiming by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }

    LaunchedEffect(uid) {
        cfg = SigninRepo.loadCfg()
        st = SigninRepo.loadState(uid)
        siap = true
        // Dialog otomatis hanya untuk hari yang belum diklaim.
        if (!manual && !SigninRepo.canClaim(st)) onClose()
    }

    LaunchedEffect(done) {
        if (done) {
            kotlinx.coroutines.delay(1600L)
            onClose()
        }
    }

    val next = SigninRepo.nextDay(st)
    val bisa = SigninRepo.canClaim(st)
    val hariTampil = if (bisa) next else st.day.coerceAtLeast(1)

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(24.dp))
                .background(PkLatar)
                .border(2.dp, PkGaris, RoundedCornerShape(24.dp))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Daily Check-in"),
                    modifier = Modifier.weight(1f),
                    color = PkInk, fontWeight = FontWeight.Black, fontSize = 19.sp,
                )
                Text(
                    tr("Hadiah hari ke-${st.day.coerceAtLeast(0)}"),
                    color = PkAbu, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                )
            }

            Spacer(Modifier.height(6.dp))

            // Kalender + kotak hadiah dari desain.
            Image(
                painterResource(R.drawable.cekin_hero),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(150.dp),
            )

            Text(
                tr("Sign in for 7 days to get a big reward"),
                fontSize = 12.sp, color = PkAbu, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(10.dp))

            // ---- 7 kartu hari, koin tampil di semuanya
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (d in 1..6) {
                    val r = cfg.days.getOrNull(d - 1) ?: SigninReward()
                    KartuHari(
                        day = d, reward = r,
                        klaim = siap && st.total > 0 && st.day >= d,
                        aktif = siap && d == hariTampil,
                        modifier = Modifier.weight(1f),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1.25f)) {
                    Text(
                        tr("Big Reward"),
                        color = Color.White, fontSize = 6.5.sp, fontWeight = FontWeight.Black,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(PkDalam)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    val r7 = cfg.days.getOrNull(6) ?: SigninReward()
                    KartuHari(
                        day = 7, reward = r7,
                        klaim = siap && st.total > 0 && st.day >= 7,
                        aktif = siap && hariTampil == 7,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // ---- progres
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("You have signed in ${st.total} days"),
                    fontSize = 11.sp, color = PkInk, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painterResource(R.drawable.cekin_koin_kecil),
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(fmtFmt(balance), fontSize = 11.sp, color = PkInk, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(PkTepi)) {
                val frac = (st.total.coerceIn(0, 7).toFloat() / 7f).coerceAtLeast(0.03f)
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(frac).clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(Color(0xFFF9A8D4), PkDalam))),
                )
            }

            Spacer(Modifier.height(12.dp))

            // ---- tombol Claim Now
            Box(
                Modifier
                    .fillMaxWidth(0.92f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        if (bisa && !claiming) Brush.horizontalGradient(listOf(Color(0xFFF9A8D4), Color(0xFFE86FB4)))
                        else Brush.horizontalGradient(listOf(Color(0xFFE3D6DE), Color(0xFFCFC0C8)))
                    )
                    .clickable(enabled = bisa && !claiming) {
                        claiming = true
                        msg = ""
                        scope.launch {
                            try {
                                val hasil = kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                                    SigninRepo.claim(uid)
                                }
                                val day = hasil?.first ?: 0
                                val err = hasil?.second ?: "Server lambat, hadiah dikirim ulang otomatis"
                                claiming = false
                                if (day <= 0) {
                                    msg = err ?: tr("Gagal cek in, coba lagi")
                                } else {
                                    cfg.days.getOrNull(day - 1)?.let { if (it.coins > 0) onClaimed(it.coins) }
                                    st = SigninRepo.loadState(uid)
                                    msg = if (err != null) tr("Hadiah hari ke-$day diterima. $err")
                                    else if (day == 7) tr("Hadiah besar hari ke-7 diterima!")
                                    else tr("Hadiah hari ke-$day diterima!")
                                    done = err == null
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                msg = tr("Gagal cek in: ") + (e.message ?: tr("koneksi bermasalah"))
                            } finally {
                                claiming = false
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painterResource(R.drawable.cekin_koin),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (claiming) tr("Memproses…") else if (bisa) tr("Claim Now") else tr("Sudah check-in hari ini"),
                        color = if (bisa && !claiming) Color.White else Color(0xFF8E7F88),
                        fontWeight = FontWeight.Black, fontSize = 16.sp,
                    )
                }
            }

            if (msg.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(msg, fontSize = 11.sp, color = PkDalam, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            if (!bisa && siap) {
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("Besok lanjut hari ke-$next"),
                    fontSize = 10.sp, color = PkAbu,
                )
            }
            Text(
                tr("Tutup"), fontSize = 11.sp, color = PkAbu,
                modifier = Modifier.clickable { onClose() }.padding(8.dp),
            )
        }
    }
}

/**
 * Logo daily check-in untuk layar Party: kalender kecil dengan tanda centang,
 * diberi pendar pink. Digambar dengan Canvas, jadi tidak menambah aset APK.
 */
@Composable
fun LogoCheckin(size: androidx.compose.ui.unit.Dp = 22.dp) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        fun t(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
        // pendar pink di belakang
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0x66F9A8D4), Color.Transparent),
                center = t(w / 2f, h / 2f),
                radius = w * 0.62f,
            ),
            radius = w * 0.62f,
            center = t(w / 2f, h / 2f),
        )
        // badan kalender
        val kiri = w * 0.16f
        val atas = h * 0.22f
        val kanan = w * 0.84f
        val bawah = h * 0.88f
        drawRoundRect(
            color = Color(0xFFFFF5FB),
            topLeft = t(kiri, atas),
            size = androidx.compose.ui.geometry.Size(kanan - kiri, bawah - atas),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.12f),
        )
        // kepala kalender (pink)
        drawRoundRect(
            color = Color(0xFFE86FB4),
            topLeft = t(kiri, atas),
            size = androidx.compose.ui.geometry.Size(kanan - kiri, (bawah - atas) * 0.34f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.12f),
        )
        // dua ring di atas
        val lebarGaris = w * 0.08f
        for (x in listOf(w * 0.36f, w * 0.64f)) {
            drawLine(
                color = Color(0xFFFFF5FB),
                start = t(x, h * 0.08f),
                end = t(x, h * 0.3f),
                strokeWidth = lebarGaris,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
        // tanda centang
        val jalur = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.32f, h * 0.62f)
            lineTo(w * 0.45f, h * 0.75f)
            lineTo(w * 0.7f, h * 0.46f)
        }
        drawPath(
            jalur,
            color = Color(0xFFE86FB4),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = w * 0.11f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            ),
        )
    }
}

private fun fmtFmt(n: Long): String {
    val s = n.toString()
    val out = StringBuilder()
    for ((i, c) in s.withIndex()) {
        if (i > 0 && (s.length - i) % 3 == 0) out.append('.')
        out.append(c)
    }
    return out.toString()
}

private fun fmtShort(n: Long): String = when {
    n >= 1_000_000_000L -> (n / 100_000_000L / 10.0).toString() + "B"
    n >= 1_000_000L -> (n / 100_000L / 10.0).toString() + "M"
    n >= 1_000L -> (n / 100L / 10.0).toString() + "K"
    else -> n.toString()
}

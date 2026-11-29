package com.vizachat.app

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Hadiah coin untuk akun yang memakai kode undangan. Harus sama dengan
 *  INVITE_COINS di server (wallet/index.js); server yang membayarnya. */
private const val COIN_UNDANGAN = 5_000_000L

/**
 * Tab Undang Teman: kode undangan sendiri, hadiah coin, dan hadiah memakai kode
 * undangan orang lain. Desain mengikuti halaman undangan aplikasi chat populer:
 * spanduk, tiga kotak hadiah, kode + tombol salin, ringkasan undangan, aturan,
 * lalu tombol emas di bawah.
 */
@Composable
fun InviteScreen(uid: String, myUserId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val ready = myUserId.isNotEmpty() && myUserId.all { it.isDigit() }
    var invitedBy by remember { mutableStateOf<String?>(null) }
    var count by remember { mutableStateOf(0L) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var aturanTerbuka by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    suspend fun refresh() {
        try { invitedBy = UserDirectory.invitedBy(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        try { count = UserDirectory.inviteCount(uid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }
    LaunchedEffect(uid) { refresh() }

    // Dibuka dari link undangan (viza://invite/<kode> atau /invite.html?id=):
    // kode langsung terisi, tinggal tekan tombol pakai kode.
    LaunchedEffect(Unit) {
        val dariLink = InviteDeepLink.pendingCode
        if (!dariLink.isNullOrBlank()) {
            code = dariLink
            InviteDeepLink.pendingCode = null
        }
    }

    /** Link undangan akun ini. Sama seperti link tautan ID user sebelumnya,
     *  hanya diberi kode dan jumlah coin supaya halaman unduhan bisa
     *  menampilkan hadiahnya. */
    fun linkUndangan(): String =
        "https://viza-chat.web.app/invite.html?id=$myUserId&code=$myUserId" +
            "&coins=$COIN_UNDANGAN&lang=in-id&APPNAME=Viza&channel=ch_copy_link"

    /** Teks siap tempel saat membagikan undangan. */
    fun teksBagikan(): String =
        "Download Viza & isi kode undangan untuk menerima paket hadiah senilai \$100, " +
            "setiap user akan memenangkan hadiah uang sebesar \$800 per bulan + " +
            "berbagi kumpulan hadiah \$2000!\n" + linkUndangan()

    fun bagikan() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, teksBagikan())
        }
        context.startActivity(Intent.createChooser(send, tr("Bagikan undangan")))
    }

    fun salin() {
        clipboard.setText(AnnotatedString(teksBagikan()))
        Toast.makeText(context, tr("Teks undangan disalin"), Toast.LENGTH_SHORT).show()
    }

    val bentuk = RoundedCornerShape(16.dp)
    val emas = Brush.verticalGradient(listOf(Color(0xFFFFE7A3), Color(0xFFF3B630), Color(0xFFC98A12)))
    val gelap = Color(0xFF16110B)

    OverlayBox {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            GoldTopBar(tr("Undang Teman"), onBack)
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            ) {
                // ---- Spanduk ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(bentuk)
                        .background(emas)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        tr("Undang Teman Dapat Coin"),
                        color = Color(0xFF4A2E00),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("Setiap teman yang memakai kode kamu mendapat $COIN_UNDANGAN coin"),
                        color = Color(0xFF6B4700),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x33000000))
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            tr("Peti hadiah dibagikan setiap minggu kepada pengundang teratas"),
                            color = Color(0xFF3A2500),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ---- Tiga kotak hadiah ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(bentuk)
                        .background(CardBlack.copy(alpha = 0.92f))
                        .border(1.dp, Gold.copy(alpha = 0.35f), bentuk)
                        .padding(14.dp),
                ) {
                    Text(
                        tr("Undang sekali, hadiah terus mengalir"),
                        color = GoldLight, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        tr("Ajak teman sebanyak mungkin untuk hadiah terbesar"),
                        color = Color(0xFF9E9E9E), fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KotakHadiah("$COIN_UNDANGAN", tr("Per teman yang memakai kodemu"), Modifier.weight(1f))
                        KotakHadiah("5%", tr("Dari top up teman"), Modifier.weight(1f))
                        KotakHadiah("Top 10", tr("Dapat peti hadiah"), Modifier.weight(1f))
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ---- Kode undangan saya ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(bentuk)
                        .background(CardBlack.copy(alpha = 0.92f))
                        .border(1.dp, Gold.copy(alpha = 0.35f), bentuk)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(tr("Kode undangan saya"), color = Color(0xFFBDBDBD), fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (ready) myUserId else "...",
                            color = GoldLight,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Gold.copy(alpha = 0.18f))
                                .clickable(enabled = ready) { salin() }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(tr("Salin"), color = GoldLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            enabled = ready,
                            onClick = { salin() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                        ) { Text(tr("Dapatkan Coin"), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            enabled = ready,
                            onClick = { bagikan() },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, Gold),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldLight),
                        ) { Text(tr("Bagikan"), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ---- Ringkasan ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(bentuk)
                        .background(CardBlack.copy(alpha = 0.92f))
                        .border(1.dp, Gold.copy(alpha = 0.35f), bentuk)
                        .padding(14.dp),
                ) {
                    Text(tr("Undangan saya"), color = GoldLight, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KotakAngka("$count", tr("Total undangan"), Modifier.weight(1f))
                        KotakAngka("${count * COIN_UNDANGAN}", tr("Coin dari undangan"), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        tr("Hadiah diberikan sekali per akun saat kode undangan dipakai."),
                        color = Color(0xFF9E9E9E), fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(14.dp))

                // ---- Aturan ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(bentuk)
                        .background(CardBlack.copy(alpha = 0.92f))
                        .border(1.dp, Gold.copy(alpha = 0.35f), bentuk)
                        .padding(14.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { aturanTerbuka = !aturanTerbuka },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Aturan"), color = GoldLight, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(if (aturanTerbuka) "▲" else "▼", color = GoldLight, fontSize = 12.sp)
                    }
                    if (aturanTerbuka) {
                        Spacer(Modifier.height(8.dp))
                        AturanBaris("1", tr("Bagikan kode undangan ke teman."))
                        AturanBaris("2", tr("Teman mengunduh dan memasang aplikasi Viza."))
                        AturanBaris("3", tr("Teman mengisi kode undangan kamu saat mendaftar akun."))
                        AturanBaris("4", tr("Satu akun hanya mendapat hadiah sekali."))
                        AturanBaris("5", tr("Kode hanya bisa dipakai dalam 24 jam setelah akun dibuat."))
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ---- Pakai kode undangan ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(bentuk)
                        .background(CardBlack.copy(alpha = 0.92f))
                        .border(1.dp, Gold.copy(alpha = 0.35f), bentuk)
                        .padding(16.dp),
                ) {
                    Text(tr("Punya kode undangan?"), color = GoldLight, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("Isi kode dari teman dan dapatkan $COIN_UNDANGAN coin."),
                        color = Color(0xFF9E9E9E), fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    val inviter = invitedBy
                    if (inviter != null) {
                        Text(tr("✓ Kamu sudah diundang oleh ID $inviter"), color = Color(0xFF7FE3D6), fontSize = 15.sp)
                    } else {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.filter { c -> c.isDigit() }.take(12) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text(tr("Masukkan kode undangan"), color = Color(0xFF8A8A8A)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Gold,
                                unfocusedBorderColor = Gold.copy(alpha = 0.5f),
                                cursorColor = Gold,
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            enabled = ready && !busy && code.isNotBlank(),
                            onClick = {
                                busy = true
                                message = null
                                scope.launch {
                                    val err = UserDirectory.redeemInvite(uid, myUserId, code)
                                    busy = false
                                    if (err == null) {
                                        Toast.makeText(
                                            context,
                                            tr("Berhasil! Kamu mendapat $COIN_UNDANGAN coin"),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        code = ""
                                        refresh()
                                    } else message = err
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                        ) { Text(if (busy) tr("Memproses...") else tr("Gunakan kode"), fontWeight = FontWeight.Bold) }
                        message?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp, textAlign = TextAlign.Start)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // ---- Tombol emas bawah ----
                Button(
                    enabled = ready,
                    onClick = { bagikan() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3B630), contentColor = gelap),
                ) {
                    Text(tr("Undang teman"), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun KotakHadiah(angka: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x1AFFD54A))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(angka, color = GoldLight, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color(0xFF9E9E9E), fontSize = 10.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun KotakAngka(angka: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(angka, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color(0xFF9E9E9E), fontSize = 11.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AturanBaris(nomor: String, isi: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("$nomor. ", color = GoldLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(isi, color = Color(0xFFBDBDBD), fontSize = 12.sp)
    }
}

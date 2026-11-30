package com.vizachat.app

import com.google.firebase.auth.FirebaseAuth
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private val Navy = Color(0xFF1F2A44)
private val PageBg = Color(0xFFF1F4FB)
private val Teal = Color(0xFF2FC4AE)

/** Avatar bulat: prioritas foto yang diunggah, lalu foto Google, lalu inisial. */
@Composable
fun AvatarImage(user: UserProfile, profile: ProfileData, size: Dp, modifier: Modifier = Modifier) {
    val bmp = remember(profile.avatarB64) { ProfileRepo.decodeB64(profile.avatarB64) }
    val base = modifier.size(size).clip(CircleShape)
    when {
        bmp != null -> Image(bmp, "Avatar", base, contentScale = ContentScale.Crop)
        !user.photoUrl.isNullOrBlank() -> AsyncImage(
            model = user.photoUrl,
            contentDescription = tr("Avatar"),
            modifier = base,
            contentScale = ContentScale.Crop,
        )
        else -> Box(base.background(Color(0xFF263238)), contentAlignment = Alignment.Center) {
            Text(
                (profile.nickname.ifBlank { user.name }).take(1).uppercase(),
                color = Color.White,
                fontSize = (size.value * 0.4f).sp,
            )
        }
    }
}

@Composable
private fun StatItem(
    value: String,
    label: String,
    ink: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val m = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = ink, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Text(tr(label), color = ink.copy(alpha = 0.7f), fontSize = 12.sp)
    }
}

@Composable
private fun MenuItem(emoji: String, label: String, trailing: String? = null, icon: Int = 0, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFFFE082), Color(0xFFFFB300)))),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != 0) {
                Image(
                    painterResource(icon), null,
                    Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit,
                )
            } else {
                Text(emoji, fontSize = 16.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(tr(label), color = Navy, fontSize = 14.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Text(trailing, color = Color(0xFF8A93A6), fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.width(8.dp))
        }
        Text("›", color = Color(0xFFB0B7C6), fontSize = 20.sp)
    }
}

@Composable
fun ProfileTab(
    user: UserProfile,
    profile: ProfileData,
    userId: String,
    onEditClick: () -> Unit,
    onInviteClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onSignOutClick: () -> Unit,
    coins: Long = 0L,
    following: Long = 0L,
    fans: Long = 0L,
    onWalletClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    wallet: Wallet = Wallet(),
    onVipClick: () -> Unit = {},
    onLevelClick: () -> Unit = {},
    onStoreClick: () -> Unit = {},
    onGloryClick: () -> Unit = {},
    onPropsClick: () -> Unit = {},
    onFamilyClick: () -> Unit = {},
    onFansClick: () -> Unit = {},
    onFollowingClick: () -> Unit = {},
    onSellerPanelClick: () -> Unit = {},
    onAgencyClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val nick = profile.nickname.ifBlank { user.name }
    val bg = remember(profile.backgroundB64) { ProfileRepo.decodeB64(profile.backgroundB64) }
    val ink = if (bg != null) Color.White else Navy
    val level = levelFromExp(wallet.exp)
    val vipOn = vipActive(wallet.vip, wallet.vipUntil)

    fun soon(label: String) =
        Toast.makeText(context, tr("$label segera hadir"), Toast.LENGTH_SHORT).show()

    // Panel manager/admin: hanya muncul kalau akun ini memang diberi hak
    // lewat panel developer. Hak dicek ke server, bukan disimpan di HP.
    var panelList by remember { mutableStateOf<List<PanelInfo>>(emptyList()) }
    var panelAktif by remember { mutableStateOf<PanelInfo?>(null) }
    // Panel seller: hanya untuk akun yang didaftarkan developer sebagai coin seller.
    var sellerAktif by remember { mutableStateOf(false) }
    LaunchedEffect(userId) {
        sellerAktif = try {
            if (userId.isBlank()) false else SellerRepo.me() != null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
    // Hak panel dicek ulang sampai server benar-benar menjawab. Dulu cukup sekali:
    // kalau sinyal jelek saat app baru dibuka, hasilnya kosong dan menu panel
    // tidak muncul lagi sampai app ditutup dan dibuka ulang.
    LaunchedEffect(userId) {
        // Ganti akun: kosongkan dulu supaya menu panel akun sebelumnya tidak tampil.
        panelList = emptyList()
        if (userId.isBlank()) {
            PanelStaffRepo.lupakan()
            return@LaunchedEffect
        }
        // Cek hak panel secukupnya saja: paling banyak tiga percobaan, lalu
        // berhenti. Dulu dicoba terus tiap 30 detik sehingga muncul permintaan
        // HTTP berulang di HTTP Canary dan memakan kuota tanpa guna.
        var percobaan = 0
        while (percobaan < 3) {
            percobaan++
            val hasil = try {
                PanelStaffRepo.panels()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (hasil != null) {
                panelList = hasil
                break
            }
            kotlinx.coroutines.delay(if (percobaan == 1) 2_000L else 5_000L)
        }
        // Sesudah dapat jawaban sah, segarkan pelan-pelan (5 menit sekali) supaya
        // panel yang baru dikirim atau dicabut developer ikut berubah.
        while (true) {
            kotlinx.coroutines.delay(300_000L)
            val hasil = try {
                PanelStaffRepo.panels()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (hasil != null) panelList = hasil
        }
    }

    // Latar profil penuh layar (sampai di belakang bilah bawah yang transparan).
    // Kalau belum ada latar dari Edit Profil, pakai gradien hijau-tosca bawaan.
    Box(Modifier.fillMaxSize()) {
    Box(
        Modifier
            .matchParentSize()
            .background(Brush.verticalGradient(listOf(Teal, Color(0xFF8EE0D2), PageBg))),
    )
    if (bg != null) {
        Image(
            bitmap = bg,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(listOf(Color(0x55000000), Color(0x22000000), Color(0x33000000)))),
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // ---------- Header ----------
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.5f))
                            .clickable(onClick = onEditClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Edit, "Edit profil", tint = Navy, modifier = Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val idBingkai = activeEquip(wallet, "frame")
                    val vfAsset = frameAssetOf(idBingkai, wallet.vip, wallet.vipUntil)
                    // Tanpa bingkai berarti polos: tidak ada cincin emas pengganti,
                    // baik bingkai dilepas sengaja maupun belum pernah dipilih.
                    val adaBingkai = vfAsset != null
                    // Tanpa bingkai: foto polos sebesar lingkaran kursi mic (54.dp), tanpa
                    // cincin apa pun. Ada bingkai: ukuran penuh supaya bingkai tidak terpotong.
                    val polos = vfAsset == null
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.clip(CircleShape).clickable(onClick = onProfileClick)
                                .then(Modifier)
                                .padding(if (polos) 0.dp else 3.dp),
                        ) {
                            AvatarImage(user, profile, if (polos) 54.dp else 72.dp)
                        }
                        if (vfAsset != null) FrameOverlay(vfAsset, 100.dp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).clickable(onClick = onProfileClick)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VipNameText(
                                nick, wallet.vip, wallet.vipUntil,
                                color = ink,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(flagEmoji(profile.countryCode), fontSize = 20.sp)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier.clickable {
                                    clipboard.setText(AnnotatedString(userId))
                                    Toast.makeText(context, tr("ID disalin"), Toast.LENGTH_SHORT).show()
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // ID unik: kalau user sudah beli & pasang, teks ID
                                // diganti gambarnya dengan tinggi sama seperti teks.
                                val uidIdUnik = wallet.equip["uid"].orEmpty()
                                val uidAset = StoreCatalog.find(uidIdUnik.ifBlank { null })?.asset
                                val aku = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                                if (uidAset != null) {
                                    UidUnikId(uidAset, 20.dp)
                                } else if (UserDirectory.idMewahOf(aku) != null) {
                                    // SID mewah hanya untuk akun yang ID-nya diganti panel.
                                    IdUnik3D(userId, 13.sp)
                                } else {
                                    Text(tr("UID:$userId"), color = ink.copy(alpha = 0.75f), fontSize = 13.sp)
                                }
                                Spacer(Modifier.width(10.dp))
                                IkonSalin(15.dp)
                            }
                            Spacer(Modifier.width(10.dp))
                            LevelBadge(level)
                        }
                        Spacer(Modifier.height(8.dp))
                        // Medal di atas (rapi, rata kiri), lencana tepat di bawahnya.
                        val myMedals = activeMedalIds(wallet)
                        if (myMedals.isNotEmpty()) {
                            UserMedals(myMedals.joinToString(","), 32.dp, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                        }
                        BadgeRow(wallet.vip, wallet.vipUntil, activeEquip(wallet, "badge"), Modifier.fillMaxWidth())
                        FamTagByUid(FirebaseAuth.getInstance().currentUser?.uid)
                    }
                }
                if (profile.bio.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(profile.bio, color = ink.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 3)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    StatItem(fmtNum(following), "Mengikuti", ink, Modifier.weight(1f), onFollowingClick)
                    Box(Modifier.width(1.dp).height(28.dp).background(ink.copy(alpha = 0.25f)))
                    StatItem(fmtNum(fans), "Fans", ink, Modifier.weight(1f), onFansClick)
                    Box(Modifier.width(1.dp).height(28.dp).background(ink.copy(alpha = 0.25f)))
                    StatItem("0", "Pesona", ink, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        // ---------- Dompet ----------
        Column(Modifier.padding(horizontal = 14.dp)) {
            val goldShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clip(goldShape)
                    .background(Brush.horizontalGradient(listOf(Color(0xFFE8A91C), Color(0xFFF7DA5A), Color(0xFFE8A91C))))
                    .border(2.dp, Color(0xFFB8860B), goldShape)
                    .clickable { onWalletClick() },
            ) {
                Text("💰", fontSize = 32.sp, modifier = Modifier.align(Alignment.CenterStart).padding(start = 18.dp))
                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        tr("Dompet"),
                        color = Color(0xFF7A4A00),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic,
                    )
                    Text(tr("${fmtCompact(coins)} koin"), color = Color(0xFF7A4A00), fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cardShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 62.dp)
                        .clip(cardShape)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0))))
                        .border(1.5.dp, Color(0xFFE8B923), cardShape)
                        .clickable { onVipClick() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.align(Alignment.CenterStart)) {
                        Text(tr("VIP"), color = Color(0xFFFFD54F), fontSize = 11.sp, maxLines = 1)
                        Text(if (vipOn) "VIP${wallet.vip}" else "VIP", color = Color(0xFFFFD54F), fontSize = 17.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic)
                    }
                    Text("👑", fontSize = 22.sp, modifier = Modifier.align(Alignment.CenterEnd))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 62.dp)
                        .clip(cardShape)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF1FA89A), Color(0xFF0E7C86))))
                        .border(1.5.dp, Color(0xFF7FE3D6), cardShape)
                        .clickable { onLevelClick() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.align(Alignment.CenterStart)) {
                        Text(tr("Level user"), color = Color(0xFFB8F5EC), fontSize = 11.sp, maxLines = 1)
                        Text(tr("LV.$level"), color = Color(0xFFFFE082), fontSize = 17.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic)
                    }
                    Text("🛡", fontSize = 22.sp, modifier = Modifier.align(Alignment.CenterEnd))
                }
            }
            // ---------- Menu ----------
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .padding(vertical = 4.dp),
            ) {
                MenuItem("🎁", tr("Undang teman dan dapatkan koin"), icon = R.drawable.ic_invite_coins) { onInviteClick() }
                MenuItem("⭐", tr("MY MEDALS")) { onGloryClick() }
                MenuItem("🎨", tr("Pusat kustom")) { soon(tr("Pusat kustom")) }
                MenuItem("🏪", tr("Store & My Item"), icon = R.drawable.ic_store_myitem) { onStoreClick() }
                MenuItem("🧰", tr("Alat peraga")) { onPropsClick() }
                MenuItem("🏰", tr("Family"), trailing = tr("Liga Peringkat Fam"), icon = R.drawable.ic_family_saya) { onFamilyClick() }
                MenuItem("🏠", tr("CP house")) { soon(tr("CP house")) }
                panelList.forEach { pi ->
                    MenuItem(
                        if (pi.isManager) "\uD83E\uDDD1\u200D\uD83D\uDCBC" else "\uD83D\uDEE1",
                        if (pi.isManager) "Panel Manager" else "Panel Admin",
                    ) { panelAktif = pi }
                }
                if (sellerAktif) {
                    MenuItem("\uD83D\uDCB0", "Panel Seller") { onSellerPanelClick() }
                }
                MenuItem("\uD83C\uDFE2", "Agensi") { onAgencyClick() }
                MenuItem("⚙", tr("Pengaturan"), icon = R.drawable.ic_settings) { onSettingsClick() }
                MenuItem("❓", tr("Bantuan")) { soon(tr("Bantuan")) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    } // penutup Box latar penuh
    panelAktif?.let { pi ->
        PanelStafDialog(pi) { panelAktif = null }
    }

}

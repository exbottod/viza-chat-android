package com.vizachat.app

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lucky Bag: kantong koin yang dibagikan di dalam room.
 *
 * Pembagian koin, pemotongan saldo, dan pengembalian sisa dikerjakan server VPS
 * (/lucky-bag). Aplikasi hanya mengirim permintaan dan menampilkan hasil, supaya
 * isi kantong tidak bisa diakali dari HP. Daftar kantong dibaca dari Realtime
 * Database luckyBag/{roomId} agar semua orang melihat kantong yang sama.
 */

private const val LB_API = "https://viza.43-156-99-4.sslip.io/lucky-bag"

/** Nominal kantong, sama dengan pilihan di panel maupun aplikasi lain. */
val LB_NOMINAL: List<Long> = listOf(675_000L, 4_050_000L, 8_100_000L, 13_500_000L)

/** Hitung mundur sebelum kantong bisa diambil, dalam menit. 0 = langsung. */
val LB_DELAY: List<Int> = listOf(0, 5, 10, 20)

/** Lama kantong bisa diambil setelah terbuka. */
private const val LB_JENDELA_MS = 5 * 60_000L

private val LB_EMAS = Color(0xFFF5C451)
private val LB_EMAS_TUA = Color(0xFFB8860B)
private val LB_UNGUB1 = Color(0xFF7B2FF2)
private val LB_UNGUB2 = Color(0xFF3A0CA3)

data class LuckyBag(
    val id: String,
    val ownerUid: String,
    val ownerName: String,
    val total: Long,
    val people: Int,
    val claimedCount: Int,
    val claimed: Map<String, Pair<Long, String>>,
    val openAt: Long,
    val expiresAt: Long,
    val refunded: Boolean,
    val createdAt: Long,
    val scope: String = "room",
) {
    val habis: Boolean get() = claimedCount >= people
    val sisaOrang: Int get() = (people - claimedCount).coerceAtLeast(0)

    fun status(now: Long): String = when {
        refunded -> "Sudah dikembalikan"
        now < openAt -> "Terbuka dalam " + sisaWaktu(openAt - now)
        now > expiresAt -> "Waktu habis"
        habis -> "Sudah habis"
        else -> "Sisa " + sisaWaktu(expiresAt - now)
    }

    private fun sisaWaktu(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val m = total / 60L
        val d = total % 60L
        return m.toString().padStart(2, '0') + ":" + d.toString().padStart(2, '0')
    }
}

object LuckyBagApi {
    private suspend fun panggil(jalur: String, isi: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val tok = SesiToken.ambil().orEmpty()
        try {
            val c = URL(LB_API + jalur).openConnection() as HttpURLConnection
            c.requestMethod = if (isi == null) "GET" else "POST"
            c.connectTimeout = 15000
            c.readTimeout = 15000
            if (tok.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + tok)
            c.setRequestProperty("Accept", "application/json")
            if (isi != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(isi.toString().toByteArray(Charsets.UTF_8)) }
            }
            val kode = c.responseCode
            val teks = (if (kode in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            JSONObject(teks.ifBlank { """{"ok":0,"e":"Server menjawab kosong ($kode)"}""" })
        } catch (e: Exception) {
            JSONObject("""{"ok":0,"e":"${(e.message ?: "jaringan gagal").replace("\"", "'")}"}""")
        }
    }

    suspend fun info(): JSONObject = panggil("/info", null)

    suspend fun kirim(room: String, total: Long, people: Int, delay: Int, nama: String, scope: String = "room"): JSONObject =
        panggil("/send", JSONObject().apply {
            put("room", room)
            put("total", total)
            put("people", people)
            put("delay", delay)
            put("nama", nama)
            put("scope", scope)
        })

    suspend fun ambil(room: String, bag: String, nama: String): JSONObject =
        panggil("/claim", JSONObject().apply {
            put("room", room)
            put("bag", bag)
            put("nama", nama)
        })

    suspend fun kembalikan(room: String, bag: String): JSONObject =
        panggil("/refund", JSONObject().apply {
            put("room", room)
            put("bag", bag)
        })
}

object LuckyBagRepo {
    /** Baca isi satu kantong dari simpul RTDB. */
    private fun baca(s: DataSnapshot): LuckyBag? {
        val id = s.child("id").getValue(String::class.java) ?: s.key ?: return null
        val klaim = LinkedHashMap<String, Pair<Long, String>>()
        s.child("claimed").children.forEach { c ->
            val a = c.child("a").getValue(Long::class.java) ?: 0L
            val n = c.child("n").getValue(String::class.java).orEmpty()
            klaim[c.key.orEmpty()] = a to n
        }
        return LuckyBag(
            id = id,
            ownerUid = s.child("ownerUid").getValue(String::class.java).orEmpty(),
            ownerName = s.child("ownerName").getValue(String::class.java).orEmpty(),
            total = s.child("total").getValue(Long::class.java) ?: 0L,
            people = (s.child("people").getValue(Long::class.java) ?: 0L).toInt(),
            claimedCount = (s.child("claimedCount").getValue(Long::class.java) ?: 0L).toInt(),
            claimed = klaim,
            openAt = s.child("openAt").getValue(Long::class.java) ?: 0L,
            expiresAt = s.child("expiresAt").getValue(Long::class.java) ?: 0L,
            refunded = s.child("refunded").getValue(Boolean::class.java) ?: false,
            createdAt = s.child("createdAt").getValue(Long::class.java) ?: 0L,
            scope = s.child("scope").getValue(String::class.java) ?: "room",
        )
    }

    fun listen(roomId: String, onChange: (List<LuckyBag>) -> Unit): Reg {
        val ref = Rtdb.ref("luckyBag/$roomId")
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                val hasil = ArrayList<LuckyBag>()
                s.children.forEach { c -> baca(c)?.let { hasil.add(it) } }
                hasil.sortByDescending { it.createdAt }
                onChange(hasil.take(20))
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        ref.addValueEventListener(l)
        return Reg { runCatching { ref.removeEventListener(l) } }
    }
}

/** Ikon di sisi kanan room: angka kecil menunjukkan kantong yang bisa diambil. */
@Composable
fun LuckyBagRailIcon(roomId: String, myUid: String, onOpen: () -> Unit) {
    var daftar by remember(roomId) { mutableStateOf(emptyList<LuckyBag>()) }
    DisposableEffect(roomId) {
        val reg = LuckyBagRepo.listen(roomId) { daftar = it }
        onDispose { reg.remove() }
    }
    val bisa = daftar.count { !it.refunded && !it.habis && System.currentTimeMillis() in it.openAt..it.expiresAt && it.claimed[myUid] == null }
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(LB_UNGUB1, LB_UNGUB2)))
                .clickable { onOpen() },
            contentAlignment = Alignment.Center,
        ) {
            Text("\uD83E\uDDFA", fontSize = 20.sp)
        }
        if (bisa > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF3B30)),
                contentAlignment = Alignment.Center,
            ) {
                Text(bisa.toString(), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Kirim kantong di latar belakang. Memakai scope sendiri supaya permintaan tidak
 * dibatalkan ketika sheet kirim sudah tertutup. [gagal] dipanggil dengan pesan
 * kalau server menolak atau tidak menjawab.
 */
private val lbLatar = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

private fun kirimLatar(
    room: String,
    total: Long,
    orang: Int,
    jeda: Int,
    nama: String,
    jangkauan: String,
    gagal: (String) -> Unit,
) {
    lbLatar.launch {
        val r = LuckyBagApi.kirim(room, total, orang, jeda, nama, jangkauan)
        if (r.optInt("ok") != 1) {
            gagal("Lucky Bag: " + r.optString("e").ifBlank { "gagal mengirim" })
        }
    }
}

/** Pilihan jumlah koin dalam pool, mengikuti nominal yang diizinkan server. */
private fun ringkasKoin(n: Long): String = when {
    n >= 1_000_000_000L -> trimNol(n / 1_000_000_000.0) + "B"
    n >= 1_000_000L -> trimNol(n / 1_000_000.0) + "M"
    n >= 1_000L -> trimNol(n / 1_000.0) + "k"
    else -> n.toString()
}

private fun trimNol(d: Double): String {
    val t = String.format(java.util.Locale.US, "%.2f", d).trimEnd('0').trimEnd('.')
    return t
}

/**
 * Dialog kirim Lucky Bag. Jangkauan: "Room" = kantong hanya muncul untuk orang di
 * room ini, "World" = kantong juga diumumkan lewat banner terbang di semua room.
 * Pembagian koin dan pemotongan saldo tetap dikerjakan server.
 */
@Composable
fun LuckyBagSheet(
    roomId: String,
    myUid: String,
    myName: String,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var saldo by remember { mutableStateOf(-1L) }
    // Daftar nominal datang dari server (diatur lewat panel developer). Daftar
    // bawaan dipakai selama server belum menjawab atau gagal dihubungi.
    var daftarNominal by remember { mutableStateOf(LB_NOMINAL) }
    var nominal by remember { mutableStateOf(LB_NOMINAL.first()) }
    var orang by remember { mutableStateOf(3) }
    var tunda by remember { mutableStateOf(0) }
    var dunia by remember { mutableStateOf(false) }
    var sibuk by remember { mutableStateOf(false) }
    var pesan by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val r = LuckyBagApi.info()
        if (r.optInt("ok") == 1) {
            saldo = r.optLong("coins")
            val arr = r.optJSONArray("nominal")
            if (arr != null && arr.length() >= 2) {
                val baru = (0 until arr.length()).map { arr.optLong(it) }.filter { it > 0L }.distinct().sorted()
                if (baru.size >= 2) {
                    daftarNominal = baru
                    // Pilihan yang sudah tidak ada di daftar diganti ke yang terkecil.
                    if (nominal !in baru) nominal = baru.first()
                }
            }
        }
    }

    @Composable
    fun Pil(teks: String, aktif: Boolean, modifier: Modifier = Modifier, klik: () -> Unit) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(20.dp))
                .background(if (aktif) LB_EMAS else Color(0x33FFFFFF))
                .clickable { klik() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                teks,
                color = if (aktif) Color(0xFF2A1450) else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().clickable(
            indication = null,
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
        ) { onDismiss() }) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color(0xFF2A0F1F))
                    .clickable(
                        indication = null,
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    ) { }
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_game_luckybag),
                        contentDescription = null,
                        modifier = Modifier.size(54.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Lucky Bag", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))

                // Jangkauan: hanya room ini, atau semua room.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pil("Room", !dunia, Modifier.weight(1f)) { dunia = false }
                    Pil("World \uD83C\uDF0D", dunia, Modifier.weight(1f)) { dunia = true }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (dunia) "Semua room melihat banner Lucky Bag ini" else "Hanya terlihat di room ini",
                    color = Color(0xFFCBB8FF), fontSize = 11.sp,
                )

                Spacer(Modifier.height(12.dp))
                Text("Total coin (pool)", color = Color(0xFFD9D4E4), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    daftarNominal.forEach { n ->
                        Pil(ringkasKoin(n), nominal == n, Modifier.weight(1f)) { nominal = n }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Jumlah penerima: $orang orang", color = Color(0xFFD9D4E4), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..10).forEach { n ->
                        Pil(n.toString(), orang == n, Modifier.weight(1f)) { orang = n }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Bisa dibuka setelah", color = Color(0xFFD9D4E4), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LB_DELAY.forEach { m ->
                        Pil(if (m == 0) "Langsung" else "$m menit", tunda == m, Modifier.weight(1f)) { tunda = m }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFFF7E27A), Color(0xFFD9A21B))))
                        .clickable(enabled = !sibuk) {
                            sibuk = true
                            // Sheet langsung tutup saat diketuk. Pengiriman berjalan di
                            // latar (scope milik room, bukan milik sheet), dan kalau gagal
                            // pengirim diberi tahu lewat toast karena sheet sudah tertutup.
                            val jumlah = nominal
                            val penerima = orang
                            val jeda = tunda
                            val jangkauan = if (dunia) "world" else "room"
                            val konteks = ctx
                            kirimLatar(roomId, jumlah, penerima, jeda, myName, jangkauan) { galat ->
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    android.widget.Toast.makeText(konteks, galat, android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                            onDismiss()
                        }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (sibuk) "Mengirim..." else "Kirim \u00B7 " + ringkasKoin(nominal),
                        color = Color(0xFF3A2400), fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    )
                }
                if (pesan.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(pesan, color = Color(0xFFFFB4A0), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        if (saldo >= 0) "Saldo: " + fmtKoin(saldo) else "Memuat saldo...",
                        color = Color(0xFFB9A8C9), fontSize = 11.sp, modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (tunda == 0) "Sisa kembali setelah 5 menit" else "Sisa kembali 5 menit setelah dibuka",
                        color = Color(0xFFB9A8C9), fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

/**
 * Dialog OPEN yang muncul otomatis untuk SEMUA orang di room begitu ada kantong
 * baru yang sudah bisa dibuka. Satu ketukan OPEN langsung memanggil server dan
 * koin acak masuk ke dompet. Dialog hasil ("You got") menyusul.
 *
 * Kantong lama (sebelum room dibuka) tidak memicu dialog: yang dihitung hanya
 * kantong yang dibuat setelah user masuk, supaya tidak muncul tumpukan dialog
 * tiap membuka room.
 */
@Composable
fun LuckyBagPopup(roomId: String, myUid: String, myName: String) {
    val scope = rememberCoroutineScope()
    val mulai = remember(roomId) { System.currentTimeMillis() - 15_000L }
    var daftar by remember(roomId) { mutableStateOf(emptyList<LuckyBag>()) }
    // Kantong yang sudah ditutup/diabaikan user pada sesi ini.
    var diabaikan by remember(roomId) { mutableStateOf(setOf<String>()) }
    var sibuk by remember { mutableStateOf(false) }
    var hasil by remember { mutableStateOf<Triple<Long, String, String>?>(null) }
    var galat by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0L) }

    DisposableEffect(roomId) {
        val reg = LuckyBagRepo.listen(roomId) { daftar = it }
        onDispose { reg.remove() }
    }
    // Jam berdetak supaya kantong dengan jeda otomatis memunculkan dialog saat terbuka.
    LaunchedEffect(roomId) {
        while (true) { tick = System.currentTimeMillis(); delay(1000) }
    }
    // Kantong yang waktunya habis: minta server mengembalikan sisa koin ke pengirim.
    LaunchedEffect(daftar, tick / 5000L) {
        val now = System.currentTimeMillis()
        daftar.filter { !it.refunded && now > it.expiresAt && it.ownerUid == myUid }.take(3).forEach {
            scope.launch { LuckyBagApi.kembalikan(roomId, it.id) }
        }
    }

    val sekarang = if (tick == 0L) System.currentTimeMillis() else tick
    val tampil = daftar.firstOrNull { b ->
        b.id !in diabaikan &&
            b.createdAt >= mulai &&
            !b.refunded && !b.habis &&
            b.claimed[myUid] == null &&
            sekarang >= b.openAt && sekarang <= b.expiresAt
    }

    if (tampil != null && hasil == null) {
        val pengirim = tampil.ownerName.ifBlank { "Seseorang" }
        Dialog(
            onDismissRequest = { diabaikan = diabaikan + tampil.id },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF5A1F38), Color(0xFF2A0F1F))))
                        .border(1.5.dp, LB_EMAS, RoundedCornerShape(22.dp))
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape)
                            .background(Color(0xFF3A0F24))
                            .border(2.dp, LB_EMAS, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(pengirim.take(1).uppercase(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(pengirim.uppercase(), color = Color(0xFFE9D8C2), fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Mengirim Lucky Bag", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("\uD83E\uDE99", fontSize = 24.sp)
                        Spacer(Modifier.width(6.dp))
                        Text(ringkasKoin(tampil.total), color = LB_EMAS, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Text(
                        "${tampil.sisaOrang} dari ${tampil.people} paket tersisa",
                        color = Color(0xFFB9A8C9), fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(Color(0xFFFFE68A), Color(0xFFD9A21B))))
                            .clickable(enabled = !sibuk) {
                                sibuk = true
                                galat = ""
                                val bag = tampil
                                scope.launch {
                                    val r = LuckyBagApi.ambil(roomId, bag.id, myName)
                                    sibuk = false
                                    if (r.optInt("ok") == 1) {
                                        hasil = Triple(r.optLong("coins"), bag.ownerName, bag.id)
                                        diabaikan = diabaikan + bag.id
                                        // Catat di chat room supaya terlihat siapa dapat berapa.
                                        runCatching {
                                            Rtdb.ref("messages/$roomId").push().setValue(
                                                hashMapOf<String, Any?>(
                                                    "text" to "\uD83E\uDDE7 " + myName.ifBlank { "Seseorang" } +
                                                        " dapat Lucky Bag dari " + bag.ownerName.ifBlank { "room" } +
                                                        ": " + ringkasKoin(r.optLong("coins")),
                                                    "createdAt" to System.currentTimeMillis(),
                                                ),
                                            )
                                        }
                                    } else {
                                        galat = r.optString("e").ifBlank { "Gagal mengambil" }
                                        // Sudah habis/diambil/ditutup: dialog tidak perlu muncul lagi.
                                        diabaikan = diabaikan + bag.id
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (sibuk) "..." else "OPEN",
                            color = Color(0xFF3A2400), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    if (galat.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(galat, color = Color(0xFFFFB4A0), fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Tutup",
                        color = Color(0xFFB9A8C9), fontSize = 12.sp,
                        modifier = Modifier.clickable { diabaikan = diabaikan + tampil.id }.padding(6.dp),
                    )
                }
            }
        }
    }

    hasil?.let { (dapat, dari, _) ->
        Dialog(
            onDismissRequest = { hasil = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF2A0F1F))
                        .border(1.5.dp, LB_EMAS, RoundedCornerShape(22.dp)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp, topStart = 20.dp, topEnd = 20.dp))
                            .background(Color(0xFFF6EAD0))
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(dari.ifBlank { "Room" }.uppercase(), color = Color(0xFF6B4A22), fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("You got", color = Color(0xFF9A6A12), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("\uD83E\uDE99", fontSize = 30.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(ringkasKoin(dapat), color = Color(0xFF7A1F3D), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .clip(RoundedCornerShape(26.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFFF7E27A), Color(0xFFD9A21B))))
                            .clickable { hasil = null }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("OK", color = Color(0xFF3A2400), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

/** Tingkat 0..3 sesuai empat nominal; makin besar nominalnya makin mencolok. */
private fun tingkatBanner(total: Long): Int = when {
    total >= 13_500_000L -> 3
    total >= 8_100_000L -> 2
    total >= 4_050_000L -> 1
    else -> 0
}

private data class LbBannerData(
    val roomId: String,
    val roomNo: String,
    val roomName: String,
    val ownerUid: String,
    val ownerName: String,
    val micCount: Int,
    val lockHash: String,
    val from: String,
    val total: Long,
    val people: Long,
    val tingkat: Int,
    val ts: Long,
)

/**
 * Banner Lucky Bag untuk kantong "World", bentuknya sama dengan banner gift:
 * pil di bawah status bar yang tampil di semua room dan tab. Ketuk = langsung
 * masuk ke room yang sedang mengirim Lucky Bag. Makin besar nominalnya, makin
 * tebal warna dan lama tampilnya (4 tingkat).
 */
@Composable
fun LuckyBagGlobalBanner(currentRoomId: String?, onOpenRoom: (RoomInfo) -> Unit) {
    var data by remember { mutableStateOf<LbBannerData?>(null) }
    var terakhir by remember { mutableStateOf<Long?>(null) }

    DisposableEffect(Unit) {
        val reg = Rtdb.listen(Rtdb.ref("luckyBagBanner")) { snap ->
            if (!snap.exists()) return@listen
            val ts = snap.child("ts").getValue(Long::class.java) ?: 0L
            val sebelum = terakhir
            terakhir = ts
            // Snapshot pertama hanya dicatat: banner lama tidak diputar ulang saat app dibuka.
            if (sebelum == null || ts == sebelum) return@listen
            if (System.currentTimeMillis() - ts > 30_000L) return@listen
            data = LbBannerData(
                roomId = snap.child("roomId").getValue(String::class.java) ?: "",
                roomNo = snap.child("roomNo").getValue(String::class.java) ?: "",
                roomName = snap.child("roomName").getValue(String::class.java) ?: "",
                ownerUid = snap.child("ownerUid").getValue(String::class.java) ?: "",
                ownerName = snap.child("ownerName").getValue(String::class.java) ?: "",
                micCount = (snap.child("micCount").value as? Number)?.toInt() ?: 8,
                lockHash = snap.child("lockHash").getValue(String::class.java) ?: "",
                from = snap.child("from").getValue(String::class.java) ?: "Seseorang",
                total = snap.child("total").getValue(Long::class.java) ?: 0L,
                people = snap.child("people").getValue(Long::class.java) ?: 0L,
                // Tingkat dari server (mengikuti posisi nominal di panel). Kalau tidak
                // ada, dihitung dari angka seperti dulu.
                tingkat = (snap.child("tingkat").value as? Number)?.toInt()
                    ?: tingkatBanner(snap.child("total").getValue(Long::class.java) ?: 0L),
                ts = ts,
            )
        }
        onDispose { reg.remove() }
    }

    val d = data ?: return
    val tingkat = d.tingkat.coerceIn(0, 3)
    // Banner tampil lebih lama untuk nominal besar: 5, 6, 7, 8 detik.
    LaunchedEffect(d.ts) {
        delay(5000L + tingkat * 1000L)
        if (data?.ts == d.ts) data = null
    }
    val warna = when (tingkat) {
        3 -> listOf(Color(0xFFFF4D6D), Color(0xFFFFB400))
        2 -> listOf(Color(0xFF8E2DE2), Color(0xFFFF6FD8))
        1 -> listOf(Color(0xFFD4380D), Color(0xFFFFA940))
        else -> listOf(Color(0xFF7A1F3D), Color(0xFFC2547A))
    }
    val dalamRoomIni = d.roomId.isNotBlank() && d.roomId == currentRoomId

    Box(
        Modifier.fillMaxWidth().statusBarsPadding().padding(top = (8 + tingkat * 2).dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(warna))
                .border(1.dp, LB_EMAS, RoundedCornerShape(50))
                .clickable(enabled = d.roomId.isNotBlank() && !dalamRoomIni) {
                    onOpenRoom(
                        RoomInfo(
                            id = d.roomId, roomNo = d.roomNo, name = d.roomName.ifBlank { "Room" },
                            ownerUid = d.ownerUid, ownerName = d.ownerName, photoB64 = null,
                            backgroundB64 = null, announcement = "", micCount = d.micCount,
                            lockHash = d.lockHash, online = 0,
                        ),
                    )
                    data = null
                }
                .padding(horizontal = 14.dp, vertical = (8 + tingkat).dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.ic_game_luckybag),
                contentDescription = null,
                modifier = Modifier.size((26 + tingkat * 3).dp),
            )
            Text(
                "${d.from} mengirim Lucky Bag " + ringkasKoin(d.total) + " \u2022 ${d.people} paket" +
                    (if (d.roomName.isNotBlank()) " \u2022 ${d.roomName}" else "") +
                    (if (dalamRoomIni) "" else " \u203A"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (13 + tingkat).sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

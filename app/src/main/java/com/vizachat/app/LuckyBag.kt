package com.vizachat.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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

    suspend fun kirim(room: String, total: Long, people: Int, delay: Int, nama: String): JSONObject =
        panggil("/send", JSONObject().apply {
            put("room", room)
            put("total", total)
            put("people", people)
            put("delay", delay)
            put("nama", nama)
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

/** Lembar Lucky Bag: kirim kantong baru dan ambil kantong yang ada di room. */
@Composable
fun LuckyBagSheet(
    roomId: String,
    myUid: String,
    myName: String,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var daftar by remember(roomId) { mutableStateOf(emptyList<LuckyBag>()) }
    var saldo by remember { mutableStateOf(-1L) }
    var nominal by remember { mutableStateOf(LB_NOMINAL.first()) }
    var orang by remember { mutableStateOf(3) }
    var tunda by remember { mutableStateOf(0) }
    var sibuk by remember { mutableStateOf(false) }
    var pesan by remember { mutableStateOf("") }
    var hasil by remember { mutableStateOf<Pair<Long, String>?>(null) }

    DisposableEffect(roomId) {
        val reg = LuckyBagRepo.listen(roomId) { daftar = it }
        onDispose { reg.remove() }
    }

    LaunchedEffect(Unit) {
        val r = LuckyBagApi.info()
        if (r.optInt("ok") == 1) saldo = r.optLong("coins")
    }

    // Kantong yang waktunya habis dan belum dikembalikan: minta server
    // mengembalikan sisa koin ke pengirim. Aman dipanggil berkali-kali.
    LaunchedEffect(daftar) {
        val now = System.currentTimeMillis()
        daftar.filter { !it.refunded && now > it.expiresAt }.take(3).forEach {
            scope.launch { LuckyBagApi.kembalikan(roomId, it.id) }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF2A1450), Color(0xFF160B2B))))
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Lucky Bag", color = LB_EMAS, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (saldo >= 0) "Saldo " + fmtKoin(saldo) else "Memuat saldo...",
                    color = Color(0xFFCBB8FF),
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("Pilih nominal", color = Color.White, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LB_NOMINAL.forEach { n ->
                    val aktif = nominal == n
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (aktif) LB_EMAS else Color(0x33FFFFFF))
                            .clickable { nominal = n }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            fmtKoin(n),
                            color = if (aktif) Color(0xFF2A1450) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Jumlah penerima: $orang orang", color = Color.White, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10).forEach { n ->
                    val aktif = orang == n
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (aktif) LB_EMAS else Color(0x33FFFFFF))
                            .clickable { orang = n }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            n.toString(),
                            color = if (aktif) Color(0xFF2A1450) else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Bisa diambil setelah", color = Color.White, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LB_DELAY.forEach { m ->
                    val aktif = tunda == m
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (aktif) LB_EMAS else Color(0x33FFFFFF))
                            .clickable { tunda = m }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (m == 0) "Langsung" else "$m menit",
                            color = if (aktif) Color(0xFF2A1450) else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (sibuk) return@Button
                    sibuk = true
                    pesan = ""
                    scope.launch {
                        val r = LuckyBagApi.kirim(roomId, nominal, orang, tunda, myName)
                        sibuk = false
                        if (r.optInt("ok") == 1) {
                            saldo = r.optLong("coins", saldo)
                            pesan = "Kantong terkirim ke room"
                        } else {
                            pesan = r.optString("e").ifBlank { "Gagal mengirim" }
                        }
                    }
                },
                enabled = !sibuk,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = LB_EMAS_TUA),
            ) {
                Text(
                    if (sibuk) "Mengirim..." else "Kirim " + fmtKoin(nominal),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (pesan.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(pesan, color = Color(0xFFFFD9A0), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(16.dp))
            Text("Kantong di room ini", color = Color.White, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            if (daftar.isEmpty()) {
                Text("Belum ada kantong.", color = Color(0xFF9E8FC0), fontSize = 12.sp)
            }
            daftar.forEach { bag ->
                val sekarang = System.currentTimeMillis()
                val sudah = bag.claimed[myUid] != null
                val bisa = !bag.refunded && !bag.habis && !sudah &&
                    sekarang >= bag.openAt && sekarang <= bag.expiresAt
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x22FFFFFF))
                        .padding(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                (bag.ownerName.ifBlank { "Seseorang" }) + " mengirim " + fmtKoin(bag.total),
                                color = LB_EMAS,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                bag.claimedCount.toString() + "/" + bag.people + " diambil, " + bag.status(sekarang),
                                color = Color(0xFFCBB8FF),
                                fontSize = 11.sp,
                            )
                        }
                        if (bisa) {
                            Button(
                                onClick = {
                                    if (sibuk) return@Button
                                    sibuk = true
                                    scope.launch {
                                        val r = LuckyBagApi.ambil(roomId, bag.id, myName)
                                        sibuk = false
                                        if (r.optInt("ok") == 1) {
                                            saldo = r.optLong("saldo", saldo)
                                            hasil = r.optLong("coins") to bag.ownerName
                                        } else {
                                            pesan = r.optString("e").ifBlank { "Gagal mengambil" }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = LB_UNGUB1),
                                enabled = !sibuk,
                            ) { Text("Ambil", fontSize = 12.sp, color = Color.White) }
                        } else {
                            Text(
                                if (sudah) "Sudah kamu ambil" else if (bag.habis) "Habis" else "Menunggu",
                                color = Color(0xFF9E8FC0),
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Tutup", color = Color(0xFFCBB8FF))
            }
        }
    }

    hasil?.let { (dapat, dari) ->
        AlertDialog(
            onDismissRequest = { hasil = null },
            confirmButton = {
                TextButton(onClick = { hasil = null }) { Text("Mantap") }
            },
            title = { Text("Kamu dapat " + fmtKoin(dapat) + " coin") },
            text = { Text("Dari Lucky Bag " + (dari.ifBlank { "room" }) + ". Coin langsung masuk ke dompetmu.") },
        )
    }
}

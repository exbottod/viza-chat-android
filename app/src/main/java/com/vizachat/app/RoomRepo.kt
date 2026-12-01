package com.vizachat.app

import kotlinx.coroutines.async
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

data class RoomInfo(
    val id: String,
    val roomNo: String,
    val name: String,
    val ownerUid: String,
    val ownerName: String,
    val photoB64: String?,
    val backgroundB64: String?,
    val announcement: String,
    val micCount: Int,
    val lockHash: String,
    val online: Int,
    val lockedSeats: List<Int> = emptyList(),
    val pinned: Boolean = false,
    val pinnedAt: Long = 0L,
    /** Daftar admin room yang ditunjuk pemilik room. */
    val admins: List<String> = emptyList(),
) {
    val locked: Boolean get() = lockHash.isNotEmpty()

    /** Pemilik room atau admin room yang ditunjuk: boleh mengurus room ini. */
    fun bolehKelola(uid: String): Boolean = uid.isNotBlank() && (ownerUid == uid || admins.contains(uid))

    fun isAdminRoom(uid: String): Boolean = uid.isNotBlank() && admins.contains(uid)
}

data class Seat(val index: Int, val uid: String, val name: String, val avatarB64: String?, val muted: Boolean)

data class RoomMsg(
    val id: String,
    val text: String,
    val createdAt: Long,
    val uid: String = "",
    val name: String = "",
    val vip: Int = 0,
    val vipUid: String = "",
    val entry: String = "",
    val banner: String = "",
    val img: String = "",
)

fun sha256(s: String): String =
    MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

fun micColumns(count: Int): Int = if (count == 8 || count == 12 || count == 16) 4 else 5

/** Nilai RTDB bisa boolean, angka 1/0, atau teks "true". */
internal fun Any?.keBool(): Boolean = when (this) {
    is Boolean -> this
    is Number -> toDouble() != 0.0
    is String -> trim().equals("true", true) || trim() == "1"
    else -> false
}

object RoomRepo {
    /**
     * Semua perubahan kursi dijalankan satu per satu. Firebase membatalkan
     * transaksi kalau ada tulisan lain ke node kursi yang sama pada saat yang
     * bersamaan, dan itu yang membuat "naik kursi" gagal di room ramai.
     */
    private val kunciKursi = kotlinx.coroutines.sync.Mutex()

    private const val VPS = "https://viza.43-156-99-4.sslip.io"

    /** Token login untuk memanggil server Viza. */
    private suspend fun tokenLogin(): String = try {
        FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token.orEmpty()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        ""
    }

    /**
     * Jalankan aksi kelola room lewat server (memakai akun layanan).
     *
     * Aturan Firestore dan Realtime Database di Firebase hanya mengizinkan
     * pemilik room mengubah room. Admin room yang ditunjuk pemilik jadi ditolak
     * di sana, jadi aksinya dijalankan di server. null = sukses.
     */
    suspend fun aksiKelolaRoom(
        roomId: String,
        aksi: String,
        tambah: org.json.JSONObject = org.json.JSONObject(),
    ): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val t = tokenLogin()
            if (t.isBlank()) return@withContext "Sesi login habis, masuk ulang"
            val isi = org.json.JSONObject().put("t", t).put("room", roomId).put("aksi", aksi)
            val kunci = tambah.keys()
            while (kunci.hasNext()) {
                val k = kunci.next()
                isi.put(k, tambah.get(k))
            }
            val c = (java.net.URL(VPS + "/roomadmin").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            c.outputStream.use { it.write(isi.toString().toByteArray()) }
            val kode = c.responseCode
            val teks = (if (kode in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (kode !in 200..299) {
                return@withContext "Server: " + org.json.JSONObject(teks).optString("e", "gagal ($kode)")
            }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Tidak bisa menghubungi server"
        }
    }

    /** Aksi milik pengguna sendiri di room (turun mic, pemberitahuan masuk). */
    suspend fun aksiSendiri(
        roomId: String,
        aksi: String,
        tambah: org.json.JSONObject = org.json.JSONObject(),
    ): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val t = tokenLogin()
            if (t.isBlank()) return@withContext false
            val isi = org.json.JSONObject().put("t", t).put("room", roomId).put("aksi", aksi)
            val kunci = tambah.keys()
            while (kunci.hasNext()) {
                val k = kunci.next()
                isi.put(k, tambah.get(k))
            }
            val c = (java.net.URL(VPS + "/roomsaya").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            c.outputStream.use { it.write(isi.toString().toByteArray()) }
            val kode = c.responseCode
            try {
                (if (kode in 200..299) c.inputStream else c.errorStream)?.close()
            } catch (e: Exception) { }
            kode in 200..299
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private fun db() = FirebaseFirestore.getInstance()
    private fun roomRef(id: String) = db().collection("rooms").document(id)

    private fun DocumentSnapshot.toRoom(): RoomInfo? {
        if (!exists()) return null
        return RoomInfo(
            id = id,
            roomNo = getString("roomNo") ?: "",
            name = getString("name") ?: "Room",
            ownerUid = getString("ownerUid") ?: "",
            ownerName = getString("ownerName") ?: "",
            photoB64 = getString("photoB64"),
            backgroundB64 = getString("backgroundB64"),
            announcement = getString("announcement") ?: "",
            micCount = (getLong("micCount") ?: 8L).toInt(),
            lockHash = getString("lockHash") ?: "",
            online = (getLong("online") ?: 0L).toInt().coerceAtLeast(0),
            lockedSeats = (get("lockedSeats") as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList(),
            pinned = getBoolean("pinned") ?: false,
            pinnedAt = getLong("pinnedAt") ?: 0L,
            admins = (get("admins") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
        )
    }


    /**
     * Room milik sendiri. Room yang sudah dihapus permanen dari panel dev
     * (ditandai tombstone di Realtime Database) diabaikan, supaya tidak
     * "hidup lagi" dari cache Firestore saat user membuat room baru.
     */
    suspend fun findOwned(ownerUid: String): RoomInfo? {
        val kandidat = try {
            db().collection("rooms").whereEqualTo("ownerUid", ownerUid)
                .get(com.google.firebase.firestore.Source.SERVER).await()
                .documents.mapNotNull { it.toRoom() } +
                try {
                    db().collection("rooms").whereEqualTo("ownerUid", ownerUid)
                        .get(com.google.firebase.firestore.Source.CACHE).await()
                        .documents.mapNotNull { it.toRoom() }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            try {
                db().collection("rooms").whereEqualTo("ownerUid", ownerUid).limit(1).get().await()
                    .documents.firstOrNull()?.toRoom()
                    ?.let { listOf(it) } ?: emptyList()
            } catch (e2: kotlinx.coroutines.CancellationException) {
                throw e2
            } catch (e2: Exception) {
                emptyList()
            }
        }
        return kandidat.distinctBy { it.id }.firstOrNull()
    }

    /**
     * Room yang "dihapus" dari panel dev disembunyikan (roomsHidden/{id}), bukan
     * dimusnahkan: hilang dari daftar, tapi saat pemilik membuat room lagi room
     * yang sama muncul kembali dengan nama/foto yang sudah ada.
     */
    suspend fun isHidden(roomId: String): Boolean = try {
        val s = kotlinx.coroutines.withTimeoutOrNull(4000L) {
            Rtdb.ref("roomsHidden/$roomId").get().await()
        }
        s?.exists() == true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Tampilkan lagi room milik sendiri (dipakai saat pemilik membuat room lagi). */
    suspend fun restoreOwned(roomId: String) {
        try { Rtdb.ref("roomsHidden/$roomId").removeValue().await() } catch (e: Exception) { }
        try { getRoom(roomId, abaikanSembunyi = true)?.let { mirrorRoom(it) } } catch (e: Exception) { }
    }

    suspend fun createRoom(ownerUid: String, ownerName: String, name: String, photoB64: String?): RoomInfo {
        // Cek room milik sendiri dengan batas waktu: kalau Firestore lambat/kuota habis,
        // jangan membuat pengguna menunggu. Cukup 3 detik, lalu lanjut membuat.
        try {
            kotlinx.coroutines.withTimeoutOrNull(3000L) { findOwned(ownerUid) }?.let { return it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
        // Room lama milik sendiri yang ada di Realtime Database (tanpa Firestore).
        try {
            val snap = kotlinx.coroutines.withTimeoutOrNull(3000L) {
                Rtdb.ref("roomsPub").orderByChild("ownerUid").equalTo(ownerUid).limitToFirst(1).get().await()
            }
            val ada = snap?.children?.firstOrNull()
            if (ada != null) {
                val id = ada.key
                if (id != null && !isHidden(id)) pubToRoom(id, ada)?.let { return it }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }

        val ref = db().collection("rooms").document()
        val no = (10000000..99999999).random().toString()
        val created = RoomInfo(ref.id, no, name, ownerUid, ownerName, photoB64, null, "", 8, "", 0)
        val now = System.currentTimeMillis()

        // 1) REALTIME DATABASE = sumber utama. Ditulis lengkap dan DITUNGGU,
        //    supaya room benar-benar tersimpan sebelum pemilik masuk.
        val pub = hashMapOf<String, Any?>(
            "roomNo" to no,
            "name" to name,
            "ownerUid" to ownerUid,
            "ownerName" to ownerName,
            "announcement" to "",
            "micCount" to 8L,
            "lockHash" to "",
            "createdAt" to now,
        )
        var rtdbOk = false
        try {
            rtdbOk = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                Rtdb.ref("roomsPub/" + ref.id).updateChildren(pub).await(); true
            } == true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }

        // 2) Foto room disimpan di node sendiri (roomsBg), sama seperti saat edit pengaturan.
        if (!photoB64.isNullOrBlank()) {
            try {
                kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                    Rtdb.ref("roomsBg/" + ref.id)
                        .updateChildren(hashMapOf<String, Any?>("at" to now, "photo" to photoB64)).await()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { }
            RoomImg.simpan(ref.id, photoB64, null)
        }

        // 3) Firestore = cadangan. Tidak boleh menahan pemilik masuk room.
        val data = hashMapOf<String, Any?>(
            "roomNo" to no,
            "name" to name,
            "ownerUid" to ownerUid,
            "ownerName" to ownerName,
            "photoB64" to photoB64,
            "backgroundB64" to null,
            "announcement" to "",
            "micCount" to 8,
            "lockHash" to "",
            "online" to 0,
            "createdAt" to now,
        )
        val fsOk = try {
            kotlinx.coroutines.withTimeoutOrNull(6000L) { ref.set(data).await(); true } == true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { false }
        if (!fsOk) {
            // Teruskan penulisan Firestore di latar belakang (tidak menahan layar).
            ref.set(data)
        }
        if (!rtdbOk && !fsOk) {
            throw Exception("koneksi lambat, coba lagi")
        }
        return created
    }

    // ===== DAFTAR ROOM DI REALTIME DATABASE (roomsPub/{roomId}) =====
    // Tab Party tidak lagi bergantung Firestore: setiap room dicermin ke RTDB,
    // jadi daftar room tetap tampil walau kuota Firestore habis / error.
    fun mirrorRoom(r: RoomInfo) {
        try {
            // Room lama yang sudah dihapus permanen tidak boleh dicerminkan ulang.
            if (r.id.isBlank()) return
            val ref = Rtdb.ref("roomsPub/" + r.id)
            // RTDB adalah sumber kebenaran. Salinan Firestore sering lebih tua
            // (panel hanya pasti menulis ke RTDB), jadi mirror TIDAK boleh
            // menimpa apa pun yang sudah ada: nama baru dari panel, sematan,
            // foto, dan pengumuman harus tetap seperti yang tersimpan.
            // Mirror hanya mengisi kolom yang masih kosong (room baru / hilang).
            ref.get().addOnSuccessListener { snap ->
                val isi = hashMapOf<String, Any?>()
                fun kosong(k: String) = snap.child(k).value.let { it == null || (it is String && it.isBlank()) }
                if (kosong("roomNo")) isi["roomNo"] = r.roomNo
                if (kosong("name")) isi["name"] = r.name
                if (kosong("ownerUid")) isi["ownerUid"] = r.ownerUid
                if (kosong("ownerName")) isi["ownerName"] = r.ownerName
                if (!snap.child("micCount").exists()) isi["micCount"] = r.micCount.toLong()
                if (!snap.child("lockHash").exists()) isi["lockHash"] = r.lockHash
                if (!snap.child("createdAt").exists()) isi["createdAt"] = System.currentTimeMillis()
                // Sematan berasal dari panel. Jangan pernah menimpanya, tapi
                // pulihkan kalau hilang dari roomsPub (mis. room disembunyikan
                // lalu dibuat lagi) selama salinan Firestore masih menyimpannya.
                if (!snap.child("pinned").exists() && r.pinned) {
                    isi["pinned"] = true
                    if (r.pinnedAt > 0) isi["pinnedAt"] = r.pinnedAt
                }
                if (isi.isNotEmpty()) ref.updateChildren(isi)
            }
        } catch (e: Exception) { }
    }

    private fun com.google.firebase.database.DataSnapshot.toRtRoom(): RoomInfo? {
        val id = key ?: return null
        val owner = child("ownerUid").getValue(String::class.java) ?: return null
        return RoomInfo(
            id = id,
            roomNo = child("roomNo").getValue(String::class.java) ?: "",
            name = child("name").getValue(String::class.java) ?: "Room",
            ownerUid = owner,
            ownerName = child("ownerName").getValue(String::class.java) ?: "",
            photoB64 = child("photoB64").getValue(String::class.java),
            // Latar room dulu selalu null di jalur ini, jadi latar yang disimpan
            // pemilik tidak pernah tampil walau sudah tersimpan di Firestore.
            backgroundB64 = child("backgroundB64").getValue(String::class.java),
            announcement = child("announcement").getValue(String::class.java) ?: "",
            micCount = (child("micCount").value as? Number)?.toInt() ?: 8,
            lockHash = child("lockHash").getValue(String::class.java) ?: "",
            online = 0,
            lockedSeats = emptyList(),
            pinned = child("pinned").value.keBool(),
            pinnedAt = (child("pinnedAt").value as? Number)?.toLong() ?: 0L,
        )
    }

    /**
     * Nama pemilik room HARUS mengikuti nama profil terbaru.
     * Dulu nama disimpan sekali saat room dibuat, jadi kalau user ganti nama,
     * tulisan di bawah nama room tetap nama lama. Fungsi ini memperbarui:
     *  - roomsPub/{roomId}/ownerName (dibaca daftar room)
     *  - kursi mic aktif milik user tersebut (seats/{roomId})
     *  - salinan Firestore rooms (kalau kuota tersedia)
     */
    fun syncOwnerName(uid: String, name: String) {
        val nm = name.trim()
        if (uid.isBlank() || nm.isEmpty()) return
        try {
            Rtdb.ref("roomsPub").get().addOnSuccessListener { snap ->
                snap.children.forEach { c ->
                    if ((c.child("ownerUid").value as? String) == uid) {
                        c.ref.child("ownerName").setValue(nm)
                    }
                }
            }
            Rtdb.ref("seats").get().addOnSuccessListener { snap ->
                snap.children.forEach { room ->
                    room.children.forEach { seat ->
                        if ((seat.child("uid").value as? String) == uid) {
                            seat.ref.child("name").setValue(nm)
                        }
                    }
                }
            }
        } catch (e: Exception) { }
        try {
            db().collection("rooms").whereEqualTo("ownerUid", uid).get()
                .addOnSuccessListener { qs -> qs.documents.forEach { it.reference.update("ownerName", nm) } }
        } catch (e: Exception) { }
    }

    /** Daftar room: REALTIME DATABASE saja (roomsPub). Firestore tidak lagi dipakai
     *  di sini karena listener 100 dokumen terus-menerus menghabiskan kuota baca. */
    fun observeRoomsMerged(onChange: (List<RoomInfo>) -> Unit): Reg {
        val r1 = Rtdb.listen(Rtdb.ref("roomsPub")) { snap ->
            onChange(snap.children.mapNotNull { it.toRtRoom() })
        }
        return Reg { r1.remove() }
    }

    fun observeRooms(onChange: (List<RoomInfo>) -> Unit): ListenerRegistration =
        db().collection("rooms").orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener { snap, _ ->
                if (snap != null) onChange(snap.documents.mapNotNull { it.toRoom() })
            }

    /** Data room realtime dari Realtime Database (bukan Firestore). */
    fun observeRoom(id: String, onChange: (RoomInfo?) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("roomsPub/$id")) { snap -> onChange(pubToRoom(id, snap)) }

    /** Room dari mirror Realtime Database roomsPub/{id}: dipakai sebagai cadangan
     *  saat Firestore macet / kuota habis supaya masuk room tidak muter-muter. */
    fun pubToRoom(id: String, s: com.google.firebase.database.DataSnapshot): RoomInfo? {
        if (!s.exists()) return null
        // Mirror parsial (misal hanya micCount) belum cukup untuk membuka room.
        if ((s.child("name").value as? String).isNullOrBlank() && (s.child("ownerUid").value as? String).isNullOrBlank()) return null
        fun str(k: String): String = s.child(k).value as? String ?: ""
        return RoomInfo(
            id = id,
            roomNo = str("roomNo"),
            name = str("name").ifBlank { "Room" },
            ownerUid = str("ownerUid"),
            ownerName = str("ownerName"),
            // Gambar tidak dibaca dari daftar room (lihat RoomImg).
            photoB64 = null,
            backgroundB64 = null,
            announcement = str("announcement"),
            micCount = ((s.child("micCount").value as? Long) ?: 8L).toInt(),
            lockHash = str("lockHash"),
            online = 0,
            lockedSeats = emptyList(),
            // Panel kadang menulis 1/0 atau "true"/"false", bukan boolean.
            // Dulu semat yang sudah tersimpan tetap dianggap tidak disematkan.
            pinned = s.child("pinned").value.keBool(),
            pinnedAt = (s.child("pinnedAt").value as? Long) ?: 0L,
        )
    }

    /**
     * Cari room lewat nomor room (angka yang tampil di aplikasi) atau id dokumen.
     * Memakai Realtime Database (roomsPub) supaya tidak kena kuota Firestore.
     * Room yang disembunyikan dari panel tidak ikut muncul.
     */
    suspend fun cariByNomor(q: String): RoomInfo? {
        val kunci = q.trim()
        if (kunci.isEmpty()) return null
        // ID user pemilik (mis. 100001) juga dianggap ID room: orang biasanya
        // hanya hafal satu angka itu, sedangkan nomor room asli 8 digit acak.
        var uidPemilik = ""
        try {
            val u = kotlinx.coroutines.withTimeoutOrNull(4000L) { Rtdb.ref("ids/i/$kunci").get().await() }
            if (u != null && u.exists()) {
                uidPemilik = u.child("uid").value as? String ?: ""
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
        try {
            val snap = kotlinx.coroutines.withTimeoutOrNull(6000L) {
                Rtdb.ref("roomsPub").get().await()
            }
            if (snap != null) {
                for (c in snap.children) {
                    val id = c.key ?: continue
                    val no = c.child("roomNo").value?.toString().orEmpty()
                    val pemilik = c.child("ownerUid").value as? String ?: ""
                    if (no == kunci || id == kunci || (uidPemilik.isNotEmpty() && pemilik == uidPemilik)) {
                        if (isHidden(id)) continue
                        pubToRoom(id, c)?.let { return it }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
        return null
    }

    suspend fun getRoom(id: String, abaikanSembunyi: Boolean = false): RoomInfo? {
        // Room yang disembunyikan dari panel tidak bisa dimasuki lewat daftar/link,
        // kecuali pemiliknya sedang membuka lagi room tersebut.
        if (!abaikanSembunyi && isHidden(id)) return null
        // REALTIME DATABASE dulu (bebas kuota Firestore): roomsPub/{id}.
        try {
            val snap = kotlinx.coroutines.withTimeoutOrNull(5000L) { Rtdb.ref("roomsPub/$id").get().await() }
            val rt = snap?.let { pubToRoom(id, it) }
            if (rt != null) return rt
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }
        // Cadangan Firestore (kalau mirror RTDB belum ada).
        return try {
            val fs = kotlinx.coroutines.withTimeoutOrNull(6000L) { db().collection("rooms").document(id).get().await().toRoom() }
            if (fs != null) mirrorRoom(fs)
            fs
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    fun observeSeats(id: String, onChange: (Map<Int, Seat>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("seats/$id")) { snap ->
            val list = snap.children.mapNotNull { c ->
                val i = c.key?.toIntOrNull() ?: return@mapNotNull null
                val uid = c.child("uid").getValue(String::class.java) ?: return@mapNotNull null
                Seat(
                    i,
                    uid,
                    c.child("name").getValue(String::class.java) ?: "",
                    c.child("avatarB64").getValue(String::class.java),
                    c.child("muted").value == true,
                )
            }
            onChange(list.associateBy { it.index })
        }

    fun observeMessages(id: String, limit: Int = 50, onChange: (List<RoomMsg>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("messages/$id").limitToLast(limit)) { snap ->
            onChange(
                snap.children.map { c ->
                    RoomMsg(
                        c.key ?: "",
                        c.child("text").getValue(String::class.java) ?: "",
                        (c.child("createdAt").value as? Number)?.toLong() ?: 0L,
                        c.child("uid").getValue(String::class.java) ?: "",
                        c.child("name").getValue(String::class.java) ?: "",
                        (c.child("vip").value as? Number)?.toInt() ?: 0,
                        c.child("vipUid").getValue(String::class.java) ?: "",
                        c.child("entry").getValue(String::class.java) ?: "",
                        c.child("banner").getValue(String::class.java) ?: "",
                        c.child("img").getValue(String::class.java) ?: "",
                    )
                },
            )
        }

    /** Room tempat user sedang berada; null jika tidak sedang live. */
    suspend fun liveRoomOf(uid: String): String? = try {
        Rtdb.ref("live/$uid").get().await().getValue(String::class.java)?.ifBlank { null }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    fun observeAllOnline(onChange: (Map<String, Int>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("members")) { snap ->
            onChange(snap.children.associate { (it.key ?: "") to it.childrenCount.toInt() })
        }

    /**
     * Keanggotaan room apa adanya: uid -> waktu terakhir hadir (ms server).
     * Nilai lama berbentuk 'true' dianggap hadir saat pembacaan.
     */
    fun observeMembersRinci(id: String, onChange: (Map<String, Long>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("members/$id")) { snap ->
            val kini = System.currentTimeMillis()
            onChange(
                snap.children.mapNotNull { c ->
                    val k = c.key ?: return@mapNotNull null
                    val v = c.value
                    k to when (v) {
                        is Number -> v.toLong()
                        is Boolean -> kini
                        else -> kini
                    }
                }.toMap(),
            )
        }

    fun observeMembers(id: String, onChange: (Set<String>) -> Unit): Reg =
        observeMembersRinci(id) { m -> onChange(m.keys) }

    /** Menegaskan kita masih hadir (dipanggil berkala selama layar room terbuka). */
    fun denyut(roomId: String, uid: String) {
        if (roomId.isBlank() || uid.isBlank()) return
        try {
            Rtdb.ref("members/$roomId/$uid").setValue(Rtdb.serverNow())
            Rtdb.ref("live/$uid").setValue(roomId)
        } catch (e: Exception) {
        }
    }

    /**
     * Denyut kehadiran lewat HTTP biasa, dipakai saat aplikasi di latar dan
     * koneksi database sengaja diputus. Hanya menulis ~200 byte per 25 detik dan
     * TIDAK mengunduh apa pun, jadi tidak berebut jaringan dengan aplikasi lain.
     * Nilai ditulis sebagai penanda waktu server (".sv": "timestamp") supaya jam
     * HP yang meleset tidak membuat kehadiran dianggap basi.
     */
    fun denyutHttp(roomId: String, uid: String) {
        if (roomId.isBlank() || uid.isBlank()) return
        try {
            val anggota = java.net.URL("$RTDB_URL/members/$roomId/$uid.json")
            val c1 = anggota.openConnection() as java.net.HttpURLConnection
            c1.requestMethod = "PUT"
            c1.connectTimeout = 8000
            c1.readTimeout = 8000
            c1.doOutput = true
            c1.setRequestProperty("Content-Type", "application/json")
            c1.outputStream.use { it.write("{\".sv\":\"timestamp\"}".toByteArray(Charsets.UTF_8)) }
            c1.inputStream?.close()
            val hidup = java.net.URL("$RTDB_URL/live/$uid.json")
            val c2 = hidup.openConnection() as java.net.HttpURLConnection
            c2.requestMethod = "PUT"
            c2.connectTimeout = 8000
            c2.readTimeout = 8000
            c2.doOutput = true
            c2.setRequestProperty("Content-Type", "application/json")
            c2.outputStream.use { it.write(org.json.JSONObject.quote(roomId).toByteArray(Charsets.UTF_8)) }
            c2.inputStream?.close()
        } catch (e: Exception) {
        }
    }

    /**
     * Kursi yang penghuninya sudah tidak hadir dilepas. Dijalankan owner/admin room
     * supaya foto orang yang aplikasinya sudah mati tidak menempel di kursi mic.
     */
    suspend fun lepasKursiYatim(roomId: String, hadir: Set<String>, uidSaya: String) {
        try {
            val base = Rtdb.ref("seats/$roomId")
            val buang = HashMap<String, Any?>()
            for (c in base.get().await().children) {
                val kunci = c.key ?: continue
                val uid = c.child("uid").getValue(String::class.java) ?: continue
                if (uid != uidSaya && uid !in hadir) buang[kunci] = null
            }
            if (buang.isNotEmpty()) {
                base.updateChildren(buang).await()
                for (k in buang.keys) Rtdb.ref("micPoints/$roomId/$k").removeValue()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    fun observeLocks(id: String, onChange: (Set<Int>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("locks/$id")) { snap ->
            onChange(snap.children.mapNotNull { it.key?.toIntOrNull() }.toSet())
        }

    /** Hapus semua chat publik di room (untuk semua orang). null = sukses. */
    suspend fun clearMessages(roomId: String): String? = try {
        Rtdb.ref("messages/$roomId").removeValue().await()
        null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        if (aksiKelolaRoom(roomId, "chat") == null) null else (e.message ?: "Gagal menghapus chat")
    }

    suspend fun join(roomId: String, name: String, vip: Int = 0, entry: String = "", banner: String = "") {
        try {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            // Dua pemeriksaan dijalankan bersamaan, bukan berurutan.
            val (dilarang, siluman) = kotlinx.coroutines.coroutineScope {
                val a = async { isBanned(roomId, uid) }
                val b = async { SvipRepo.myOn(uid, "invisibleRoom", 7) }
                a.await() to b.await()
            }
            if (dilarang) return
            // Invisible in rooms (SVIP7): masuk room tanpa terlihat sampai naik mic.
            if (siluman) return
            val me = Rtdb.ref("members/$roomId/$uid")
            me.onDisconnect().removeValue()
            val live = Rtdb.ref("live/$uid")
            live.onDisconnect().removeValue()
            // Keanggotaan dan penanda LIVE ditulis bersamaan.
            kotlinx.coroutines.coroutineScope {
                // Waktu server, bukan 'true': keanggotaan yang tertinggal (aplikasi
                // mati tanpa sempat memutus) bisa dikenali basi dan dilepas sendiri.
                val m = async { me.setValue(Rtdb.serverNow()).await() }
                val l = async { live.setValue(roomId).await() }
                m.await(); l.await()
            }
            // Pemberitahuan "masuk kamar" ditulis langsung dari HP lebih dulu.
            // Dulu server VPS yang menulis lebih dulu, tetapi server itu masih
            // memakai kunci layanan project lama: jawabannya 200 padahal pesannya
            // masuk ke database lain. Akibatnya cadangan dari HP tidak pernah
            // dijalankan dan pemberitahuan masuk kamar (beserta efek masuk) tidak
            // pernah muncul di room project ini.
            var terkirim = false
            repeat(2) {
                if (terkirim) return@repeat
                terkirim = try {
                    Rtdb.ref("messages/$roomId").push().setValue(
                        hashMapOf<String, Any?>(
                            "text" to "$name masuk kamar",
                            "name" to name,
                            "createdAt" to System.currentTimeMillis(),
                            "vip" to vip,
                            "entry" to entry,
                            "banner" to banner,
                            "vipUid" to (if (vip > 0 || entry.isNotBlank() || banner.isNotBlank()) uid else ""),
                        ),
                    ).await()
                    true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    kotlinx.coroutines.delay(500L)
                    false
                }
            }
            if (!terkirim) {
                // Cadangan terakhir: minta server menulis pemberitahuannya.
                val lewatServer = aksiSendiri(
                    roomId,
                    "masuk",
                    org.json.JSONObject().put("name", name).put("vip", vip)
                        .put("entry", entry).put("banner", banner),
                )
                if (!lewatServer) {
                    VipAssets.diag["masuk_gagal"] =
                        "Pemberitahuan masuk kamar gagal ditulis (HP & server)"
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    /** Satu catatan kick (daftar hitam) di sebuah room. */
    data class RoomBan(
        val uid: String,
        val name: String,
        val until: Long, // 0 = permanen
        val at: Long,
    ) {
        fun active(now: Long = System.currentTimeMillis()): Boolean = until <= 0L || until > now

        /** Sisa waktu dalam bahasa manusia. */
        fun sisa(now: Long = System.currentTimeMillis()): String {
            if (until <= 0L) return "Permanen"
            val ms = until - now
            if (ms <= 0L) return "Sudah berakhir"
            val mnt = ms / 60000L
            return when {
                mnt < 60L -> "$mnt menit lagi"
                mnt < 1440L -> "${mnt / 60L} jam ${mnt % 60L} menit lagi"
                else -> "${mnt / 1440L} hari lagi"
            }
        }
    }

    private fun parseBan(uid: String, s: com.google.firebase.database.DataSnapshot): RoomBan {
        // Data lama disimpan sebagai "true" (berarti permanen).
        if (s.value is Boolean) return RoomBan(uid = uid, name = "", until = 0L, at = 0L)
        return RoomBan(
            uid = uid,
            name = s.child("name").getValue(String::class.java) ?: "",
            until = (s.child("until").value as? Number)?.toLong() ?: 0L,
            at = (s.child("at").value as? Number)?.toLong() ?: 0L,
        )
    }

    /** Data kick yang masih berlaku di satu room. null = tidak di-kick. */
    suspend fun banOf(roomId: String, uid: String): RoomBan? {
        val s = try {
            Rtdb.ref("blacklist/$roomId/$uid").get().await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        if (!s.exists()) return null
        val b = parseBan(uid, s)
        if (!b.active()) {
            // Kick sementara sudah lewat: bersihkan sendiri supaya tidak mengunci selamanya.
            try {
                Rtdb.ref("blacklist/$roomId/$uid").removeValue().await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            return null
        }
        return b
    }

    /** Apakah user di-kick (daftar hitam) dari room ini. */
    /**
     * Keanggotaan room ditegaskan lagi setelah aplikasi kembali dari latar
     * belakang. Saat HP masuk latar, sambungan Realtime Database putus dan
     * server menjalankan onDisconnect: keanggotaan kita dihapus, kursi kita
     * tidak lagi dihitung, dan penanda LIVE hilang. Tanpa penegasan ini room
     * tampak macet setelah kembali dari WhatsApp atau APK lain.
     */
    suspend fun klaimKembali(roomId: String, uid: String, seat: Int?, name: String = "") {
        try {
            if (roomId.isBlank() || uid.isBlank()) return
            val me = Rtdb.ref("members/$roomId/$uid")
            val live = Rtdb.ref("live/$uid")
            me.onDisconnect().removeValue()
            live.onDisconnect().removeValue()
            // Ditulis hanya kalau memang hilang, supaya orang lain di room tidak
            // melihat kursi/anggota berkedip setiap kita kembali ke aplikasi.
            kotlinx.coroutines.coroutineScope {
                val a = async {
                    val ada = try { me.get().await().exists() } catch (e: Exception) { false }
                    if (!ada) me.setValue(Rtdb.serverNow()).await()
                }
                val b = async {
                    val ada = try { live.get().await().exists() } catch (e: Exception) { false }
                    if (!ada) live.setValue(roomId).await()
                }
                a.await(); b.await()
            }
            // Kursi dipegang lagi kalau memang tadi kita duduk di situ.
            if (seat != null) {
                // Kalau kita sudah tercatat di kursi LAIN, jangan menulis kursi ini:
                // itu yang dulu menarik pengguna kembali ke kursi lama setelah pindah.
                //
                // Dulu seluruh seats/{room} dibaca ulang tiap kembali dari aplikasi
                // lain, padahal tiap kursi menyimpan foto base64 (sekitar 6,5 KB per
                // kursi, bisa 50 KB lebih untuk satu room). Di jaringan lemah itu yang
                // membuat "Mengunduh data" tidak selesai. Sekarang hanya kolom uid
                // (shallow, tanpa foto) yang diminta lewat query, lalu satu kursi
                // tujuan dibaca sendiri.
                val kursi = Rtdb.ref("seats/$roomId/$seat")
                // Hanya kolom uid yang diminta per kursi. Satu kursi penuh ~6,5 KB karena
                // memuat foto base64, sedangkan uid-nya ~30 byte (sekitar 200 kali lebih
                // kecil). Nomor kursi 0..19 diperiksa paralel; kursi kosong dijawab
                // cepat dan murah. Batas 6 detik: jaringan lemah tidak menahan pemakai.
                val uidKursi: Map<Int, String?>? = try {
                    kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                        kotlinx.coroutines.coroutineScope {
                            (0 until 20).map { n ->
                                async {
                                    n to (try {
                                        Rtdb.ref("seats/$roomId/$n/uid").get().await()
                                            .getValue(String::class.java)
                                    } catch (e: Exception) { null })
                                }
                            }.map { it.await() }.toMap()
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                // Jaringan lemah: jangan menahan pemakai, lewati penegasan kursi.
                // Kursinya tetap ada di server; yang dilewati hanya penegasan ulang.
                if (uidKursi == null) return
                val kursiLain = uidKursi.any { (n, u) -> n != seat && u == uid }
                if (kursiLain) return
                val pemilik: String? = uidKursi[seat]

                if (pemilik.isNullOrBlank() || pemilik == uid) {
                    val data = HashMap<String, Any?>()
                    data["uid"] = uid
                    if (name.isNotBlank()) data["name"] = name
                    kursi.updateChildren(data).await()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    suspend fun isBanned(roomId: String, uid: String): Boolean = banOf(roomId, uid) != null

    /**
     * Owner menendang user keluar room. User otomatis masuk daftar hitam.
     * [durationMs] = 0 berarti permanen, selain itu kick sementara.
     * null = sukses.
     */
    suspend fun kickFromRoom(roomId: String, uid: String, name: String = "", durationMs: Long = 0L): String? {
        // FIX Anti Kick (SVIP5): user yang mengaktifkan tidak bisa ditendang.
        val pub = try {
            UserDirectory.findByUid(uid)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        if (pub != null && vipActive(pub.vip, pub.vipUntil) && pub.vip >= 5 && pub.svipOn("antiKick")) {
            return "User ini mengaktifkan Anti Kick"
        }
        val now = System.currentTimeMillis()
        val until = if (durationMs > 0L) now + durationMs else 0L
        return try {
            val seats = Rtdb.ref("seats/$roomId").get().await()
            val seatKey = seats.children.firstOrNull { it.child("uid").getValue(String::class.java) == uid }?.key
            if (seatKey != null) Rtdb.ref("seats/$roomId/$seatKey").removeValue().await()
            Rtdb.ref("members/$roomId/$uid").removeValue().await()
            Rtdb.ref("live/$uid").removeValue().await()
            Rtdb.ref("blacklist/$roomId/$uid").setValue(
                hashMapOf(
                    "name" to (name.ifBlank { pub?.name ?: "" }),
                    "until" to until,
                    "at" to now,
                ),
            ).await()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            aksiKelolaRoom(
                roomId,
                "ban",
                org.json.JSONObject().put("uid", uid).put("name", name).put("durationMs", durationMs),
            ) ?: return null
            e.message ?: "Gagal menendang user"
        }
    }

    /** Membuka kick: user boleh masuk room lagi. */
    /** Simpan pengaturan room (roomCfg); kalau HP ditolak, dikerjakan server. */
    suspend fun setCfgRoom(roomId: String, kunci: String, nilai: Boolean): String? {
        try {
            Rtdb.ref("roomCfg/$roomId/$kunci").setValue(nilai).await()
            return null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val err = aksiKelolaRoom(
                roomId, "cfg",
                org.json.JSONObject().put("key", kunci).put("nilai", nilai),
            )
            return err ?: null
        }
    }

    /**
     * Kosongkan poin mic di layar publik (kalkulator).
     *
     * Aturan RTDB kadang menolak tulisan dari HP, dan dulu penolakan itu
     * diabaikan sehingga poin lama muncul lagi. Sekarang kalau HP ditolak,
     * penghapusan dikerjakan server.
     */
    suspend fun bersihkanPoinMic(roomId: String): String? {
        var gagal = ""
        try {
            Rtdb.ref("micPoints/$roomId").removeValue().await()
            return null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            gagal = e.message ?: "ditolak"
        }
        // Cara kedua: tulis 0 untuk tiap kursi.
        try {
            val nol = hashMapOf<String, Any?>()
            val snap = Rtdb.ref("micPoints/$roomId").get().await()
            for (c in snap.children) nol[c.key ?: continue] = 0L
            if (nol.isNotEmpty()) Rtdb.ref("micPoints/$roomId").updateChildren(nol).await()
            return null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            gagal = e.message ?: gagal
        }
        // Cara ketiga: lewat server dompet (punya akses admin).
        val err = aksiKelolaRoom(roomId, "poin")
        if (err == null) return null
        return err.ifBlank { gagal.ifBlank { "Gagal mengosongkan poin mic" } }
    }

    suspend fun unbanFromRoom(roomId: String, uid: String): String? = try {
        Rtdb.ref("blacklist/$roomId/$uid").removeValue().await()
        null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        if (aksiKelolaRoom(roomId, "unban", org.json.JSONObject().put("uid", uid)) == null) null
        else (e.message ?: "Gagal membuka kick")
    }

    fun observeBans(roomId: String, onChange: (List<RoomBan>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("blacklist/$roomId")) { snap ->
            val now = System.currentTimeMillis()
            onChange(
                snap.children.mapNotNull { c ->
                    val id = c.key ?: return@mapNotNull null
                    val b = parseBan(id, c)
                    if (b.active(now)) b else null
                }.sortedBy { it.name.lowercase() },
            )
        }

    fun observeBlacklist(roomId: String, onChange: (Set<String>) -> Unit): Reg =
        Rtdb.listen(Rtdb.ref("blacklist/$roomId")) { snap ->
            onChange(snap.children.mapNotNull { it.key }.toSet())
        }

    suspend fun leave(roomId: String, uid: String) {
        try {
            val me = Rtdb.ref("members/$roomId/$uid")
            me.onDisconnect().cancel()
            me.removeValue().await()
            Rtdb.ref("live/$uid").removeValue().await()
            val base = Rtdb.ref("seats/$roomId")
            val upd = HashMap<String, Any?>()
            for (c in base.get().await().children) {
                if (c.child("uid").getValue(String::class.java) == uid) upd[c.key!!] = null
            }
            if (upd.isNotEmpty()) base.updateChildren(upd).await()
            // Poin mic ikut di-reset saat user turun kursi, supaya
            // orang yang duduk berikutnya tidak mewarisi poin lama.
            for (k in upd.keys) {
                Rtdb.ref("micPoints/$roomId/$k").removeValue()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    /** Foto kursi 128 px yang sudah pernah dibuat, supaya naik kursi tidak mengolah gambar lagi. */
    private val avatarKursiCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun takeSeat(
        roomId: String,
        index: Int,
        uid: String,
        name: String,
        avatarB64: String?,
        kursiLama: Int? = null,
    ): String? = kunciKursi.withLock { takeSeatSekali(roomId, index, uid, name, avatarB64, kursiLama) }

    private suspend fun takeSeatSekali(
        roomId: String,
        index: Int,
        uid: String,
        name: String,
        avatarB64: String?,
        kursiLama: Int? = null,
    ): String? {
        return try {
            val base = Rtdb.ref("seats/$roomId")
            // Pastikan kehadiran tertulis SEBELUM kursi diklaim. Tanpa ini,
            // naik kursi bisa terjadi saat catatan kehadiran belum ada, lalu
            // orang lain menganggap kursi itu milik akun yang tidak hadir dan
            // melepasnya: kursi hilang sendiri sesaat setelah dinaiki.
            denyut(roomId, uid)
            // Tiga pemeriksaan izin dijalankan bersamaan, bukan satu per satu:
            // naik kursi jadi terasa langsung, bukan menunggu tiga putaran jaringan.
            val cek = kotlinx.coroutines.coroutineScope {
                val kunci = async { Rtdb.ref("locks/$roomId/$index").get().await().exists() }
                val larangan = async {
                    Rtdb.ref("roomBans/$roomId/$uid/mic").get().await().getValue(Boolean::class.java) == true
                }
                val hadir = async {
                    Rtdb.ref("members/$roomId").get().await().children.mapNotNull { it.key }.toSet()
                }
                Triple(kunci.await(), larangan.await(), hadir.await())
            }
            if (cek.first) return "Mic ini dikunci oleh owner"
            if (cek.second) return "Kamu dilarang naik mic di room ini"
            val present = cek.third
            // Foto kursi dulu kosong kalau profil belum termuat saat naik kursi,
            // sehingga yang tampil hanya huruf awal nama. Ambil dari cache profil.
            // Foto kursi disimpan versi kecil saja: node seats dikirim ulang ke
            // semua orang setiap ada perubahan kursi, jadi foto penuh membuat
            // masuk room terasa berat.
            val sumberFoto = avatarB64?.takeIf { it.isNotBlank() } ?: UserCache.peek(uid)?.avatarB64
            val avatar = avatarKursiCache[uid] ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                ProfileRepo.avatarKecil(sumberFoto, 128)
            }?.also { if (it.isNotBlank()) avatarKursiCache[uid] = it }
            // Menulis seluruh node seats kena "Permission denied": aturan database
            // hanya mengizinkan menulis kursi milik sendiri. Jadi kursi baru
            // diklaim lewat transaksi pada satu kursi itu saja, lalu kursi lama
            // milik uid yang sama dihapus per kursi (updateChildren ke anak-anak).
            // Pembersihan otomatis di layar (rapikanKursiGanda) sudah dihapus
            // karena bisa membuang kursi yang baru dinaiki -> user turun sendiri.
            val err = Rtdb.tx(base.child(index.toString())) { d ->
                val curUid = d.child("uid").getValue(String::class.java)
                if (curUid != null && curUid != uid && curUid in present) {
                    "Kursi sudah terisi"
                } else {
                    d.value = hashMapOf<String, Any?>(
                        "uid" to uid,
                        "name" to name,
                        "avatarB64" to avatar,
                        "muted" to false,
                    )
                    null
                }
            }
            if (err != null) return err
            // Kursi lama dihapus. Daftar kursi dibaca sekali dan SEMUA kursi lain milik
            // uid yang sama dibersihkan, bukan hanya kursi yang diingat layar: kalau
            // satu penghapusan gagal (jaringan putus sesaat), foto kita tertinggal di
            // mic lain dan terlihat sebagai profil dobel oleh semua orang di room.
            val lama = HashMap<String, Any?>()
            for (c in base.get().await().children) {
                val kunci = c.key ?: continue
                if (kunci == index.toString()) continue
                if (c.child("uid").getValue(String::class.java) == uid) lama[kunci] = null
            }
            if (lama.isNotEmpty()) base.updateChildren(lama).await()
            for (k in lama.keys) Rtdb.ref("micPoints/$roomId/$k").removeValue()
            // Pemeriksaan akhir: pastikan hanya kursi tujuan yang masih atas nama kita.
            // Kalau ada sisa (penghapusan terpotong jaringan), dibersihkan sekali lagi
            // supaya tidak ada profil ganda dan tidak ada yang menarik kita kembali.
            try {
                val sisa = HashMap<String, Any?>()
                for (c in base.get().await().children) {
                    val kunci = c.key ?: continue
                    if (kunci != index.toString() && c.child("uid").getValue(String::class.java) == uid) sisa[kunci] = null
                }
                if (sisa.isNotEmpty()) {
                    base.updateChildren(sisa).await()
                    for (k in sisa.keys) Rtdb.ref("micPoints/$roomId/$k").removeValue()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val m = (e.message ?: "").lowercase()
            if (m.contains("overridden") || m.contains("subsequent set")) {
                "Kursi sedang dipakai orang lain, coba lagi"
            } else {
                e.message ?: "Gagal naik kursi"
            }
        }
    }

    suspend fun leaveSeat(roomId: String, index: Int) = kunciKursi.withLock {
        try {
            Rtdb.ref("seats/$roomId/$index").removeValue().await()
            Rtdb.ref("micPoints/$roomId/$index").removeValue()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
        // Penegasan lewat server: dulu tombol Turun Mic kadang tidak berefek
        // karena aturan tulis dari HP menolak penghapusan kursi.
        aksiSendiri(roomId, "turun")
        Unit
    }

    /** Turunkan user lain dari kursi mic (owner / admin room). null = sukses. */
    suspend fun removeFromSeat(roomId: String, index: Int): String? = try {
        Rtdb.ref("seats/$roomId/$index").removeValue().await()
        Rtdb.ref("micPoints/$roomId/$index").removeValue()
        null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        if (aksiKelolaRoom(roomId, "kursi", org.json.JSONObject().put("index", index)) == null) null
        else (e.message ?: "Gagal menurunkan dari mic")
    }

    suspend fun setSeatMuted(roomId: String, index: Int, muted: Boolean) {
        try {
            Rtdb.tx(Rtdb.ref("seats/$roomId/$index")) { d ->
                if (d.child("uid").value == null) {
                    "Kursi kosong"
                } else {
                    d.child("muted").value = muted
                    null
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    suspend fun setMicCount(roomId: String, n: Int): String? {
        return try {
            val ref = roomRef(roomId)
            try { Rtdb.ref("roomsPub/$roomId/micCount").setValue(n.toLong()) } catch (e: Exception) { }
            ref.update("micCount", n).await()
            val seatsRef = Rtdb.ref("seats/$roomId")
            val upd = HashMap<String, Any?>()
            for (c in seatsRef.get().await().children) {
                if ((c.key?.toIntOrNull() ?: 0) >= n) upd[c.key!!] = null
            }
            if (upd.isNotEmpty()) seatsRef.updateChildren(upd).await()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            aksiKelolaRoom(roomId, "simpan", org.json.JSONObject().put("micCount", n)) ?: return null
            e.message ?: "Gagal mengubah mic"
        }
    }

    /** Jadikan / cabut admin room. Hanya pemilik room yang boleh memanggil. */
    suspend fun setRoomAdmin(roomId: String, uid: String, jadi: Boolean): String? {
        val lewatServer = aksiKelolaRoom(
            roomId,
            "admin",
            org.json.JSONObject().put("uid", uid).put("jadi", jadi),
        )
        if (lewatServer == null) return null
        // Cadangan: tulis langsung dari HP (berhasil kalau kita pemilik room).
        return try {
            roomRef(roomId).update(
                "admins",
                if (jadi) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid),
            ).await()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lewatServer
        }
    }

    suspend fun updateSettings(roomId: String, name: String, photoB64: String?, bgB64: String?, announcement: String): String? {
        return try {
            // Semua langkah jalan paralel dan masing-masing dibatasi waktu,
            // supaya koneksi lambat tidak membuat tombol Konfirmasi menggantung.
            kotlinx.coroutines.coroutineScope {
                // Teks ringan ke daftar room. Gambar TIDAK ikut ke roomsPub supaya
                // semua HP tidak mengunduh gambar setiap kali daftar berubah.
                val teks = async {
                    try {
                        val rm = hashMapOf<String, Any?>("name" to name, "announcement" to announcement)
                        kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                            Rtdb.ref("roomsPub/$roomId").updateChildren(rm).await(); true
                        } == true
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) { false }
                }

                // Gambar disimpan di node sendiri (roomsBg/{roomId}) dan hanya
                // dibaca sekali saat room dibuka, jadi kuota tetap hemat.
                val gambar = async {
                    if (photoB64 == null && bgB64 == null) return@async null
                    try {
                        val isi = hashMapOf<String, Any?>("at" to System.currentTimeMillis())
                        if (photoB64 != null) isi["photo"] = photoB64
                        if (bgB64 != null) isi["bg"] = bgB64
                        val ok = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                            Rtdb.ref("roomsBg/$roomId").updateChildren(isi).await(); true
                        }
                        if (ok == true) null else "koneksi lambat"
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.message ?: "gagal simpan gambar"
                    }
                }

                // Cermin Firestore (cadangan, tidak menahan hasil).
                val cermin = async {
                    try {
                        val m = hashMapOf<String, Any?>("name" to name, "announcement" to announcement)
                        if (photoB64 != null) m["photoB64"] = photoB64
                        if (bgB64 != null) m["backgroundB64"] = bgB64
                        kotlinx.coroutines.withTimeoutOrNull(10_000L) { roomRef(roomId).update(m).await() }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) { }
                }

                val rtdbOk = teks.await()
                val gambarErr = gambar.await()
                cermin.await()

                // Layar langsung memakai gambar baru tanpa mengunduh ulang.
                RoomImg.simpan(roomId, photoB64, bgB64)
                val galat = when {
                    gambarErr != null ->
                        "Gambar gagal disimpan (" + gambarErr + "). Coba lagi, atau publikasikan rules db-rules.json."
                    !rtdbOk -> "Nama/pengumuman gagal disimpan (koneksi lambat atau ditolak rules)"
                    else -> null
                }
                if (galat != null && gambarErr == null) {
                    // Admin room tidak lolos aturan Firebase, jadi dicoba lewat server.
                    aksiKelolaRoom(
                        roomId,
                        "simpan",
                        org.json.JSONObject().put("name", name).put("announcement", announcement),
                    )
                } else {
                    galat
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Gagal menyimpan"
        }
    }

    /** OWNER mengundang user yang ada di room naik ke kursi mic (otomatis pindah dari kursi lama). */
    suspend fun inviteSeat(roomId: String, index: Int, uid: String, name: String, avatarB64: String?): String? {
        return try {
            if (Rtdb.ref("locks/$roomId/$index").get().await().exists()) return "Mic ini dikunci"
            // FIX Anti Go After (SVIP3): user yang mengaktifkan tidak bisa diundang ke mic.
            val pub = UserDirectory.findByUid(uid)
            if (pub != null && vipActive(pub.vip, pub.vipUntil) && pub.vip >= 3 && pub.svipOn("antiGoAfter")) {
                return "User ini mengaktifkan Anti Go After"
            }
            val base = Rtdb.ref("seats/$roomId")
            val upd = HashMap<String, Any?>()
            for (c in base.get().await().children) {
                if (c.key != index.toString() && c.child("uid").getValue(String::class.java) == uid) upd[c.key!!] = null
            }
            if (upd.isNotEmpty()) base.updateChildren(upd).await()
            val avatar = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                ProfileRepo.avatarKecil(avatarB64?.takeIf { it.isNotBlank() } ?: UserCache.peek(uid)?.avatarB64, 128)
            }
            Rtdb.ref("seats/$roomId/$index").setValue(
                hashMapOf<String, Any?>("uid" to uid, "name" to name, "avatarB64" to avatar, "muted" to false),
            ).await()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Gagal mengundang ke mic"
        }
    }

    /**
     * Kunci / buka kunci room.
     *
     * FIX "lock room tidak bisa": hash password dulu hanya ditulis ke Firestore,
     * padahal app membaca data room dari Realtime Database (roomsPub). Jadi
     * lockHash tidak pernah sampai dan room selalu dianggap publik.
     * Sekarang ditulis ke RTDB lebih dulu, Firestore hanya cadangan.
     */
    suspend fun setLock(roomId: String, password: String?): String? {
        val h = if (password == null) "" else sha256(password)
        return try {
            Rtdb.ref("roomsPub/" + roomId + "/lockHash").setValue(h).await()
            try {
                roomRef(roomId).update("lockHash", h).await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Firestore boleh gagal (aturan/kuota); kunci sudah tersimpan di RTDB.
            }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Admin room ditolak aturan RTDB: simpan lewat server.
            aksiKelolaRoom(roomId, "kunci", org.json.JSONObject().put("lockHash", h))
                ?: return null
            e.message ?: "Gagal mengubah kunci"
        }
    }
}

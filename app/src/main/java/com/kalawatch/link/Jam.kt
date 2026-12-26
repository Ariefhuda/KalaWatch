package com.kalawatch.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Tahap { MATI, MENYAMBUNG, AUTENTIKASI, SIAP, GAGAL }

data class KeadaanJam(
    val tahap: Tahap = Tahap.MATI,
    val pesan: String = "Belum tersambung",
    val jalur: String? = null,
    val baterai: Int? = null,
    val mengisi: Boolean = false,
    val firmware: String? = null,
    val model: String? = null,
    val serial: String? = null,
)

/** Pengelola koneksi ke Redmi Watch 3. Satu untuk seluruh aplikasi. */
@SuppressLint("MissingPermission")
object Jam : Jalur.Pendengar {
    private val _keadaan = MutableStateFlow(KeadaanJam())
    val keadaan: StateFlow<KeadaanJam> = _keadaan.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val utama = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var jalur: Jalur? = null
    private var sesi: Sesi? = null
    private var cobaKlasikSetelahBle = false
    private var aktif = false
    private var percobaan = 0
    // Mode otomatis: bergantian BLE dan klasik sampai salah satu berhasil, lalu bertahan di yang berhasil.
    private var otomatisKlasik = false
    private var pernahBerhasil = false
    private var dering: android.media.Ringtone? = null
    private val jam = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    internal val konteks: Context get() = app
    val siap get() = _keadaan.value.tahap == Tahap.SIAP

    fun init(ctx: Context) { app = ctx.applicationContext; com.kalawatch.sehat.Sinkron.init(app) }

    override fun log(pesan: String) {
        val baris = "${synchronized(jam) { jam.format(Date()) }}  $pesan"
        android.util.Log.i("KalaWatch", pesan)
        _log.update { (it + baris).takeLast(400) }
    }

    fun perangkatTerpasang(): List<BluetoothDevice> {
        val bm = app.getSystemService(BluetoothManager::class.java) ?: return emptyList()
        return runCatching { bm.adapter?.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
            .sortedByDescending { (it.name ?: "").startsWith("Redmi Watch") }
    }

    /** Mulai menyambung memakai alamat dan kunci yang tersimpan. */
    fun sambung(ulang: Boolean = false) {
        val set = Setelan(app)
        val kunci = Sesi.parseKunci(set.kunci)
        val alamat = set.alamat
        if (kunci == null || alamat.isBlank()) {
            ubah(Tahap.GAGAL, "Pilih jam dan isi kunci dulu")
            return
        }
        aktif = true
        if (!ulang) { percobaan = 0; if (!pernahBerhasil) otomatisKlasik = set.klasikBerhasil }
        val bm = app.getSystemService(BluetoothManager::class.java)
        val dev = runCatching { bm.adapter.getRemoteDevice(alamat) }.getOrNull()
        if (dev == null) { ubah(Tahap.GAGAL, "Alamat jam tidak valid"); return }
        when (set.mode) {
            Setelan.MODE_KLASIK -> mulai(dev, kunci, klasik = true, lanjutKlasik = false)
            Setelan.MODE_BLE -> mulai(dev, kunci, klasik = false, lanjutKlasik = false)
            else -> mulai(dev, kunci, klasik = otomatisKlasik, lanjutKlasik = !otomatisKlasik)
        }
    }

    fun putuskan() {
        aktif = false
        utama.removeCallbacksAndMessages(null)
        jalur?.tutup(); jalur = null; sesi = null
        ubah(Tahap.MATI, "Diputuskan")
    }

    private fun mulai(dev: BluetoothDevice, kunci: ByteArray, klasik: Boolean, lanjutKlasik: Boolean) {
        jalur?.tutup()
        sesi = null
        cobaKlasikSetelahBle = lanjutKlasik
        val baru: Jalur = if (klasik) JalurSpp(dev, { sesi }, this) else JalurBle(app, dev, { sesi }, this)
        jalur = baru
        _keadaan.update { it.copy(tahap = Tahap.MENYAMBUNG, pesan = "Menyambung lewat ${if (klasik) "Bluetooth klasik" else "BLE"}…", jalur = baru.nama) }
        baru.buka()
    }

    override fun siapAuth() {
        val k = Sesi.parseKunci(Setelan(app).kunci) ?: return
        val s = Sesi(k)
        sesi = s
        ubah(Tahap.AUTENTIKASI, "Masuk ke jam dengan kunci…")
        log("Kirim nonce")
        jalur?.kirim(Cmd.nonce(s.nonceHp), auth = true)
    }

    /** Jam meminta cuaca; diisi oleh LayananJam. */
    @Volatile var cuacaDiminta: (() -> Unit)? = null

    override fun dataAktivitas(potongan: ByteArray) = com.kalawatch.sehat.Sinkron.potongan(potongan)

    override fun terima(perintah: ByteArray) {
        val m = runCatching { Masuk(perintah) }.getOrElse { log("Pesan tak terbaca: ${perintah.hex(32)}"); return }
        if (jejakUji && (m.type in intArrayOf(4, 17) || m.type > 18 || m.type == 8 && m.subtype > 4)) log("UJI terima ${perintah.hex(60)}")
        when (m.type) {
            Cmd.AUTH -> tanganiAuth(m)
            Cmd.SYSTEM -> tanganiSistem(m)
            Cmd.NOTIF -> tanganiNotif(m, perintah)
            Cmd.WF -> tanganiWatchface(m, perintah)
            com.kalawatch.sehat.Sinkron.SEHAT -> com.kalawatch.sehat.Sinkron.terima(m.subtype, PbR(perintah).msg(10))
            Alarm.TYPE -> Alarm.terima(m.subtype, m.status, PbR(perintah).msg(19))
            Musik.TYPE -> Musik.terima(m.subtype, PbR(perintah).msg(20))
            Cmd.CUACA -> if (m.subtype == 3 || m.subtype == 0) cuacaDiminta?.invoke()
            Cmd.UNGGAH -> { log("Unggah ${m.subtype}: ${perintah.hex(40)}"); tanganiUnggah(m) }
            else -> log("Pesan type ${m.type}/${m.subtype} (${perintah.size} byte)")
        }
    }

    private fun tanganiAuth(m: Masuk) {
        val s = sesi ?: return
        when (m.subtype) {
            Cmd.AUTH_NONCE -> {
                val nj = m.nonceJam; val hj = m.hmacJam
                if (nj == null || hj == null) { gagalKunci("Jam tidak mengirim nonce (status ${m.status})"); return }
                if (!s.turunkanKunci(nj, hj)) { gagalKunci("Kunci jam salah. Ambil ulang kuncinya."); return }
                val region = Locale.getDefault().language.take(2).uppercase(Locale.ROOT).ifBlank { "ID" }
                val info = s.enkripsi(Cmd.infoHp(Build.VERSION.SDK_INT, Build.MODEL, region), 0)
                log("Kunci cocok, kirim konfirmasi")
                jalur?.kirim(Cmd.konfirmasi(s.konfirmasiNonce(nj), info), auth = true)
            }
            Cmd.AUTH_KONFIRM -> {
                s.terenkripsi = true
                pernahBerhasil = true
                Setelan(app).klasikBerhasil = jalur is JalurSpp
                jalur?.authSelesai()
                percobaan = 0
                ubah(Tahap.SIAP, "Tersambung")
                log("Autentikasi berhasil")
                kirim(Cmd.aturJam(format24 = DateFormat.is24HourFormat(app)))
                kirim(Cmd.polos(Cmd.SYSTEM, Cmd.SYS_INFO))
                kirim(Cmd.polos(Cmd.SYSTEM, Cmd.SYS_BATERAI))
                jadwalBaterai()
                mintaDaftarWatchface()
                Alarm.muat()
                com.kalawatch.sehat.Pemantauan.muat()
                com.kalawatch.sehat.Sinkron.jamSiap()
            }
            else -> log("Auth ${m.subtype}, status ${m.status}")
        }
    }

    private fun gagalKunci(pesan: String) {
        log(pesan)
        aktif = false
        jalur?.tutup(); jalur = null
        ubah(Tahap.GAGAL, pesan)
    }

    private fun tanganiSistem(m: Masuk) {
        m.levelBaterai?.let { lv -> _keadaan.update { it.copy(baterai = lv, mengisi = m.statusBaterai == 1) }; log("Baterai $lv%") }
        if (m.firmware != null || m.model != null) {
            _keadaan.update { it.copy(firmware = m.firmware ?: it.firmware, model = m.model ?: it.model, serial = m.serial ?: it.serial) }
            log("Info: ${m.model} firmware ${m.firmware}")
        }
        if (m.subtype == Cmd.SYS_CARI_HP) {
            if (m.cari == 0) deringkan() else hentikanDering()
        }
    }

    private val tugasBaterai: Runnable = Runnable { if (siap) { kirim(Cmd.polos(Cmd.SYSTEM, Cmd.SYS_BATERAI)); jadwalBaterai() } }

    private fun jadwalBaterai() {
        utama.removeCallbacks(tugasBaterai)
        utama.postDelayed(tugasBaterai, 15 * 60_000L)
    }

    // ---------------- watchface ----------------
    private val _watchface = MutableStateFlow<List<WfInfo>>(emptyList())
    val watchface: StateFlow<List<WfInfo>> = _watchface.asStateFlow()
    private var wfMenunggu: Pair<String, ByteArray>? = null
    private var wfSelesai: ((Boolean) -> Unit)? = null

    fun mintaDaftarWatchface() = kirim(Cmd.watchfaceDaftar())
    fun pakaiWatchface(id: String) { kirim(Cmd.watchfacePakai(id)); utama.postDelayed({ mintaDaftarWatchface() }, 800) }
    /** Menunggu jawaban jam untuk satu perintah watchface (pakai atau hapus). */
    @Volatile private var kabarWf: Pair<Int, () -> Unit>? = null

    /** Jalankan [lanjut] setelah jam menjawab perintah [subtype], atau setelah [batas] ms kalau jam diam. */
    fun setelahWatchface(subtype: Int, batas: Long = 1_200, lanjut: () -> Unit) {
        var sudah = false
        val sekali = { if (!sudah) { sudah = true; lanjut() } }
        val k = subtype to sekali
        kabarWf = k
        utama.postDelayed({ if (kabarWf === k) kabarWf = null; sekali() }, batas)
    }

    /** Bertambah tiap jam mengirim daftar watchface, untuk membedakan daftar baru dari yang basi. */
    @Volatile var daftarKe = 0; private set

    /** Hapus satu per satu dan tunggu sampai daftar dari jam membuktikan semuanya hilang. false = jam masih memegangnya. */
    suspend fun hapusSampaiHilang(id: Collection<String>): Boolean {
        repeat(18) { ke ->
            if (!siap) return false
            // Jam bisa menjawab "terhapus" padahal belum, jadi perintahnya diulang sesekali.
            if (ke % 4 == 0) (if (ke == 0) id else id.filter { x -> watchface.value.any { it.id == x } }).forEach { kirim(Cmd.watchfaceHapus(it)) }
            kotlinx.coroutines.delay(150)
            val n = daftarKe
            mintaDaftarWatchface()
            kotlinx.coroutines.withTimeoutOrNull(800) { while (daftarKe == n) kotlinx.coroutines.delay(20) }
            if (daftarKe != n && watchface.value.none { it.id in id }) return true
            // Biasanya langsung hilang. Kalau tidak, layar jam sedang tertutup notifikasi; tunggu tanpa membanjiri Bluetooth.
            kotlinx.coroutines.delay(if (ke < 4) 150 else 800)
        }
        return false
    }

    fun hapusWatchface(id: String) { kirim(Cmd.watchfaceHapus(id)); utama.postDelayed({ mintaDaftarWatchface() }, 800) }

    /** Pasang file watchface. File diperiksa dulu; yang tidak valid ditolak tanpa menyentuh jam. */
    fun pasangWatchface(data: ByteArray, selesai: (Boolean) -> Unit = {}): String? {
        val (id, nama) = FileWatchface.periksa(data) ?: return "File ini bukan watchface Xiaomi yang valid"
        if (!siap) return "Jam belum tersambung"
        if (wfMenunggu != null) return "Masih memasang watchface lain"
        log("Pasang watchface $id \"$nama\" (${data.size} byte)")
        wfMenunggu = id to data
        wfSelesai = selesai
        tolakPasang = 0
        batasiPasang(30_000)
        kirim(Cmd.watchfacePasang(id, data.size))
        return null
    }

    /** Status penolakan pemasangan terakhir; 0 = tidak ditolak (termasuk kalau sambungan putus). */
    const val PASANG_DIAM = -1
    @Volatile var tolakPasang = 0; private set

    private val wfKedaluwarsa = Runnable {
        if (wfMenunggu != null) { log("Jam tidak mengabari pemasangan selesai"); tolakPasang = PASANG_DIAM; akhiriPasang(false) }
    }

    private fun batasiPasang(ms: Long) {
        utama.removeCallbacks(wfKedaluwarsa)
        utama.postDelayed(wfKedaluwarsa, ms)
    }

    private fun akhiriPasang(ok: Boolean) {
        utama.removeCallbacks(wfKedaluwarsa)
        val k = wfSelesai
        wfMenunggu = null; wfSelesai = null
        k?.invoke(ok)
    }

    private fun tanganiWatchface(m: Masuk, raw: ByteArray) {
        when (m.subtype) {
            Cmd.WF_DAFTAR -> {
                _watchface.value = m.wfDaftar
                daftarKe++
                WatchfaceNav.daftarDiterima()
                log("Watchface di jam: ${m.wfDaftar.joinToString { (if (it.aktif) "*" else "") + it.nama.ifBlank { it.id } }}")
            }
            Cmd.WF_PASANG -> {
                val tunggu = wfMenunggu ?: return
                if ((m.wfStatusPasang ?: 0) != 0) {
                    tolakPasang = m.wfStatusPasang ?: 0
                    log("Jam menolak watchface (status ${m.wfStatusPasang}; 2 = sudah terpasang)")
                    utama.post { akhiriPasang(false) }
                    return
                }
                log("Jam siap menerima watchface, mengunggah…")
                batasiPasang(180_000)
                unggah(Cmd.TIPE_WATCHFACE, tunggu.second) { ok ->
                    if (ok) {
                        // Data baru masuk antrean Bluetooth; jam masih menerima dan memasangnya.
                        // Mengaktifkan sebelum WF_TERPASANG membuat gambarnya tidak tampil.
                        log("Watchface terkirim, menunggu jam selesai memasang")
                        batasiPasang(90_000)
                    } else { log("Unggah watchface gagal"); akhiriPasang(false) }
                }
            }
            Cmd.WF_TERPASANG -> {
                log("Jam selesai memasang: ${raw.hex()}")
                val id = wfMenunggu?.first ?: return
                utama.postDelayed({
                    setelahWatchface(Cmd.WF_PAKAI) { akhiriPasang(true) }
                    pakaiWatchface(id)
                }, 400)
            }
            else -> {
                if (com.kalawatch.BuildConfig.DEBUG) log("Watchface ${m.subtype}: ${raw.hex()}")
                val k = kabarWf ?: return
                if (k.first == m.subtype) { kabarWf = null; utama.post(k.second) }
            }
        }
    }

    // ---------------- ikon notifikasi & unggah gambar ----------------
    /** Penyedia ikon khusus per paket (misalnya peta mini navigasi). Ukuran piksel -> gambar. */
    val penyediaIkon = java.util.concurrent.ConcurrentHashMap<String, (Int) -> android.graphics.Bitmap>()
    private val paketTerakhir = ArrayDeque<String>()
    @Volatile private var paketIkon: String? = null

    fun ingatPaket(paket: String) = synchronized(paketTerakhir) {
        paketTerakhir.remove(paket); paketTerakhir.addFirst(paket)
        while (paketTerakhir.size > 40) paketTerakhir.removeLast()
    }

    private fun tanganiNotif(m: Masuk, raw: ByteArray) {
        when (m.subtype) {
            Cmd.NOTIF_IKON_TANYA -> {
                val tanya = m.ikonPaket ?: return
                // Jam kadang memotong nama paket; cocokkan dengan paket yang baru dikirim.
                val penuh = if (penyediaIkon.containsKey(tanya) || adaIkonAplikasi(tanya)) tanya
                else synchronized(paketTerakhir) { paketTerakhir.firstOrNull { it.startsWith(tanya) } }
                if (penuh == null) { log("Ikon untuk $tanya tidak ada"); return }
                paketIkon = penuh
                log("Jam tanya ikon $penuh, jawab ya")
                kirim(Cmd.balasIkon(tanya))
            }
            Cmd.NOTIF_IKON_MINTA -> {
                log("Jam minta gambar ikon: status ${m.ikonStatus}, format ${m.ikonFormat}, ukuran ${m.ikonUkuran}")
                val paket = paketIkon ?: return
                if (m.ikonStatus != null && m.ikonStatus != 0) return
                val ukuran = m.ikonUkuran ?: return
                val format = m.ikonFormat ?: Gambar.RGB565_LE
                val bmp = penyediaIkon[paket]?.invoke(ukuran) ?: ikonAplikasi(paket, ukuran) ?: return
                val data = Gambar.keFormat(bmp, format)
                if (data == null) { log("Format ikon $format belum didukung"); return }
                log("Kirim ikon ${ukuran}px format $format (${data.size} byte)")
                unggah(Cmd.TIPE_IKON, data)
            }
            else -> log("Notifikasi ${m.subtype}: ${raw.hex(40)}")
        }
    }

    private fun adaIkonAplikasi(paket: String) = runCatching { app.packageManager.getApplicationInfo(paket, 0); true }.getOrDefault(false)

    private fun ikonAplikasi(paket: String, ukuran: Int): android.graphics.Bitmap? = runCatching {
        Gambar.dariDrawable(app.packageManager.getApplicationIcon(paket), ukuran)
    }.getOrNull()

    private var unggahTipe = 0
    private var unggahData: ByteArray? = null
    private var unggahKabar: ((Boolean) -> Unit)? = null
    private val antreanUnggah = ArrayDeque<Triple<Int, ByteArray, ((Boolean) -> Unit)?>>()

    /** Unggah data ke jam: minta izin dulu (22/0), lalu kirim potongan lewat kanal data. */
    fun unggah(tipe: Int, data: ByteArray, kabar: ((Boolean) -> Unit)? = null) = synchronized(antreanUnggah) {
        if (unggahData != null) { antreanUnggah.addLast(Triple(tipe, data, kabar)); return@synchronized }
        unggahTipe = tipe; unggahData = data; unggahKabar = kabar
        kirim(Cmd.mintaUnggah(tipe, md5(data), data.size))
    }

    private fun tanganiUnggah(m: Masuk) {
        val data: ByteArray
        val tipe: Int
        synchronized(antreanUnggah) { data = unggahData ?: return; tipe = unggahTipe }
        if (m.unggahErr != 0) {
            log("Jam menolak unggahan (kode ${m.unggahErr})")
            selesaiUnggah(false); return
        }
        val potong = m.unggahPotong ?: 2048
        val dari = m.unggahLanjut.coerceIn(0, data.size)
        val sisa = data.copyOfRange(dari, data.size)
        val kepala = ByteBuffer.allocate(2 + 16 + 4 + sisa.size).order(ByteOrder.LITTLE_ENDIAN)
            .put(0).put(tipe.toByte()).put(md5(data)).putInt(data.size).put(sisa).array()
        val crc = java.util.zip.CRC32().apply { update(kepala) }.value.toInt()
        val muatan = ByteBuffer.allocate(kepala.size + 4).order(ByteOrder.LITTLE_ENDIAN).put(kepala).putInt(crc).array()
        val ukuranBagian = potong - 4
        val total = (muatan.size + ukuranBagian - 1) / ukuranBagian
        log("Unggah ${data.size} byte dalam $total bagian")
        for (i in 0 until total) {
            val a = i * ukuranBagian; val b = minOf(a + ukuranBagian, muatan.size)
            val bagian = ByteBuffer.allocate(4 + b - a).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(total.toShort()).putShort((i + 1).toShort()).put(muatan, a, b - a).array()
            if (jalur?.kirimData(bagian) != true) { log("Jalur ini belum bisa unggah"); selesaiUnggah(false); return }
        }
        selesaiUnggah(true)
    }

    private fun selesaiUnggah(ok: Boolean) {
        val kabar: ((Boolean) -> Unit)?
        val berikut = synchronized(antreanUnggah) {
            kabar = unggahKabar
            unggahData = null; unggahKabar = null
            antreanUnggah.removeFirstOrNull()
        }
        kabar?.let { k -> utama.post { k(ok) } }
        berikut?.let { utama.postDelayed({ unggah(it.first, it.second, it.third) }, 300) }
    }

    private fun md5(b: ByteArray) = java.security.MessageDigest.getInstance("MD5").digest(b)

    override fun putus(alasan: String, cobaJalurLain: Boolean) {
        utama.post {
            log(alasan)
            com.kalawatch.sehat.Sinkron.jamPutus()
            if (wfMenunggu != null) akhiriPasang(false)
            val dev = jalur
            if (cobaJalurLain && cobaKlasikSetelahBle && aktif) {
                log("Pindah ke Bluetooth klasik")
                val set = Setelan(app)
                val bm = app.getSystemService(BluetoothManager::class.java)
                val d = runCatching { bm.adapter.getRemoteDevice(set.alamat) }.getOrNull()
                val k = Sesi.parseKunci(set.kunci)
                if (d != null && k != null) { mulai(d, k, klasik = true, lanjutKlasik = false); return@post }
            }
            dev?.tutup(); jalur = null; sesi = null
            if (!aktif) return@post
            // Kalau dulu berhasil lewat klasik, coba BLE hanya sesekali: tiap percobaan BLE yang gagal makan 30 detik.
            if (!pernahBerhasil) otomatisKlasik = if (Setelan(app).klasikBerhasil) percobaan % 5 != 3 else !otomatisKlasik
            ubah(Tahap.MENYAMBUNG, if (percobaan == 0) "Jam terputus, menyambung lagi…" else "Jam tidak terjangkau. Dekatkan ke HP; aplikasi terus mencoba.")
            val jeda = minOf(60_000L, 5_000L * (1 shl minOf(percobaan, 4)))
            percobaan++
            utama.postDelayed({ if (aktif) sambung(ulang = true) }, if (!pernahBerhasil && percobaan <= 2) 1_500L else jeda)
        }
    }

    private fun ubah(t: Tahap, pesan: String) = _keadaan.update {
        if (t == Tahap.MATI || t == Tahap.GAGAL) it.copy(tahap = t, pesan = pesan) else it.copy(tahap = t, pesan = pesan, jalur = jalur?.nama)
    }

    // ---------------- perintah dari aplikasi ----------------
    /** Catat pesan alarm dan sensor mentah; hanya dinyalakan UjiJam di versi debug. */
    @Volatile internal var jejakUji = false

    fun kirim(perintah: ByteArray): Boolean {
        if (jejakUji) log("UJI kirim ${perintah.hex(60)}")
        if (!siap) return false
        jalur?.kirim(perintah, auth = false)
        return true
    }

    fun getarkan(mulai: Boolean = true) = kirim(Cmd.cariJam(mulai))
    fun sinkronWaktu() = kirim(Cmd.aturJam(format24 = DateFormat.is24HourFormat(app)))
    fun mintaBaterai() = kirim(Cmd.polos(Cmd.SYSTEM, Cmd.SYS_BATERAI))

    private var idNotif = 1
    fun notifikasi(paket: String, namaApp: String, judul: String, isi: String, id: Int = idNotif++): Boolean {
        ingatPaket(paket)
        log("Kirim notifikasi dari $paket") // isi sengaja tidak dicatat
        return kirim(Cmd.notifikasi(id, paket, namaApp, judul, isi.ifBlank { " " }))
    }

    fun hapusNotifikasi(id: Int, paket: String) = kirim(Cmd.hapusNotifikasi(id, paket))

    private fun deringkan() {
        log("Jam mencari HP")
        hentikanDering()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        dering = RingtoneManager.getRingtone(app, uri)?.also { r ->
            if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
            r.play()
        }
        utama.postDelayed({ hentikanDering() }, 30_000)
    }

    fun hentikanDering() {
        dering?.stop(); dering = null
    }
}

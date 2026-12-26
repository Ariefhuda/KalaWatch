package com.kalawatch.link

import android.content.Context
import com.kalawatch.nav.PetaJam
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Watchface peta selama navigasi.
 * - Watchface lama dicatat lalu dikembalikan saat navigasi selesai.
 * - Empat ID dipakai bergiliran: yang baru dipasang dan diaktifkan dulu, baru yang lama dihapus,
 *   jadi jam tidak pernah tanpa watchface. Dua tidak cukup: jam menjawab "terhapus" padahal kadang
 *   masih memegang filenya belasan detik, dan ID yang masih ada ditolak saat dipasang lagi.
 * - Hanya satu pemasangan berjalan pada satu waktu, dengan jeda yang mengikuti kecepatan ([jeda]).
 */
object WatchfaceNav {
    private val ID = arrayOf("167210065", "167210066", "167210067", "167210068")
    private const val JEDA_HAPUS = 300L
    /** Makin cepat bergerak makin sering diganti; berjalan kaki 3 detik sekali sudah cukup. */
    internal fun jeda(kecepatan: Double): Long = if (kecepatan > 5) 2_000L else 3_000L

    /** Rata-rata lama dari mulai menggambar sampai petanya tampil di jam, dari pengiriman sebelumnya. */
    private var lamaTampil = 2_200.0
    private fun detikSampaiTampil(isi: PetaJam.Isi): Double {
        val umur = if (isi.waktu > 0) (android.os.SystemClock.elapsedRealtime() - isi.waktu).coerceIn(0, 20_000) else 0
        return (umur + lamaTampil).coerceAtMost(8_000.0) / 1000
    }
    private val lingkup = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** true selama peta Kala sedang tampil di jam. */
    val tampil = kotlinx.coroutines.flow.MutableStateFlow(false)
    @Volatile private var sibuk = false
    private var terakhir = 0L
    // Disimpan di HP: kalau aplikasi mati di tengah jalan, watchface asli tetap bisa dikembalikan.
    private val sp get() = Jam.konteks.getSharedPreferences("wf_nav", Context.MODE_PRIVATE)
    private var aktifKala: String?
        get() = sp.getString("kala", null)
        set(v) = sp.edit().putString("kala", v).apply()
    private var watchfaceAsli: String?
        get() = sp.getString("asli", null)
        set(v) = sp.edit().putString("asli", v).apply()

    /** Dipanggil tiap jam mengirim daftar: bereskan sisa navigasi yang terputus. */
    fun daftarDiterima() {
        if (sibuk || tes || com.kalawatch.nav.PetaBebas.aktif || beres?.isActive == true || com.kalawatch.nav.Rekam.aktif || com.kalawatch.nav.NavRepository.sesi.value != null) return
        if (Jam.watchface.value.none { milikKala(it.id) }) { watchfaceAsli = null; aktifKala = null; return }
        // Paling sering sekali per menit, supaya tidak berputar kalau jam menolak menghapus.
        val kini = System.currentTimeMillis()
        if (kini - beresTerakhir < 60_000) return
        beresTerakhir = kini
        Jam.log("Sisa peta dari navigasi sebelumnya dibereskan")
        selesai()
    }
    private var beresTerakhir = 0L
    /** Penghapusan peta lama yang sedang berjalan. Peta berikutnya menunggu ini tuntas. */
    private var beres: Job? = null
    private var bersih = true

    private fun bereskan(id: Collection<String>, jeda: Long) {
        if (id.isEmpty()) return
        val sebelum = beres
        beres = lingkup.launch {
            sebelum?.join()
            delay(jeda)
            bersih = Jam.hapusSampaiHilang(id)
            if (!bersih) Jam.log("Peta lama belum mau dihapus jam")
        }
    }
    /** Nomor yang pasti ada di jam menurut jawaban pemasangan terakhir. */
    private var terpasang: String? = null
    /** Navigasi berakhir saat peta masih dikirim: pengembalian menunggu pengiriman itu tuntas. */
    private var selesaiTertunda = false
    private var terkirim: PetaJam.Isi? = null
    /** true = peta sedang dites dari layar Jam, jadi jangan dibereskan otomatis. */
    @Volatile var tes = false
    private var tertunda: PetaJam.Isi? = null
    private val cetakan = HashMap<String, ByteArray>()
    /** Kalau jam menolak cetakan beranimasi, sisa sesi ini memakai cetakan diam. */
    private var tanpaAnimasi = false
    /** Tingkat kerincian peta ([PetaJam.RINCI_TERAKHIR] = paling sederhana) dan berapa kali berturut-turut sudah pas. */
    private var rinci = 0
    private var pas = 0

    /**
     * Nomor untuk peta berikutnya. Jam menolak nomor yang sedang aktif dan tidak mau menghapusnya,
     * jadi dilihat dari daftar jam, bukan dari hitungan di aplikasi (yang hilang saat aplikasi mulai ulang).
     */
    internal fun pilihId(daftar: List<WfInfo>, terpasang: String? = null): String {
        val aktif = terpasang ?: daftar.firstOrNull { it.aktif && it.id in ID }?.id
        val mulai = ID.indexOf(aktif)
        val giliran = (1..ID.size).map { ID[(mulai + it).mod(ID.size)] }.filter { it != aktif }
        return giliran.firstOrNull { id -> daftar.none { it.id == id } } ?: giliran.first()
    }

    fun milikKala(id: String) = id in ID
    /** Termasuk tampilan uji (1672100xx), yang tidak boleh dianggap tampilan asli pengguna. */
    private fun buatanKala(id: String) = id.startsWith("1672100")

    /** Kirim peta baru. [paksa] mengabaikan jeda (misalnya saat navigasi dimulai). */
    fun perbarui(ctx: Context, isi: PetaJam.Isi, paksa: Boolean = false) {
        if (!Jam.siap) return
        selesaiTertunda = false
        val sekarang = System.currentTimeMillis()
        // Diam di tempat: petanya sama saja, jadi hemat baterai dan memori jam. Tetap disegarkan tiap menit.
        // Baru saja berhenti: kirim sekali lagi supaya panahnya tidak terus meluncur.
        val diam = terkirim?.let { com.kalawatch.geo.jarak(it.posisi, isi.posisi) < (if (isi.bergerak) 3 else 8) && (isi.bergerak || !it.bergerak) && it.rute.size == isi.rute.size && com.kalawatch.nav.bedaArah(it.arah, isi.arah) < 25 } == true
        if (!sibuk && !paksa && diam && sekarang - terakhir < 60_000) return
        if (sibuk || (!paksa && sekarang - terakhir < jeda(isi.kecepatan))) { tertunda = isi; return }
        sibuk = true
        terakhir = sekarang
        terkirim = isi
        tertunda = null
        if (watchfaceAsli == null) {
            watchfaceAsli = Jam.watchface.value.firstOrNull { it.aktif && !buatanKala(it.id) }?.id
            Jam.log("Watchface asli dicatat: ${watchfaceAsli ?: "(belum diketahui)"}")
        }
        var mulai = sekarang
        lingkup.launch {
            try {
                val app = ctx.applicationContext
                var tampilan = PetaJam.majukan(isi, detikSampaiTampil(isi))
                var (bmp, luncur) = PetaJam.gambarHidup(app, tampilan, luncur = !tanpaAnimasi, rinci = rinci)
                val digambar = System.currentTimeMillis()
                // Jam hanya boleh memegang dua peta sekaligus: yang tampil dan yang sedang dikirim.
                beres?.join()
                val sisa = Jam.watchface.value.map { it.id }.filter { milikKala(it) && it != (terpasang ?: aktifKala) }
                if (sisa.isNotEmpty() || !bersih) { bereskan(sisa.ifEmpty { ID.filter { it != aktifKala } }, 0); beres?.join() }
                if (!bersih || !Jam.siap) { terkirim = null; sibuk = false; if (selesaiTertunda) selesai(); return@launch }
                if (System.currentTimeMillis() - digambar > 1_000) {
                    // Lama menunggu: gambar tadi sudah basi, pakai posisi terbaru.
                    val baru = tertunda ?: isi
                    tertunda = null; terkirim = baru
                    mulai = System.currentTimeMillis(); terakhir = mulai
                    tampilan = PetaJam.majukan(baru, detikSampaiTampil(baru))
                    val ulang = PetaJam.gambarHidup(app, tampilan, luncur = !tanpaAnimasi, rinci = rinci)
                    bmp = ulang.first; luncur = ulang.second
                }
                val idBaru = pilihId(Jam.watchface.value, terpasang ?: aktifKala)
                val nama = if (tanpaAnimasi) "kala_peta" else "kala_luncur"
                val c = cetakan.getOrPut(nama) { app.assets.open("watchface/$nama.face").use { it.readBytes() } }
                var data: ByteArray? = null
                while (data == null) {
                    data = withContext(Dispatchers.Default) {
                        val px = IntArray(PetaJam.W * PetaJam.H)
                        bmp.getPixels(px, 0, PetaJam.W, 0, 0, PetaJam.W, PetaJam.H)
                        // Hanya garis sangat tipis yang boleh digabung; lebih dari itu petanya jadi coretan.
                        try { WatchfacePeta.buat(c, px, idBaru, luncur, if (rinci < PetaJam.RINCI_TERAKHIR) 3 else 16) }
                        catch (e: WatchfacePeta.TerlaluRumit) {
                            if (rinci >= PetaJam.RINCI_TERAKHIR) throw e
                            Jam.log("Peta kerincian $rinci kebesaran ${(e.kali * 100).toInt()}%")
                            // Jauh kebesaran: lompati satu tingkat supaya tidak lama mencoba.
                            if (e.kali > 1.5 && rinci < PetaJam.RINCI_TERAKHIR - 1) rinci++
                            null
                        }
                    }
                    if (data == null) {
                        rinci++; pas = 0
                        val ulang = PetaJam.gambarHidup(app, tampilan, luncur = !tanpaAnimasi, rinci = rinci)
                        bmp = ulang.first; luncur = ulang.second
                    }
                }
                // Sudah keluar dari daerah padat? Sesekali coba gambar lebih rinci lagi.
                if (rinci > 0 && ++pas >= 8) { rinci--; pas = 0 }
                if (com.kalawatch.BuildConfig.DEBUG) withContext(Dispatchers.IO) {
                    // Untuk memeriksa dari laptop apa yang sebenarnya diterima jam.
                    val d = app.getExternalFilesDir(null)
                    java.io.File(d, "terkirim.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    java.io.File(d, "terkirim.face").writeBytes(data!!)
                }
                val idLama = aktifKala
                val galat = Jam.pasangWatchface(data!!) { ok ->
                    if (ok) {
                        val lama = System.currentTimeMillis() - mulai
                        lamaTampil = lamaTampil * 0.7 + lama.coerceIn(500, 6_000) * 0.3
                        Jam.log("Peta di jam diganti dalam ${lama / 100 / 10.0} detik")
                        aktifKala = idBaru; terpasang = idBaru; tampil.value = true
                        bereskan(listOfNotNull(idLama).filter { it != idBaru }, JEDA_HAPUS)
                        bebas(app, tampil = true)
                    } else if (Jam.tolakPasang > 0 && terpasang != null) {
                        // Nomor itu masih ada di jam, atau tempatnya penuh: bersihkan, lalu lanjut dengan posisi terbaru.
                        bereskan(listOf(idBaru), 0)
                        bebas(app)
                    } else {
                        if (!tanpaAnimasi && Jam.tolakPasang == Jam.PASANG_DIAM) { tanpaAnimasi = true; Jam.log("Beralih ke watchface tanpa animasi") }
                        if (Jam.tolakPasang == 2) terpasang = idBaru
                        bebas(app)
                    }
                }
                if (galat != null) { Jam.log("Watchface peta: $galat"); sibuk = false; if (selesaiTertunda) selesai() }
            } catch (e: Exception) {
                Jam.log("Gagal membuat watchface peta: ${e.message}")
                sibuk = false
                if (selesaiTertunda) selesai()
            }
        }
    }

    private fun bebas(ctx: Context, tampil: Boolean = false) {
        // Belum tampil berarti belum ada pembanding: posisi yang sama harus dikirim lagi.
        if (!tampil) terkirim = null
        sibuk = false
        if (selesaiTertunda) selesai() else tertunda?.let { perbarui(ctx, it) }
    }

    /** Navigasi selesai: kembalikan watchface asli dan hapus watchface peta. */
    fun selesai() {
        tertunda = null; terkirim = null
        tes = false
        if (sibuk) { selesaiTertunda = true; return }
        selesaiTertunda = false
        // Jam sedang terputus: catatan dibiarkan, daftarDiterima() mengembalikannya saat tersambung lagi.
        if (!Jam.siap) return
        // Tanpa catatan, pakai watchface bukan Kala yang terakhir di daftar.
        val asli = watchfaceAsli ?: Jam.watchface.value.lastOrNull { !buatanKala(it.id) }?.id
        val kala = Jam.watchface.value.filter { milikKala(it.id) }.map { it.id }.ifEmpty { listOfNotNull(aktifKala) }
        // Catatan watchface asli baru dilupakan setelah daftar dari jam membuktikan petanya hilang (daftarDiterima).
        terpasang = null; tampil.value = false
        if (asli != null) {
            Jam.pakaiWatchface(asli)
            bereskan(kala, 1_500)
        }
    }
}

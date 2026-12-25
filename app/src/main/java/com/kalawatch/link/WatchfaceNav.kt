package com.kalawatch.link

import android.content.Context
import com.kalawatch.nav.PetaJam
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Watchface peta selama navigasi.
 * - Watchface lama dicatat lalu dikembalikan saat navigasi selesai.
 * - Dua ID dipakai bergantian: yang baru dipasang dan diaktifkan dulu, baru yang lama dihapus,
 *   jadi jam tidak pernah tanpa watchface.
 * - Paling sering sekali tiap [JEDA_MS], dan hanya satu pemasangan berjalan pada satu waktu.
 */
object WatchfaceNav {
    private val ID = arrayOf("167210065", "167210066")
    private const val JEDA_MS = 15_000L
    private val lingkup = CoroutineScope(SupervisorJob() + Dispatchers.Main)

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
        if (sibuk || com.kalawatch.nav.Rekam.aktif || com.kalawatch.nav.NavRepository.sesi.value != null) return
        val kala = Jam.watchface.value.filter { milikKala(it.id) }
        val sisa = kala.firstOrNull { !it.aktif }
        if (sisa != null) {
            // Sekali coba per menit, supaya tidak berputar kalau jam menolak menghapus.
            val kini = System.currentTimeMillis()
            if (kini - hapusTerakhir > 60_000) { hapusTerakhir = kini; Jam.hapusWatchface(sisa.id) }
        }
        else if (kala.isNotEmpty() && watchfaceAsli != null && !tes) { Jam.log("Navigasi sebelumnya terputus, watchface asli dikembalikan"); selesai() }
    }
    private var hapusTerakhir = 0L
    /** Navigasi berakhir saat peta masih dikirim: pengembalian menunggu pengiriman itu tuntas. */
    private var selesaiTertunda = false
    private var terkirim: com.kalawatch.geo.LatLon? = null
    /** true = peta sedang dites dari layar Jam, jadi jangan dibereskan otomatis. */
    @Volatile var tes = false
    private var tertunda: PetaJam.Isi? = null
    private val cetakan = HashMap<String, ByteArray>()
    /** Kalau jam menolak cetakan beranimasi, sisa sesi ini memakai cetakan diam. */
    private var tanpaAnimasi = false

    /**
     * Nomor untuk peta berikutnya. Jam menolak nomor yang sedang aktif dan tidak mau menghapusnya,
     * jadi dilihat dari daftar jam, bukan dari hitungan di aplikasi (yang hilang saat aplikasi mulai ulang).
     */
    internal fun pilihId(daftar: List<WfInfo>): String {
        val aktif = daftar.firstOrNull { it.aktif }?.id
        return ID.firstOrNull { id -> daftar.none { it.id == id } } ?: ID.first { it != aktif }
    }

    fun milikKala(id: String) = id in ID

    /** Kirim peta baru. [paksa] mengabaikan jeda (misalnya saat navigasi dimulai). */
    fun perbarui(ctx: Context, isi: PetaJam.Isi, paksa: Boolean = false) {
        if (!Jam.siap) return
        selesaiTertunda = false
        val sekarang = System.currentTimeMillis()
        // Diam di tempat: petanya sama saja, jadi hemat baterai dan memori jam. Tetap disegarkan tiap menit.
        val diam = terkirim?.let { com.kalawatch.geo.jarak(it, isi.posisi) < 8 } == true
        if (!sibuk && !paksa && diam && sekarang - terakhir < 60_000) return
        if (sibuk || (!paksa && sekarang - terakhir < JEDA_MS)) { tertunda = isi; return }
        sibuk = true
        terakhir = sekarang
        terkirim = isi.posisi
        tertunda = null
        if (watchfaceAsli == null) {
            watchfaceAsli = Jam.watchface.value.firstOrNull { it.aktif && !milikKala(it.id) }?.id
            Jam.log("Watchface asli dicatat: ${watchfaceAsli ?: "(belum diketahui)"}")
        }
        lingkup.launch {
            try {
                val idBaru = pilihId(Jam.watchface.value)
                val app = ctx.applicationContext
                val bmp = PetaJam.gambar(app, isi)
                val data = withContext(Dispatchers.Default) {
                    val nama = if (tanpaAnimasi) "kala_peta" else if (isi.jejak) "kala_lari" else "kala_nav"
                    val c = cetakan.getOrPut(nama) { app.assets.open("watchface/$nama.face").use { it.readBytes() } }
                    val px = IntArray(PetaJam.W * PetaJam.H)
                    bmp.getPixels(px, 0, PetaJam.W, 0, 0, PetaJam.W, PetaJam.H)
                    WatchfacePeta.buat(c, px, idBaru)
                }
                val idLama = aktifKala
                // ID yang sama tidak bisa dipasang ulang; pastikan slot ini kosong dulu.
                if (Jam.watchface.value.any { it.id == idBaru }) Jam.hapusWatchface(idBaru)
                val galat = Jam.pasangWatchface(data) { ok ->
                    if (ok) {
                        aktifKala = idBaru
                        if (idLama != null && idLama != idBaru) Jam.hapusWatchface(idLama)
                    }
                    else if (Jam.siap && !tanpaAnimasi && Jam.tolakPasang == 0) { tanpaAnimasi = true; Jam.log("Beralih ke watchface tanpa animasi") }
                    sibuk = false
                    if (selesaiTertunda) selesai() else tertunda?.let { perbarui(app, it) }
                }
                if (galat != null) { Jam.log("Watchface peta: $galat"); sibuk = false; if (selesaiTertunda) selesai() }
            } catch (e: Exception) {
                Jam.log("Gagal membuat watchface peta: ${e.message}")
                sibuk = false
                if (selesaiTertunda) selesai()
            }
        }
    }

    /** Navigasi selesai: kembalikan watchface asli dan hapus watchface peta. */
    fun selesai() {
        tertunda = null
        tes = false
        if (sibuk) { selesaiTertunda = true; return }
        selesaiTertunda = false
        // Jam sedang terputus: catatan dibiarkan, daftarDiterima() mengembalikannya saat tersambung lagi.
        if (!Jam.siap) return
        // Tanpa catatan, pakai watchface bukan Kala yang terakhir di daftar.
        val asli = watchfaceAsli ?: Jam.watchface.value.lastOrNull { !milikKala(it.id) }?.id
        val kala = Jam.watchface.value.filter { milikKala(it.id) }.map { it.id }.ifEmpty { listOfNotNull(aktifKala) }
        watchfaceAsli = null; aktifKala = null
        if (asli != null) Jam.pakaiWatchface(asli)
        if (asli != null) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ kala.forEach { Jam.hapusWatchface(it) } }, 1500)
    }
}

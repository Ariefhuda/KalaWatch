package com.kalawatch.sehat

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import com.kalawatch.link.Jam
import com.kalawatch.link.PbR
import com.kalawatch.link.PbW
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream

/**
 * Mengambil data kesehatan dari jam (port alur XiaomiActivityFileFetcher, Gadgetbridge, AGPL-3.0).
 * Sengaja tidak mengirim ACK: ACK membuat jam menghapus datanya. File lama yang sudah tersimpan dilewati.
 */
object Sinkron {
    const val SEHAT = 8
    private const val HARI_INI = 1
    private const val LAMPAU = 2
    private const val MINTA = 3
    private const val LANGSUNG_MULAI = 45
    private const val LANGSUNG_STOP = 46
    private const val LANGSUNG = 47
    private const val JEDA_OTOMATIS = 15 * 60_000L

    data class Status(val berjalan: Boolean = false, val sisa: Int = 0, val terakhir: Long = 0, val galat: String? = null)
    val status = MutableStateFlow(Status())

    /** Detak langsung dari sensor, null kalau tidak sedang dipantau. */
    val detakLangsung = MutableStateFlow<Int?>(null)
    val langkahLangsung = MutableStateFlow<Int?>(null)

    private val h by lazy { Handler(HandlerThread("sinkron").apply { start() }.looper) }
    private lateinit var app: Context
    private val antrean = ArrayDeque<IdFile>()
    private var diminta: IdFile? = null
    private var ulang = false
    private var menungguLampau = false
    private var penampung = ByteArrayOutputStream()
    private var bagianBerikut = 1
    private var baru = 0; private var gagal = 0

    fun init(ctx: Context) { app = ctx.applicationContext }

    private val macet = Runnable { bagianMacet() }
    private val otomatis = object : Runnable {
        override fun run() { if (Jam.siap) mulai(); h.postDelayed(this, JEDA_OTOMATIS) }
    }

    /** Dipanggil setelah jam siap. */
    fun jamSiap() { h.removeCallbacks(otomatis); h.postDelayed(otomatis, 2_500) }

    fun jamPutus() = h.post {
        h.removeCallbacks(otomatis); h.removeCallbacks(macet)
        antrean.clear(); diminta = null; menungguLampau = false
        detakLangsung.value = null; langkahLangsung.value = null
        if (status.value.berjalan) status.value = status.value.copy(berjalan = false, sisa = 0, galat = "Jam terputus saat sinkron")
    }.let { }

    fun mulai() = h.post {
        if (status.value.berjalan) return@post
        if (!Jam.siap) { status.value = status.value.copy(galat = "Jam belum tersambung"); return@post }
        status.value = status.value.copy(berjalan = true, sisa = 0, galat = null)
        baru = 0; gagal = 0
        menungguLampau = true
        Jam.kirim(PbW().uint(1, SEHAT).uint(2, HARI_INI).msg(10, PbW().msg(5, PbW().uint(1, 0))).toBytes())
        h.postDelayed(macet, 10_000)
    }.let { }

    fun pantauDetak(nyala: Boolean) {
        if (Jam.siap) Jam.kirim(PbW().uint(1, SEHAT).uint(2, if (nyala) LANGSUNG_MULAI else LANGSUNG_STOP).toBytes())
        if (!nyala) { detakLangsung.value = null }
    }

    /** Pesan type 8 dari jam. */
    fun terima(sub: Int, sehat: PbR?) = h.post {
        when (sub) {
            HARI_INI, LAMPAU -> {
                if (!status.value.berjalan) return@post
                val g = Gudang.ambil(app)
                val awalHariIni = System.currentTimeMillis() / 1000 - 26 * 3600
                val daftar = IdFile.bacaDaftar(sehat?.bytes(2) ?: ByteArray(0))
                // File hari ini masih bertambah isinya, jadi selalu diambil ulang.
                daftar.filter { it.waktu >= awalHariIni || !g.sudahAda(it.kunci) }.forEach { if (it !in antrean && it != diminta) antrean.add(it) }
                Jam.log("Sinkron: ${daftar.size} file ${if (sub == HARI_INI) "hari ini" else "lampau"}, antre ${antrean.size}")
                if (sub == HARI_INI) Jam.kirim(PbW().uint(1, SEHAT).uint(2, LAMPAU).toBytes()) else menungguLampau = false
                if (diminta == null) berikutnya()
            }
            8, 10, 14 -> Pemantauan.terima(sehat)
            LANGSUNG -> {
                val r = sehat?.msg(39) ?: return@post
                r.int(4)?.takeIf { it > 10 }?.let { detakLangsung.value = it }
                r.int(1)?.let { langkahLangsung.value = it }
            }
        }
    }.let { }

    private fun berikutnya() {
        h.removeCallbacks(macet)
        ulang = false
        val id = antrean.removeFirstOrNull()
        diminta = id
        status.value = status.value.copy(sisa = antrean.size + if (id != null) 1 else 0)
        if (id == null) {
            if (menungguLampau) { h.postDelayed(macet, 8_000); return }
            Jam.log("Sinkron selesai: $baru file, $gagal gagal")
            status.value = Status(false, 0, System.currentTimeMillis(), if (gagal > 0) "$gagal file tidak terbaca" else null)
            Gudang.berubah()
            Pengingat.periksa(Jam.konteks)
            Thread { com.kalawatch.ui.WidgetHari.perbarui(Jam.konteks) }.start()
            return
        }
        minta(id)
    }

    private fun minta(id: IdFile) {
        penampung = ByteArrayOutputStream(); bagianBerikut = 1
        h.postDelayed(macet, 7_000)
        Jam.kirim(PbW().uint(1, SEHAT).uint(2, MINTA).msg(10, PbW().bytes(2, id.keByte())).toBytes())
    }

    private fun bagianMacet() {
        val id = diminta
        if (id == null) {
            menungguLampau = false
            if (status.value.berjalan) berikutnya()
        } else if (!ulang) { ulang = true; minta(id) } else { gagal++; berikutnya() }
    }

    /** Potongan dari kanal aktivitas: u16 total, u16 nomor (mulai 1), isi. */
    fun potongan(b: ByteArray) = h.post {
        // Jam juga mendorong data hari ini sendiri begitu tersambung, di luar sinkron yang kita minta.
        if (b.size < 4) return@post
        val total = (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
        val no = (b[2].toInt() and 0xff) or ((b[3].toInt() and 0xff) shl 8)
        if (no == 1) { penampung = ByteArrayOutputStream(); bagianBerikut = 1 }
        if (no != bagianBerikut) return@post // potongan hilang: tunggu batas waktu, lalu minta ulang
        bagianBerikut++
        penampung.write(b, 4, b.size - 4)
        val jalan = status.value.berjalan
        if (jalan) h.removeCallbacks(macet)
        if (no < total) { if (jalan) h.postDelayed(macet, 7_000); return@post }
        val data = penampung.toByteArray()
        penampung = ByteArrayOutputStream()
        if (!Pengurai.sah(data)) { if (jalan) bagianMacet(); return@post }
        val id = IdFile.baca(data)
        val ok = runCatching { Gudang.ambil(app).simpanBerkas(id, data) }.onFailure { Jam.log("Gagal menyimpan: ${it.message}") }.getOrDefault(false)
        if (ok) baru++ else { gagal++; Jam.log("File belum dikenal: olahraga=${id.olahraga} sub=${id.sub} detail=${id.detail} v${id.versi} (${data.size} byte)") }
        if (!jalan) Gudang.berubah() else if (id == diminta) berikutnya() else h.postDelayed(macet, 7_000)
    }.let { }
}

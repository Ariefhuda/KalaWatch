package com.kalawatch.sehat

import com.kalawatch.link.Jam
import com.kalawatch.link.PbR
import com.kalawatch.link.PbW
import com.kalawatch.link.gantiBidang
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Setelan sensor di jam. Nilainya selalu dibaca dari jam, dan saat diubah hanya bidang itu yang diganti;
 * setelan lain (batas peringatan, dsb.) dikirim balik apa adanya.
 */
object Pemantauan {
    /** [jedaDetak]: -1 mati, 0 pintar, selain itu menit. null = belum dibaca. */
    data class Isi(val jedaDetak: Int? = null, val spo2: Int? = null, val stres: Boolean? = null, val spo2Bisa: Boolean? = null)
    val isi = MutableStateFlow(Isi())
    private var detakMentah: ByteArray? = null
    private var spo2Mentah: ByteArray? = null
    private var stresMentah: ByteArray? = null

    private fun minta(sub: Int) = Jam.kirim(PbW().uint(1, Sinkron.SEHAT).uint(2, sub).toBytes())
    fun muat() { minta(8); minta(10); minta(14) }

    fun terima(s: PbR?) {
        s?.bytes(8)?.let { b ->
            detakMentah = b
            val r = PbR(b)
            isi.value = isi.value.copy(jedaDetak = if ((r.int(1) ?: 0) != 0) -1 else r.int(2) ?: 0)
        }
        s?.bytes(7)?.let { b -> spo2Mentah = b; isi.value = isi.value.copy(spo2 = PbR(b).int(2) ?: 0, spo2Bisa = (PbR(b).int(1) ?: 0) != 0) }
        s?.bytes(10)?.let { b -> stresMentah = b; isi.value = isi.value.copy(stres = (PbR(b).int(1) ?: 0) != 0) }
    }

    private fun kirim(sub: Int, bidang: Int, isi: ByteArray) {
        Jam.kirim(PbW().uint(1, Sinkron.SEHAT).uint(2, sub).msgMentah(bidang, isi).toBytes())
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ muat() }, 600)
    }
    private fun PbW.msgMentah(f: Int, b: ByteArray) = msg(10, PbW().bytes(f, b))

    fun aturDetak(menit: Int) {
        var b = detakMentah ?: return
        b = gantiBidang(b, 1, PbW().bool(1, menit < 0))
        if (menit >= 0) b = gantiBidang(b, 2, PbW().uint(2, menit))
        kirim(11, 8, b)
    }
    fun aturSpo2(mode: Int) { spo2Mentah?.let { kirim(9, 7, gantiBidang(it, 2, PbW().uint(2, mode))) } }
    fun aturStres(ya: Boolean) { stresMentah?.let { kirim(15, 10, gantiBidang(it, 1, PbW().bool(1, ya))) } }
}

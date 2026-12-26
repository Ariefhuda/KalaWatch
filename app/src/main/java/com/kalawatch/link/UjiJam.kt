package com.kalawatch.link

import com.kalawatch.sehat.Pemantauan
import com.kalawatch.sehat.Sinkron
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Uji fitur di jam asli, hanya dipanggil dari versi debug (--ez uji_jam true).
 * Semua yang diubah dikembalikan. Alarm tes dibuat dalam keadaan mati.
 */
object UjiJam {
    private suspend fun tunggu(ms: Long = 6_000, syarat: () -> Boolean): Boolean =
        withTimeoutOrNull(ms) { while (!syarat()) delay(150); true } ?: false

    private fun hasil(nama: String, ok: Boolean, ket: String = "") = Jam.log("UJI ${if (ok) "LOLOS" else "GAGAL"} $nama $ket")

    fun mulai(lingkup: CoroutineScope) = lingkup.launch {
        if (!tunggu(60_000) { Jam.siap }) { hasil("sambungan", false); return@launch }
        hasil("sambungan", true)
        delay(3_000)
        Jam.jejakUji = true
        alarm(); sensor(); detak()
        Jam.jejakUji = false
        Jam.getarkan(true); delay(1_500); Jam.getarkan(false)
        Jam.log("UJI selesai")
    }

    /** Alarm sungguhan untuk menit berikutnya, dimatikan 3 detik setelah bergetar, lalu dihapus. */
    fun alarmBunyi(lingkup: CoroutineScope) = lingkup.launch {
        if (!tunggu(60_000) { Jam.siap }) return@launch
        delay(3_000)
        val sebelum = Alarm.daftar.value.orEmpty().map { it.id }.toSet()
        val t = java.time.LocalTime.now().plusMinutes(1)
        Alarm.simpan(AlarmJam(0, t.hour, t.minute, true, 0))
        val id = Alarm.daftar.value.orEmpty().firstOrNull { it.id !in sebelum }?.id ?: return@launch hasil("alarm bunyi", false)
        val ok = tunggu(75_000) { Alarm.daftar.value?.firstOrNull { it.id == id }?.nyala == false }
        delay(3_000); AlarmHp.matikan(Jam.konteks); Alarm.hapus(id)
        hasil("alarm bunyi", ok); Jam.log("UJI selesai")
    }

    /** Hanya membaca: jenis perintah jadwal (17) dan sistem (2) mana yang dijawab jam. */
    fun jajaki(lingkup: CoroutineScope) = lingkup.launch {
        if (!tunggu(60_000) { Jam.siap }) return@launch
        delay(4_000); Jam.jejakUji = true
        for (sub in listOf(0, 8, 10, 14)) { Jam.kirim(Cmd.polos(Alarm.TYPE, sub)); delay(700) }
        // Aplikasi di jam (type 20), lihat XiaomiRpkService di Gadgetbridge.
        Jam.kirim(Cmd.polos(20, 0)); delay(1_500)
        // Pembanding: layanan yang tidak ada. Kalau jawabannya sama, daftar kosong tadi tidak berarti apa-apa.
        for (t in listOf(19, 23, 40)) { Jam.kirim(Cmd.polos(t, 0)); delay(1_500) }
        // Hanya minta izin pasang aplikasi, tanpa pernah mengirim filenya.
        Jam.kirim(PbW().uint(1, 20).uint(2, 1).msg(22, PbW().msg(2, PbW().str(1, "com.kalawatch.uji").uint(2, 1).uint(3, 20_000))).toBytes()); delay(6_000)
        Jam.kirim(Cmd.polos(20, 0)); delay(1_500); Jam.mintaDaftarWatchface(); delay(1_500)
        Jam.jejakUji = false; Jam.log("UJI selesai")
    }

    private suspend fun alarm() {
        Alarm.daftar.value = null; Alarm.muat()
        if (!tunggu { Alarm.daftar.value != null }) return hasil("baca alarm", false)
        val awal = Alarm.daftar.value!!
        if (awal.any { it.jam == 3 && it.menit in 33..34 }) return hasil("alarm", false, "sudah ada alarm 03.33, dilewati")
        fun cari(m: Int) = Alarm.daftar.value.orEmpty().firstOrNull { it.jam == 3 && it.menit == m }
        Alarm.simpan(AlarmJam(0, 3, 33, false, 0b0011111))
        hasil("buat alarm", tunggu { cari(33) != null }, "${cari(33)}")
        cari(33)?.let { Alarm.simpan(it.copy(menit = 34)) }
        hasil("ubah alarm", tunggu { cari(34) != null }, if (Alarm.diHp.value) "(di HP)" else "(di jam)")
        (cari(33) ?: cari(34))?.let { Alarm.hapus(it.id) }
        hasil("hapus alarm", tunggu { Alarm.daftar.value == awal }, "sisa ${Alarm.daftar.value?.size}")
    }

    private suspend fun sensor() {
        Pemantauan.muat()
        if (!tunggu { Pemantauan.isi.value.run { jedaDetak != null && spo2 != null && stres != null } }) return hasil("baca sensor", false, "${Pemantauan.isi.value}")
        val awal = Pemantauan.isi.value
        hasil("baca sensor", true, "$awal")
        val jeda = if (awal.jedaDetak == 30) 10 else 30
        Pemantauan.aturDetak(jeda); hasil("jadwal detak", tunggu { Pemantauan.isi.value.jedaDetak == jeda })
        Pemantauan.aturDetak(awal.jedaDetak!!); hasil("jadwal detak kembali", tunggu { Pemantauan.isi.value.jedaDetak == awal.jedaDetak })
        val o = if (awal.spo2 == 2) 0 else 2
        if (awal.spo2Bisa == false) hasil("oksigen otomatis", true, "tidak didukung jam, disembunyikan")
        else { Pemantauan.aturSpo2(o); hasil("oksigen otomatis", tunggu { Pemantauan.isi.value.spo2 == o })
        Pemantauan.aturSpo2(awal.spo2!!); hasil("oksigen kembali", tunggu { Pemantauan.isi.value.spo2 == awal.spo2 }) }
        Pemantauan.aturStres(!awal.stres!!); hasil("stres otomatis", tunggu { Pemantauan.isi.value.stres == !awal.stres })
        Pemantauan.aturStres(awal.stres); hasil("stres kembali", tunggu { Pemantauan.isi.value.stres == awal.stres })
        hasil("sensor seperti semula", Pemantauan.isi.value == awal, "${Pemantauan.isi.value}")
    }

    private suspend fun detak() {
        Sinkron.pantauDetak(true)
        hasil("detak langsung", tunggu(40_000) { (Sinkron.detakLangsung.value ?: 0) > 0 }, "${Sinkron.detakLangsung.value} bpm")
        Sinkron.pantauDetak(false)
    }
}

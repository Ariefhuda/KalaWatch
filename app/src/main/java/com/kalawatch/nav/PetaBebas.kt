package com.kalawatch.nav

import android.content.Context
import com.kalawatch.data.Rute
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.formatDurasi
import com.kalawatch.geo.formatJarak
import com.kalawatch.geo.jarak
import com.kalawatch.link.Jam
import com.kalawatch.link.WatchfaceNav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Peta di jam selama layar Arah terbuka, tanpa perlu memulai navigasi. Navigasi dan rekaman selalu didahulukan. */
object PetaBebas {
    private val lingkup = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var penutup: Job? = null
    private var arah = 0.0
    /** false sampai ada arah dari GPS atau kompas. */
    private var tahu = false
    private var terakhir: LatLon? = null
    private var ruteTerakhir: Rute? = null
    private var macetTerakhir: Any? = null

    /** true selama layar Arah terbuka, dan sebentar sesudahnya supaya pindah layar sekilas tidak mengganti tampilan jam. */
    @Volatile var aktif = false
        private set

    private fun sibukLain() = NavRepository.sesi.value != null || Rekam.aktif

    fun buka() {
        penutup?.cancel(); penutup = null
        if (!aktif) { terakhir = null; WatchfaceNav.tes = false }
        aktif = true
    }

    fun tutup() {
        if (!aktif) return
        penutup?.cancel()
        penutup = lingkup.launch {
            delay(12_000)
            aktif = false; terakhir = null
            if (!sibukLain() && !WatchfaceNav.tes) WatchfaceNav.selesai()
        }
    }

    fun perbarui(ctx: Context, p: Posisi, rute: Rute?, tujuan: String?, hadap: Float?) {
        if (!aktif || sibukLain() || WatchfaceNav.tes || !Jam.siap || !Pengaturan(ctx).petaWatchface) return
        val baru = p.arah ?: hadap
        val berputar = baru != null && bedaArah(baru.toDouble(), arah) > 30
        if (baru != null) { arah = if (berputar || p.arah != null || !tahu) baru.toDouble() else arah; tahu = true }
        val bergerak = p.kecepatan > 0.7f
        // GPS di dalam rumah goyang beberapa meter; itu bukan gerakan.
        val sama = terakhir?.let { jarak(it, p.titik) < maxOf(15f, p.akurasi) } == true && ruteTerakhir === rute && macetTerakhir === NavRepository.macet.value
        if (sama && !bergerak && !berputar && WatchfaceNav.tampil.value) return
        terakhir = p.titik; ruteTerakhir = rute; macetTerakhir = NavRepository.macet.value
        WatchfaceNav.perbarui(ctx, isi(p, arah, rute, tujuan, tahu))
    }

    internal fun isi(p: Posisi, arah: Double, rute: Rute?, tujuan: String?, tahu: Boolean): PetaJam.Isi {
        val v = p.kecepatan.toDouble()
        return PetaJam.Isi(
            rute = rute?.titik.orEmpty(), posisi = p.titik, arah = arah, belokan = null, panah = "",
            jarak = if (rute != null) "${formatJarak(rute.jarak)}, ${formatDurasi(rute.durasi)}" else if (v > 0.7) "${(v * 3.6).roundToInt()} km/jam" else "Kamu di sini",
            keterangan = if (rute != null) "Ke ${tujuan ?: "tujuan"}" else if (tahu) "Menghadap ${mataAngin(arah)}" else "Akurasi ${p.akurasi.roundToInt()} m",
            macet = NavRepository.macet.value?.takeIf { rute != null && it.rute === rute }?.ruas?.map { it.titik }.orEmpty(),
            kecepatan = v, waktu = p.waktu, tujuan = rute?.titik?.lastOrNull(),
        )
    }

    internal fun mataAngin(a: Double) =
        listOf("utara", "timur laut", "timur", "tenggara", "selatan", "barat daya", "barat", "barat laut")[((a.mod(360.0) + 22.5) / 45).toInt() % 8]
}

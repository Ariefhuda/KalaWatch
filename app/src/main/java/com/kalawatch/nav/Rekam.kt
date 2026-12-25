package com.kalawatch.nav

import com.kalawatch.geo.LatLon
import com.kalawatch.geo.jarak
import com.kalawatch.sehat.Lari
import com.kalawatch.sehat.TitikGps
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

enum class JenisOlahraga(val label: String, val maksMs: Double) { LARI("Lari", 12.0), JALAN("Jalan", 6.0), SEPEDA("Sepeda", 30.0) }

data class Rekaman(
    val jenis: JenisOlahraga,
    val mulai: Long,
    val jeda: Boolean = false,
    val titik: List<TitikGps> = emptyList(),
    val jarakM: Double = 0.0,
    val durasiMs: Long = 0,
    val detak: Int? = null,
    val jumlahDetak: Long = 0,
    val banyakDetak: Int = 0,
    val detakMaks: Int = 0,
    val akurasi: Float? = null,
) {
    /** Detik per kilometer, null kalau jaraknya belum cukup untuk dihitung. */
    val pace: Double? get() = if (jarakM < 50) null else durasiMs / jarakM
    val rute: List<LatLon> get() = titik.map { LatLon(it.lat, it.lon) }
}

/** Logika perekaman, tanpa Android supaya bisa diuji. Waktu dalam milidetik. */
class MesinRekam(jenis: JenisOlahraga, mulaiMs: Long) {
    var data = Rekaman(jenis, mulaiMs / 1000); private set
    private var tikTerakhir = mulaiMs
    private var acuan: LatLon? = null
    private var waktuAcuan = 0L

    /** Dipanggil tiap detik supaya durasi tetap jalan walau GPS diam. */
    fun tik(ms: Long) {
        if (!data.jeda) data = data.copy(durasiMs = data.durasiMs + (ms - tikTerakhir).coerceAtLeast(0))
        tikTerakhir = ms
    }

    fun jeda(ms: Long, ya: Boolean) {
        tik(ms)
        data = data.copy(jeda = ya)
        acuan = null // jarak selama jeda tidak dihitung
    }

    /** Titik yang tidak akurat, terlalu dekat, atau melompat dibuang supaya jarak tidak menggelembung. */
    fun posisi(p: LatLon, akurasi: Float, ms: Long): Boolean {
        data = data.copy(akurasi = akurasi)
        if (data.jeda || akurasi > 30f) return false
        val a = acuan
        if (a == null) { catat(p, ms, 0.0); return true }
        val d = jarak(a, p)
        val dt = (ms - waktuAcuan) / 1000.0
        if (d < maxOf(4.0, akurasi * 0.35)) return false
        if (dt <= 0 || d / dt > data.jenis.maksMs) {
            // Lompatan GPS. Kalau berlangsung lama, anggap posisi baru yang benar tanpa menambah jarak.
            if (dt > 15) catat(p, ms, 0.0)
            return false
        }
        catat(p, ms, d)
        return true
    }

    private fun catat(p: LatLon, ms: Long, tambah: Double) {
        acuan = p; waktuAcuan = ms
        data = data.copy(titik = data.titik + TitikGps(ms / 1000, p.lat, p.lon), jarakM = data.jarakM + tambah)
    }

    fun detak(bpm: Int?) {
        data = if (bpm == null || data.jeda) data.copy(detak = bpm)
        else data.copy(detak = bpm, jumlahDetak = data.jumlahDetak + bpm, banyakDetak = data.banyakDetak + 1, detakMaks = maxOf(data.detakMaks, bpm))
    }

    fun keLari(ms: Long): Lari = Lari(
        0, data.mulai, ms / 1000, data.jenis.label, "hp", data.jarakM, data.durasiMs / 1000, data.titik,
        kalori = 0, langkah = 0, detakRata = if (data.banyakDetak > 0) (data.jumlahDetak / data.banyakDetak).toInt() else 0, detakMaks = data.detakMaks,
    )
}

object Rekam {
    val kini = MutableStateFlow<Rekaman?>(null)
    /** Hasil rekaman yang baru disimpan (waktu mulai), supaya layar bisa membukanya. */
    val baruSelesai = MutableStateFlow<Long?>(null)
    val aktif get() = kini.value != null
}

fun formatWaktu(detik: Long): String =
    if (detik >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", detik / 3600, detik / 60 % 60, detik % 60)
    else String.format(Locale.ROOT, "%02d:%02d", detik / 60, detik % 60)

fun formatPace(detikPerKm: Double?): String =
    if (detikPerKm == null || detikPerKm > 3599) "–" else detikPerKm.toInt().let { String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60) }

fun formatKm(meter: Double): String = String.format(Locale.ROOT, "%.2f", meter / 1000).replace('.', ',')

/** Waktu tempuh tiap kilometer; yang terakhir bisa kurang dari 1 km. */
data class Belahan(val ke: Int, val meter: Double, val detik: Double) { val pace get() = detik / (meter / 1000) }

fun belahKm(titik: List<TitikGps>): List<Belahan> {
    val hasil = ArrayList<Belahan>()
    var meter = 0.0; var detik = 0.0
    titik.zipWithNext { a, b ->
        var d = jarak(LatLon(a.lat, a.lon), LatLon(b.lat, b.lon))
        var t = (b.waktu - a.waktu).toDouble()
        while (meter + d >= 1000 && d > 0) {
            val bagian = (1000 - meter) / d
            hasil += Belahan(hasil.size + 1, 1000.0, detik + t * bagian)
            d -= 1000 - meter; t -= t * bagian
            meter = 0.0; detik = 0.0
        }
        meter += d; detik += t
    }
    if (meter >= 100) hasil += Belahan(hasil.size + 1, meter, detik)
    return hasil
}

fun gpx(l: Lari): String = buildString {
    val f = java.time.format.DateTimeFormatter.ISO_INSTANT
    fun w(t: Long) = f.format(java.time.Instant.ofEpochSecond(t))
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Kala Watch\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
    append("<metadata><time>${w(l.mulai)}</time></metadata>\n<trk><name>${l.jenis}</name><type>")
    append(when (l.jenis) { "Lari" -> "running"; "Sepeda" -> "cycling"; else -> "walking" }).append("</type><trkseg>\n")
    l.titik.forEach { append("<trkpt lat=\"${it.lat}\" lon=\"${it.lon}\"><time>${w(it.waktu)}</time></trkpt>\n") }
    append("</trkseg></trk></gpx>\n")
}

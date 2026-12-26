package com.kalawatch.nav

import com.kalawatch.data.Langkah
import com.kalawatch.data.Rute
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.arah
import com.kalawatch.geo.jarak
import com.kalawatch.geo.proyeksi

/** Keadaan perjalanan setelah satu posisi GPS diproses. */
data class Kemajuan(
    /** Posisi yang ditempelkan ke garis rute. */
    val titikDiRute: LatLon,
    /** Jarak posisi GPS ke garis rute (m). */
    val jarakKeRute: Double,
    /** Indeks langkah (manuver) berikutnya di [Rute.langkah]. */
    val langkahBerikut: Int,
    val manuver: Langkah,
    val jarakKeManuver: Double,
    val sisaJarak: Double,
    val sisaDetik: Double,
    /** Arah ruas rute di posisi sekarang (derajat), untuk memutar peta. */
    val arahRute: Double,
    val keluarJalur: Boolean,
    val tiba: Boolean,
    /** Meter yang sudah ditempuh dari awal rute. */
    val sepanjang: Double = 0.0,
)

/**
 * Inti navigasi, tanpa kode Android supaya bisa diuji di komputer.
 * Setiap posisi GPS: tempelkan ke rute, cari manuver berikutnya, dan periksa keluar jalur / tiba.
 */
class NavEngine(val rute: Rute) {
    // Garis rute butuh minimal satu ruas (2 titik).
    private val titik = if (rute.titik.size >= 2) rute.titik else List(2) { rute.titik.firstOrNull() ?: rute.langkah.first().lokasi }
    /** Jarak kumulatif sepanjang rute sampai titik ke-i. */
    private val kumulatif = DoubleArray(titik.size)
    /** Jarak sepanjang rute ke titik manuver tiap langkah. */
    private val posisiLangkah: DoubleArray
    val panjang: Double

    private var ruasTerakhir = -1
    private var hitungMelenceng = 0
    /** Selama belum pernah menyentuh rute (rumah di dalam gang, parkiran), jarak awalnya dimaklumi. */
    private var sudahDiRute = false
    private var awalMelenceng = 0.0

    init {
        for (i in 1 until titik.size) kumulatif[i] = kumulatif[i - 1] + jarak(titik[i - 1], titik[i])
        panjang = kumulatif.lastOrNull() ?: 0.0
        // Jarak langkah OSRM dihitung dari geometri yang sama, jadi jumlah berurutnya = posisi manuver.
        // Diskalakan sedikit supaya total persis sama dengan panjang garis yang kita hitung sendiri.
        val totalLangkah = rute.langkah.sumOf { it.jarak }.takeIf { it > 0 } ?: 1.0
        val skala = panjang / totalLangkah
        var jalan = 0.0
        posisiLangkah = DoubleArray(rute.langkah.size) { i ->
            val pos = jalan * skala
            jalan += rute.langkah[i].jarak
            pos
        }
    }

    fun perbarui(p: LatLon, akurasi: Float = 10f): Kemajuan {
        val (ruas, pr) = tempel(p)
        ruasTerakhir = ruas
        val sepanjang = kumulatif[ruas] + pr.t * (kumulatif[ruas + 1] - kumulatif[ruas])

        // Keluar jalur: cukup jauh dari garis selama 3 posisi berturut-turut (GPS kadang meloncat sekali).
        val batas = maxOf(BATAS_MELENCENG, minOf(akurasi * 1.5, 80.0).toDouble())
        if (pr.meter <= batas) sudahDiRute = true
        else if (!sudahDiRute && awalMelenceng == 0.0) awalMelenceng = pr.meter
        val toleransi = if (sudahDiRute) batas else awalMelenceng + BATAS_MELENCENG
        hitungMelenceng = if (pr.meter > toleransi) hitungMelenceng + 1 else 0

        var idx = rute.langkah.size - 1
        for (i in 1 until rute.langkah.size) {
            if (posisiLangkah[i] > sepanjang + LEWAT_MANUVER) { idx = i; break }
        }
        val sisa = (panjang - sepanjang).coerceAtLeast(0.0)
        val jarakManuver = (posisiLangkah.getOrElse(idx) { panjang } - sepanjang).coerceAtLeast(0.0)
        val tiba = sisa < BATAS_TIBA || jarak(p, titik.last()) < BATAS_TIBA
        return Kemajuan(
            titikDiRute = pr.titik,
            jarakKeRute = pr.meter,
            langkahBerikut = idx,
            manuver = rute.langkah[idx],
            jarakKeManuver = jarakManuver,
            sisaJarak = sisa,
            sisaDetik = if (panjang > 0) rute.durasi * sisa / panjang else 0.0,
            arahRute = arah(titik[ruas], titik[ruas + 1]),
            keluarJalur = !tiba && hitungMelenceng >= 3,
            tiba = tiba,
            sepanjang = sepanjang,
        )
    }

    /** Cari ruas terdekat. Mulai dari sekitar ruas terakhir supaya tidak meloncat ke jalan yang berpotongan. */
    private fun tempel(p: LatLon): Pair<Int, com.kalawatch.geo.Proyeksi> {
        val n = titik.size - 1
        val rentang = if (ruasTerakhir < 0) 0 until n else (ruasTerakhir - 3).coerceAtLeast(0) until (ruasTerakhir + 80).coerceAtMost(n)
        var terbaik = cariDi(p, rentang)
        // Kalau di sekitar posisi lama tidak ada yang dekat, cari di seluruh rute.
        if (ruasTerakhir >= 0 && terbaik.second.meter > BATAS_MELENCENG) {
            val semua = cariDi(p, 0 until n)
            if (semua.second.meter < terbaik.second.meter) terbaik = semua
        }
        return terbaik
    }

    private fun cariDi(p: LatLon, rentang: IntRange): Pair<Int, com.kalawatch.geo.Proyeksi> {
        var best = rentang.first
        var bestPr = proyeksi(p, titik[best], titik[best + 1])
        for (i in rentang) {
            val pr = proyeksi(p, titik[i], titik[i + 1])
            if (pr.meter < bestPr.meter) { best = i; bestPr = pr }
        }
        return best to bestPr
    }

    companion object {
        const val BATAS_MELENCENG = 40.0
        const val BATAS_TIBA = 20.0
        /** Manuver dianggap sudah dilewati kalau posisi sudah melewatinya sejauh ini. */
        const val LEWAT_MANUVER = 8.0
    }
}

/** Kapan jam perlu diberi tahu. */
enum class JenisPeringatan { MANUVER_BARU, MENDEKAT }

/**
 * Menentukan kapan notifikasi dikirim ke jam supaya tidak bergetar terus:
 * sekali saat manuver baru muncul, lalu sekali di tiap ambang jarak (mis. 500/200/50 m).
 * [hanyaDekat] = hanya ambang terdekat yang dikirim.
 */
class AturanPeringatan(ambang: List<Int>, private val hanyaDekat: Boolean = false) {
    private val ambang = ambang.sortedDescending()
    private var langkah = -1
    private val sudah = mutableSetOf<Int>()

    fun periksa(langkahBerikut: Int, jarak: Double): JenisPeringatan? {
        if (langkahBerikut != langkah) {
            langkah = langkahBerikut
            sudah.clear()
            if (hanyaDekat) sudah += ambang.dropLast(1)
            val dalam = ambang.filter { jarak <= it }
            sudah += dalam
            // Mode hanya-dekat: manuver baru dikirim hanya kalau sudah dalam ambang terdekat.
            return if (!hanyaDekat || jarak <= ambang.last()) JenisPeringatan.MANUVER_BARU else null
        }
        val kena = ambang.filter { it !in sudah && jarak <= it }
        if (kena.isEmpty()) return null
        sudah += ambang.filter { jarak <= it }
        return JenisPeringatan.MENDEKAT
    }
}

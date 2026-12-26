package com.kalawatch.sehat

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Satu detik olahraga. Null = jam tidak mencatatnya. */
data class DetikOlahraga(val waktu: Long, val detak: Int?, val jarakM: Double? = null, val langkah: Int? = null)

data class HasilLatihan(
    /** Menit di zona 1 sampai 5. */
    val menitZona: List<Double>,
    /** Jumlah menit tiap zona dikali nomor zonanya (cara Edwards). */
    val beban: Int,
    /** Penurunan detak terbesar dalam satu menit setelah puncak. Null kalau tidak ada momen yang cukup berat. */
    val pulih: Int?,
)

/** Mengolah detak per detik menjadi zona, beban, dan pemulihan. */
object Latihan {
    val NAMA_ZONA = listOf("Pemanasan", "Ringan", "Sedang", "Berat", "Maksimal")
    private const val MAKS_TANPA_UMUR = 185

    /**
     * Detak maksimal: 208 - 0,7 x umur (rumus Tanaka), atau 185 kalau umur belum diisi.
     * Kalau jam pernah mencatat lebih tinggi, angka itu yang dipakai karena jelas lebih dekat ke kenyataan.
     */
    fun detakMaks(umur: Int, pernah: Int = 0): Int {
        val rumus = if (umur in 10..100) (208 - 0.7 * umur).roundToInt() else MAKS_TANPA_UMUR
        return maxOf(rumus, pernah.takeIf { it <= 215 } ?: 0)
    }

    /** Zona 1 mulai dari 50% detak maksimal, naik tiap 10%. 0 = di bawah zona. */
    fun zona(bpm: Int, maks: Int): Int = (bpm * 100 / maks / 10 - 4).coerceIn(0, 5)
    fun batasBawah(zona: Int, maks: Int): Int = (maks * (40 + zona * 10) + 99) / 100

    fun olah(detik: List<DetikOlahraga>, maks: Int): HasilLatihan? {
        val d = detik.mapNotNull { x -> x.detak?.takeIf { it in 30..230 }?.let { x.waktu to it } }
        if (d.size < 30) return null
        val detikZona = DoubleArray(5)
        d.forEachIndexed { i, (w, b) ->
            // Jeda panjang (olahraga dijeda, jam longgar) tidak dihitung sebagai latihan.
            val lama = ((d.getOrNull(i + 1)?.first ?: (w + 1)) - w).coerceIn(0, 5)
            val z = zona(b, maks)
            if (z > 0) detikZona[z - 1] += lama.toDouble()
        }
        val menit = detikZona.map { it / 60 }
        return HasilLatihan(menit, menit.mapIndexed { i, m -> m * (i + 1) }.sum().roundToInt(), pulih(d, maks))
    }

    private fun pulih(d: List<Pair<Long, Int>>, maks: Int): Int? {
        var j = 0; var terbaik = 0
        for ((i, x) in d.withIndex()) {
            if (zona(x.second, maks) < 4) continue
            j = maxOf(j, i)
            while (j < d.size && d[j].first < x.first + 60) j++
            val y = d.getOrNull(j) ?: break
            if (y.first <= x.first + 63) terbaik = maxOf(terbaik, x.second - y.second)
        }
        return terbaik.takeIf { it >= 5 }
    }

    /** Rata-rata tiap [langkah] detik, supaya grafik olahraga panjang tetap ringan. */
    fun ringkasDetak(detik: List<DetikOlahraga>, langkah: Int = 10): List<Pair<Long, Int>> =
        detik.mapNotNull { x -> x.detak?.takeIf { it > 0 }?.let { x.waktu to it } }
            .groupBy { it.first / langkah }.toSortedMap().map { (k, v) -> k * langkah to v.map { it.second }.average().roundToInt() }

    private val simpanan = ConcurrentHashMap<Triple<Long, String, Int>, HasilLatihan>()

    /** Hasil satu olahraga; file yang sama tidak diurai dua kali. */
    fun hasil(g: Gudang, l: Lari, maks: Int): HasilLatihan? {
        val k = Triple(l.mulai, l.sumber, maks)
        return simpanan[k] ?: olah(g.detikOlahraga(l), maks)?.also { simpanan[k] = it }
    }

    fun lupakan() = simpanan.clear()
}

enum class ModePelatih { MATI, DETAK, PACE }
enum class Aba { PELAN, CEPAT }

/**
 * Pelatih saat olahraga direkam: memberi aba kalau detak kelewat tinggi atau pace meleset dari target.
 * Aba baru keluar setelah melesetnya bertahan, dan paling cepat semenit sekali.
 */
class Pelatih(private val mode: ModePelatih, private val detakAtas: Int, private val paceTarget: Int) {
    private var sejak = 0L
    private var arah: Aba? = null
    private var abaTerakhir = Long.MIN_VALUE / 2

    /** @param pace detik per kilometer saat ini, null kalau berhenti atau belum diketahui. */
    fun periksa(ms: Long, detak: Int?, pace: Double?): Aba? {
        val kini = when (mode) {
            ModePelatih.MATI -> null
            ModePelatih.DETAK -> if (detak != null && detak > detakAtas) Aba.PELAN else null
            ModePelatih.PACE -> pace?.let { if (it > paceTarget + 20) Aba.CEPAT else if (it < paceTarget - 25) Aba.PELAN else null }
        }
        if (kini != arah) { arah = kini; sejak = ms }
        val tahan = if (mode == ModePelatih.PACE) 15_000 else 8_000
        if (kini == null || ms - sejak < tahan || ms - abaTerakhir < 60_000) return null
        abaTerakhir = ms
        return kini
    }

    companion object {
        /** Pace dari titik GPS 30 detik terakhir. Null kalau berhenti, supaya lampu merah tidak dianggap lambat. */
        fun paceKini(titik: List<TitikGps>, kini: Long): Double? {
            val t = titik.takeLastWhile { it.waktu >= kini - 30 }
            if (t.size < 3 || kini - t.last().waktu > 6) return null
            val lama = t.last().waktu - t.first().waktu
            val jauh = Gudang.jarakTotal(t)
            if (lama < 12 || jauh < 12) return null
            return lama / (jauh / 1000)
        }
    }
}


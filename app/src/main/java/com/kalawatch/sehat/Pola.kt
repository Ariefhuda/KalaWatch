package com.kalawatch.sehat

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Pola(val judul: String, val isi: String)

/** Mencari hubungan antar kebiasaan dari data sendiri. Hanya yang selisihnya jelas dan harinya cukup yang ditampilkan. */
object PencariPola {
    const val MIN_HARI = 14
    private const val MIN_KELOMPOK = 6
    /** Ambang uji t Welch. Sengaja lebih ketat dari 2 karena beberapa pasangan diperiksa sekaligus. */
    private const val AMBANG = 2.8

    private class Aturan(
        val x: (HariSehat) -> Int?, val batas: (List<Int>) -> Int, val y: (HariSehat) -> Int?, val geser: Int, val minSelisih: Double,
        val sebab: (Int) -> String, val akibat: String, val satuan: (Int) -> String,
    )

    private fun tengah(l: List<Int>) = l.sorted()[l.size / 2]
    private val menit: (Int) -> String = { Asisten.durasi(it) }
    private val bpm: (Int) -> String = { "$it bpm" }

    private val ATURAN = listOf(
        Aturan({ it.tidurMenit }, ::tengah, { it.detakIstirahat }, 0, 2.0, { "tidurmu minimal ${Asisten.durasi(it)}" }, "detak istirahat", bpm),
        Aturan({ it.tidurMenit }, ::tengah, { it.stres }, 0, 4.0, { "tidurmu minimal ${Asisten.durasi(it)}" }, "stres hari itu", { "$it" }),
        Aturan({ it.langkah.takeIf { n -> n > 0 } }, ::tengah, { it.tidurMenit }, 1, 20.0, { "langkahmu minimal ${Asisten.ribu(it)}" }, "tidur malamnya", menit),
        Aturan({ it.olahragaMenit }, { 10 }, { it.tidurMenit }, 1, 20.0, { "kamu olahraga minimal $it menit" }, "tidur malamnya", menit),
        Aturan({ it.olahragaMenit }, { 10 }, { it.detakIstirahat }, 1, 2.0, { "kamu olahraga minimal $it menit" }, "detak istirahat besoknya", bpm),
        Aturan({ it.stres }, ::tengah, { it.tidurMenit }, 1, 20.0, { "stresmu $it atau lebih" }, "tidur malamnya", menit),
    )

    /** @param hari urut lama ke baru tanpa lubang; hari ini tidak ikut karena belum selesai. */
    fun cari(hari: List<HariSehat>): List<Pola> {
        val h = hari.dropLast(1)
        return ATURAN.mapNotNull { a ->
            val p = h.indices.mapNotNull { i -> h.getOrNull(i + a.geser)?.let { b -> a.x(h[i])?.let { x -> a.y(b)?.let { y -> x to y } } } }
            if (p.size < MIN_HARI) return@mapNotNull null
            val batas = a.batas(p.map { it.first })
            val (atas, bawah) = p.partition { it.first >= batas }
            if (atas.size < MIN_KELOMPOK || bawah.size < MIN_KELOMPOK) return@mapNotNull null
            val ya = atas.map { it.second.toDouble() }; val yb = bawah.map { it.second.toDouble() }
            val selisih = ya.average() - yb.average()
            val galat = sqrt(ragam(ya) / ya.size + ragam(yb) / yb.size)
            if (abs(selisih) < a.minSelisih || abs(selisih) < AMBANG * galat) return@mapNotNull null
            val arah = if (selisih > 0) "lebih tinggi" else "lebih rendah"
            val kata = if (a.akibat.startsWith("tidur")) (if (selisih > 0) "lebih lama" else "lebih singkat") else arah
            Pola("Kalau ${a.sebab(batas)}, ${a.akibat} $kata",
                "Rata-rata ${a.satuan(ya.average().roundToInt())}, dibanding ${a.satuan(yb.average().roundToInt())} di hari lain. Dari ${p.size} hari.")
        }
    }

    /** Banyaknya hari yang punya tidur dan detak; dipakai memberi tahu kapan pola mulai bisa dicari. */
    fun hariTerkumpul(hari: List<HariSehat>) = hari.dropLast(1).count { it.tidurMenit != null && it.detakIstirahat != null }

    private fun ragam(l: List<Double>): Double { val r = l.average(); return l.sumOf { (it - r) * (it - r) } / (l.size - 1) }
}

package com.kalawatch.sehat

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Satu baris laporan. [kini] dan [lalu] sudah berupa teks; null = tidak ada data. */
data class BarisLaporan(val nama: String, val kini: String?, val lalu: String?, val ket: String?)

data class LaporanMinggu(val rentang: String, val baris: List<BarisLaporan>, val hariTerisi: Int)

object Laporan {
    private val TGL = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id"))

    /** Tujuh hari penuh terakhir (sampai kemarin) dibanding tujuh hari sebelumnya. */
    fun susun(hari: List<HariSehat>): LaporanMinggu? {
        val h = hari.dropLast(1)
        val kini = h.takeLast(7); val lalu = h.dropLast(7).takeLast(7)
        if (kini.isEmpty()) return null
        fun rata(l: List<HariSehat>, f: (HariSehat) -> Int?): Int? = l.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        fun baris(nama: String, f: (HariSehat) -> Int?, teks: (Int) -> String, beda: (Int) -> String): BarisLaporan {
            val a = rata(kini, f); val b = rata(lalu, f)
            val d = if (a != null && b != null) a - b else null
            return BarisLaporan(nama, a?.let(teks), b?.let(teks), d?.let { if (it == 0) "Sama dengan minggu sebelumnya" else "${if (it > 0) "Naik" else "Turun"} ${beda(kotlin.math.abs(it))}" })
        }
        fun jumlah(nama: String, f: (HariSehat) -> Int, teks: (Int) -> String): BarisLaporan {
            val a = kini.sumOf(f)
            if (lalu.none { it.terisi }) return BarisLaporan(nama, teks(a), null, null)
            val b = lalu.sumOf(f)
            return BarisLaporan(nama, teks(a), teks(b), if (a == b) null else "${if (a > b) "Naik" else "Turun"} ${teks(kotlin.math.abs(a - b))}")
        }
        val terisi = kini.count { it.terisi }
        return LaporanMinggu(
            "${kini.first().tanggal.format(TGL)} sampai ${kini.last().tanggal.format(TGL)}",
            listOf(
                baris("Langkah per hari", { it.langkah.takeIf { n -> n > 0 } }, Asisten::ribu, Asisten::ribu),
                baris("Tidur per malam", { it.tidurMenit }, Asisten::durasi, Asisten::durasi),
                baris("Detak istirahat", { it.detakIstirahat }, { "$it bpm" }, { "$it bpm" }),
                baris("Stres", { it.stres }, { "$it" }, { "$it poin" }),
                jumlah("Olahraga", { it.olahragaMenit }) { "$it mnt" },
                jumlah("Beban latihan", { it.beban }) { "$it" },
            ), terisi,
        )
    }

    fun teks(l: LaporanMinggu): String = buildString {
        appendLine("Laporan mingguan Kala Watch, ${l.rentang}")
        l.baris.forEach { b -> appendLine("${b.nama}: ${b.kini ?: "tidak ada data"}" + (b.ket?.let { ", ${it.replaceFirstChar(Char::lowercase)}" } ?: "")) }
        append("Angka dari sensor jam, bukan alat medis.")
    }

    // ---------------- ekspor ----------------
    // Titik koma dan koma desimal: susunan yang langsung terbuka rapi di Excel berbahasa Indonesia.
    private const val BOM = "\uFEFF"
    private fun baris(vararg x: Any?) = x.joinToString(";") { if (it is Double) String.format(Locale.GERMANY, "%.2f", it) else it?.toString().orEmpty() } + "\r\n"
    private val WAKTU = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private fun waktu(t: Long, z: ZoneId) = Instant.ofEpochSecond(t).atZone(z).format(WAKTU)

    fun csvHarian(hari: List<HariSehat>): String = buildString {
        append(BOM).append(baris("tanggal", "langkah", "detak istirahat", "detak rata-rata", "detak tertinggi", "oksigen rata-rata", "oksigen terendah", "stres", "tidur (menit)", "tidur lelap (menit)", "olahraga (menit)", "beban latihan"))
        hari.filter { it.terisi }.forEach { append(baris(it.tanggal, it.langkah, it.detakIstirahat, it.detakRata, it.detakMaks, it.spo2Rata, it.spo2Min, it.stres, it.tidurMenit, it.lelapMenit, it.olahragaMenit, it.beban)) }
    }

    fun csvOlahraga(l: List<Lari>, z: ZoneId = ZoneId.systemDefault(), hasil: (Lari) -> HasilLatihan?): String = buildString {
        append(BOM).append(baris("mulai", "jenis", "direkam oleh", "jarak (km)", "durasi (menit)", "langkah", "kalori", "detak rata-rata", "detak tertinggi", "zona 1 (menit)", "zona 2 (menit)", "zona 3 (menit)", "zona 4 (menit)", "zona 5 (menit)", "beban"))
        l.forEach { x ->
            val h = hasil(x)
            append(baris(waktu(x.mulai, z), x.jenis, if (x.sumber == "jam") "jam" else "HP", x.jarakM / 1000, x.durasi / 60.0, x.langkah.takeIf { it > 0 }, x.kalori.takeIf { it > 0 }, x.detakRata.takeIf { it > 0 }, x.detakMaks.takeIf { it > 0 },
                *(0..4).map { h?.menitZona?.get(it) }.toTypedArray(), h?.beban))
        }
    }

    fun csvMenit(m: List<Menit>, z: ZoneId = ZoneId.systemDefault()): String = buildString {
        append(BOM).append(baris("waktu", "langkah", "kalori", "jarak (m)", "detak", "oksigen", "stres"))
        m.filter { it.langkah > 0 || it.detak != null || it.spo2 != null || it.stres != null }.forEach { append(baris(waktu(it.waktu, z), it.langkah, it.kalori, it.jarakM, it.detak, it.spo2, it.stres)) }
    }
}

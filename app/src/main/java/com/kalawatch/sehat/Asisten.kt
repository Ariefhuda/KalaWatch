package com.kalawatch.sehat

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Ringkasan satu hari. Null = jam tidak mengukur. */
data class HariSehat(
    val tanggal: LocalDate,
    val langkah: Int = 0,
    val detakRata: Int? = null,
    /** Detak saat tidak bergerak: nilai rendah yang khas, bukan satu bacaan terendah. */
    val detakIstirahat: Int? = null,
    val detakMaks: Int? = null,
    val spo2Rata: Int? = null,
    val spo2Min: Int? = null,
    val spo2Rendah: Int = 0,
    val stres: Int? = null,
    val tidurMenit: Int? = null,
    val lelapMenit: Int? = null,
    val olahragaMenit: Int = 0,
    val detakTinggiDiam: Int = 0,
    /** Beban latihan dari detak per detik, lihat [Latihan]. */
    val beban: Int = 0,
) {
    val terisi get() = langkah > 0 || detakRata != null || tidurMenit != null || olahragaMenit > 0
}

enum class Tingkat { PERHATIAN, SARAN, BAIK, INFO }

data class Temuan(val kunci: String, val tingkat: Tingkat, val judul: String, val isi: String)

/**
 * Asisten kesehatan yang berjalan di HP tanpa internet. Isinya aturan dan perbandingan dengan
 * kebiasaan pengguna sendiri, bukan model bahasa, jadi setiap jawaban bisa ditelusuri ke angkanya.
 * Asisten tidak mendiagnosis.
 */
object Asisten {
    const val BATAS = "Angka dari jam adalah perkiraan sensor, bukan hasil alat medis, dan asisten ini tidak mendiagnosis."
    private const val MIN_KEBIASAAN = 5

    /** Cukup panjang untuk laporan dua minggu dan pencarian pola. */
    const val HARI = 61

    fun muat(g: Gudang, umur: Int = 0, sampai: LocalDate = LocalDate.now(), jumlah: Int = HARI): List<HariSehat> {
        val z = ZoneId.systemDefault()
        val lari = g.daftarLari()
        val maks = Latihan.detakMaks(umur, lari.maxOfOrNull { it.detakMaks } ?: 0)
        return (jumlah - 1L downTo 0L).map { n ->
            val d = sampai.minusDays(n)
            val a = d.atStartOfDay(z).toEpochSecond(); val b = d.plusDays(1).atStartOfDay(z).toEpochSecond()
            ringkas(d, g.menit(a, b), g.ukur(Ukur.DETAK, a, b), g.ukur(Ukur.SPO2, a, b), g.ukur(Ukur.STRES, a, b),
                g.tidurSelesaiAntara(a, b), lari.filter { it.mulai in a until b })
                .let { h -> h.copy(beban = lari.filter { it.mulai in a until b }.sumOf { Latihan.hasil(g, it, maks)?.beban ?: 0 }) }
        }
    }

    fun ringkas(
        d: LocalDate, menit: List<Menit>, detak: List<Ukur>, spo2: List<Ukur>, stres: List<Ukur>, tidur: List<Tidur>, lari: List<Lari>,
    ): HariSehat {
        val gerak = menit.filter { it.langkah > 0 }.map { it.waktu / 60 }.toSet()
        // Diam = tidak melangkah dan tidak berolahraga selama 10 menit terakhir.
        fun diam(t: Long) = (0L..10L).none { t / 60 - it in gerak } && lari.none { t in it.mulai..(it.selesai + 600) }
        val semuaDetak = (menit.mapNotNull { m -> m.detak?.let { m.waktu to it } } + detak.map { it.waktu to it.nilai }).filter { it.second in 25..230 }
        val saatDiam = semuaDetak.filter { diam(it.first) }.map { it.second }.sorted()
        val oksigen = (menit.mapNotNull { it.spo2 } + spo2.map { it.nilai }).filter { it in 60..100 }
        val tegang = (menit.mapNotNull { it.stres } + stres.map { it.nilai }).filter { it in 1..100 }
        val total = tidur.sumOf { it.total }
        return HariSehat(
            tanggal = d, langkah = menit.sumOf { it.langkah },
            detakRata = semuaDetak.map { it.second }.rata(),
            detakIstirahat = saatDiam.takeIf { it.size >= 5 }?.let { it[it.size / 10] },
            detakMaks = semuaDetak.maxOfOrNull { it.second },
            spo2Rata = oksigen.rata(), spo2Min = oksigen.minOrNull(), spo2Rendah = oksigen.count { it < 90 },
            stres = tegang.rata(),
            tidurMenit = total.takeIf { it > 0 }, lelapMenit = tidur.sumOf { it.lelap }.takeIf { it > 0 },
            olahragaMenit = (lari.sumOf { it.durasi } / 60).toInt(),
            detakTinggiDiam = saatDiam.count { it > 110 },
        )
    }

    private fun List<Int>.rata(): Int? = if (isEmpty()) null else average().roundToInt()

    /** @param hari urut lama ke baru; yang terakhir adalah hari yang dinilai. */
    fun nilai(hari: List<HariSehat>, target: Int, jamSekarang: Int = 23): List<Temuan> {
        val kini = hari.lastOrNull() ?: return emptyList()
        val lalu = hari.dropLast(1).takeLast(14)
        val out = ArrayList<Temuan>()
        fun tambah(k: String, t: Tingkat, j: String, i: String) { out += Temuan(k, t, j, i) }

        kini.spo2Min?.let { min ->
            when {
                kini.spo2Rendah >= 2 -> tambah("spo2", Tingkat.PERHATIAN, "Oksigen darah beberapa kali di bawah 90%",
                    "Terendah $min%, rata-rata ${kini.spo2Rata}%. Ukur ulang sambil duduk diam, jam terpasang pas, tangan hangat. Kalau hasilnya tetap di bawah 90%, hubungi tenaga kesehatan. Kalau disertai sesak atau nyeri dada, cari pertolongan sekarang.")
                min < 90 -> tambah("spo2", Tingkat.SARAN, "Ada satu bacaan oksigen rendah, $min%",
                    "Satu bacaan rendah sering karena jam longgar atau tangan bergerak. Ukur ulang sambil diam.")
                (kini.spo2Rata ?: 100) < 95 -> tambah("spo2", Tingkat.SARAN, "Oksigen darah rata-rata ${kini.spo2Rata}%",
                    "Umumnya 95 sampai 100%. Coba ukur lagi sambil diam. Kalau terus begini beberapa hari, tanyakan ke tenaga kesehatan.")
                else -> tambah("spo2", Tingkat.BAIK, "Oksigen darah wajar, rata-rata ${kini.spo2Rata}%", "Terendah hari ini $min%.")
            }
        }

        if (kini.detakTinggiDiam >= 3) tambah("detak_tinggi", Tingkat.PERHATIAN, "Detak di atas 110 saat kamu diam",
            "Tercatat ${kini.detakTinggiDiam} kali tanpa langkah atau olahraga. Kafein, demam, cemas, dan kurang minum bisa jadi sebabnya. Kalau berlanjut saat istirahat, periksakan. Kalau disertai nyeri dada, sesak, atau mau pingsan, cari pertolongan sekarang.")

        val biasa = lalu.mapNotNull { it.detakIstirahat }
        kini.detakIstirahat?.let { d ->
            if (biasa.size < MIN_KEBIASAAN) tambah("detak", Tingkat.INFO, "Detak istirahat sekitar $d bpm",
                "Butuh $MIN_KEBIASAAN hari data untuk tahu angka biasamu. Baru ada ${biasa.size}.")
            else {
                val b = biasa.average().roundToInt()
                when {
                    d >= b + 8 -> tambah("detak", Tingkat.SARAN, "Detak istirahat naik ${d - b} dari biasanya",
                        "Hari ini $d bpm, biasanya $b. Ini sering terjadi setelah kurang tidur, latihan berat, atau saat badan mulai sakit. Pilih hari yang ringan.")
                    d <= b - 8 -> tambah("detak", Tingkat.INFO, "Detak istirahat lebih rendah dari biasanya", "Hari ini $d bpm, biasanya $b.")
                    else -> tambah("detak", Tingkat.BAIK, "Detak istirahat stabil, $d bpm", "Biasanya $b bpm.")
                }
            }
        }

        kini.tidurMenit?.let { t ->
            val rata = (lalu.takeLast(6).mapNotNull { it.tidurMenit } + t).average().roundToInt()
            when {
                t < 360 -> tambah("tidur", Tingkat.SARAN, "Tidurmu cuma ${durasi(t)}", "Orang dewasa disarankan tidur minimal 7 jam. Rata-rata terakhirmu ${durasi(rata)}.")
                t < 420 -> tambah("tidur", Tingkat.INFO, "Tidur ${durasi(t)}, sedikit di bawah 7 jam", "Rata-rata terakhirmu ${durasi(rata)}.")
                else -> tambah("tidur", Tingkat.BAIK, "Tidur cukup, ${durasi(t)}", kini.lelapMenit?.let { "Tidur lelap ${durasi(it)}." } ?: "Rata-rata terakhirmu ${durasi(rata)}.")
            }
        }

        kini.stres?.let { s ->
            if (s >= 60) tambah("stres", Tingkat.SARAN, "Stres rata-rata $s dari 100", "Coba berhenti sebentar dan tarik napas pelan beberapa menit. Angka ini dihitung dari variasi detak, jadi olahraga dan kafein ikut menaikkannya.")
            else tambah("stres", Tingkat.BAIK, "Stres rendah sampai sedang, rata-rata $s", "Skalanya 1 sampai 100.")
        }

        when {
            kini.langkah >= target -> tambah("langkah", Tingkat.BAIK, "Target langkah tercapai", "${ribu(kini.langkah)} dari ${ribu(target)} langkah.")
            jamSekarang >= 17 && kini.langkah < target / 2 -> tambah("langkah", Tingkat.SARAN, "Masih kurang ${ribu(target - kini.langkah)} langkah",
                "Jalan santai 15 menit kira-kira menambah 1.500 langkah.")
            else -> tambah("langkah", Tingkat.INFO, "${ribu(kini.langkah)} dari ${ribu(target)} langkah", "Masih ada waktu sampai malam.".takeIf { jamSekarang < 20 } ?: "Kurang ${ribu(target - kini.langkah)} lagi.")
        }

        val olahraga = hari.takeLast(7).sumOf { it.olahragaMenit }
        if (olahraga >= 150) tambah("olahraga", Tingkat.BAIK, "Olahraga $olahraga menit dalam 7 hari", "Sudah melewati anjuran WHO, 150 menit seminggu untuk intensitas sedang.")
        else tambah("olahraga", Tingkat.INFO, "Olahraga $olahraga menit dalam 7 hari", "Anjuran WHO 150 menit seminggu untuk intensitas sedang, atau 75 menit kalau berat.")
        return out.sortedBy { it.tingkat.ordinal }
    }

    private val DARURAT = listOf("nyeri dada", "sakit dada", "dada sakit", "dada nyeri", "sesak", "susah napas", "sulit napas", "pingsan", "bunuh diri", "lumpuh", "pelo", "kejang")

    /** Jawaban atas pertanyaan bebas, dicocokkan lewat kata kunci. */
    fun jawab(tanya: String, hari: List<HariSehat>, target: Int, jamSekarang: Int = 23): String {
        val q = tanya.lowercase()
        if (DARURAT.any { it in q }) return "Itu gejala yang tidak boleh dinilai dari jam. Kalau sedang terjadi, hubungi 119 atau ke IGD sekarang, walaupun angka di jam terlihat normal."
        val t = nilai(hari, target, jamSekarang)
        fun ada(vararg k: String) = k.any { it in q }
        fun dari(vararg k: String, kosong: String) = t.filter { it.kunci in k }.joinToString("\n\n") { "${it.judul}. ${it.isi}" }.ifBlank { kosong }
        val nyala = "Nyalakan di tab Jam, Pemantauan kesehatan."
        return when {
            ada("siap", "kesiapan", "pulih", "capek", "lelah") -> Kesiapan.hitung(hari)?.let { k -> "Kesiapanmu ${k.skor} dari 100. ${k.saran}\n\n" + k.bagian.joinToString("\n") { "${it.nama}: ${it.nilai} (${it.ket})" } + if (k.kurang.isEmpty()) "" else "\n\nBelum ada data: ${k.kurang.joinToString(", ")}." }
                ?: "Belum bisa dihitung. Pakai jamnya waktu tidur, lalu sinkron setelah bangun."
            ada("pola", "hubungan", "pengaruh", "kebiasaan") -> PencariPola.cari(hari).joinToString("\n\n") { "${it.judul}. ${it.isi}" }
                .ifBlank { "Belum ada pola yang cukup jelas. Butuh minimal ${PencariPola.MIN_HARI} hari data tidur dan detak, dan baru ada ${PencariPola.hariTerkumpul(hari)}." }
            ada("minggu", "laporan") -> Laporan.susun(hari)?.let(Laporan::teks) ?: "Belum ada data minggu ini."
            ada("oksigen", "spo2", "saturasi") -> dari("spo2", kosong = "Belum ada data oksigen darah hari ini. Ukur dari jam, lalu sinkron.")
            ada("tidur", "begadang", "ngantuk", "lelap") -> dari("tidur", kosong = "Belum ada data tidur untuk hari ini. Pakai jamnya waktu tidur, lalu sinkron setelah bangun.")
            ada("stres", "cemas", "tegang") -> dari("stres", kosong = "Belum ada data stres hari ini. $nyala")
            ada("detak", "jantung", "bpm", "nadi") -> dari("detak_tinggi", "detak", kosong = hari.lastOrNull()?.detakRata?.let { "Rata-rata detakmu hari ini $it bpm. Data saat diam belum cukup untuk menghitung detak istirahat." } ?: "Belum ada data detak hari ini. $nyala")
            ada("lari", "olahraga", "latihan", "sepeda", "gym") -> {
                val b = t.firstOrNull { it.kunci == "detak" && it.tingkat == Tingkat.SARAN }; val k = t.firstOrNull { it.kunci == "tidur" && it.tingkat == Tingkat.SARAN }
                val awas = t.any { it.tingkat == Tingkat.PERHATIAN }
                dari("olahraga", kosong = "") + "\n\n" + when {
                    awas -> "Tunda dulu olahraga berat, karena ada angka yang perlu dicek hari ini."
                    b != null || k != null -> "Untuk hari ini pilih yang ringan: " + listOfNotNull(b?.judul, k?.judul).joinToString(" dan ") { it.replaceFirstChar(Char::lowercase) } + "."
                    // Detak istirahat baru berarti kalau sudah ada kebiasaan untuk dibandingkan.
                    hari.lastOrNull()?.tidurMenit == null && (hari.lastOrNull()?.detakIstirahat == null || hari.dropLast(1).count { it.detakIstirahat != null } < MIN_KEBIASAAN) ->
                        "Data tidur atau pembanding detak istirahatmu belum cukup, jadi aku belum bisa menilai kesiapanmu. Ikuti rasa badanmu."
                    else -> "Dari data yang ada, tidak terlihat alasan untuk menahan diri hari ini."
                }
            }
            ada("langkah", "jalan", "gerak") -> dari("langkah", kosong = "Belum ada langkah hari ini.")
            ada("sehat", "kondisi", "kabar", "hari ini", "gimana", "bagaimana", "rangkum", "ringkas") ->
                t.take(4).joinToString("\n\n") { "${it.judul}. ${it.isi}" }.ifBlank { "Belum ada data untuk dinilai." }
            else -> "Aku cuma bisa menjawab dari data jam: kesiapan, detak, oksigen darah, tidur, stres, langkah, olahraga, pola, dan laporan mingguan. Untuk pertanyaan lain, pakai tombol bagikan ke aplikasi AI."
        }
    }

    /** Teks untuk ditempel ke aplikasi AI pilihan pengguna. Tanpa nama, lokasi, atau alamat jam. */
    fun ringkasanTeks(hari: List<HariSehat>, target: Int): String = buildString {
        appendLine("Ini ringkasan data smartwatch saya. Jelaskan polanya dengan bahasa sederhana, beri saran yang masuk akal, dan sebutkan kapan saya perlu ke dokter. Jangan mendiagnosis.")
        appendLine("Target langkah harian: $target. Angka berasal dari sensor jam. Tanda - berarti tidak ada data.")
        appendLine()
        appendLine("tanggal | langkah | detak istirahat | detak rata | detak maks | SpO2 rata | SpO2 min | stres | tidur (menit) | olahraga (menit) | beban latihan")
        hari.takeLast(14).filter { it.terisi }.forEach { h ->
            appendLine(listOf(h.tanggal, h.langkah, h.detakIstirahat, h.detakRata, h.detakMaks, h.spo2Rata, h.spo2Min, h.stres, h.tidurMenit, h.olahragaMenit, h.beban).joinToString(" | ") { it?.toString() ?: "-" })
        }
    }

    internal fun ribu(n: Int) = "%,d".format(java.util.Locale.ROOT, n).replace(',', '.')
    internal fun durasi(m: Int) = if (m % 60 == 0) "${m / 60} jam" else "${m / 60} jam ${m % 60} mnt"
}

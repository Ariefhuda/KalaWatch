package com.kalawatch.sehat

import kotlin.math.roundToInt

data class Bagian(val nama: String, val nilai: Int, val ket: String)

data class Kesiapan(val skor: Int, val judul: String, val saran: String, val bagian: List<Bagian>, val kurang: List<String>) {
    companion object {
        const val PENJELASAN = "Rumus buatan Kala: tidur 45%, detak istirahat 35%, beban latihan 20%. Bagian tanpa datanya dilewati. Ini petunjuk, bukan ukuran medis."
        private const val MIN_KEBIASAAN = 5

        /** @param hari urut lama ke baru. Null kalau tidur dan pembanding detak istirahat sama-sama belum ada. */
        fun hitung(hari: List<HariSehat>): Kesiapan? {
            val kini = hari.lastOrNull() ?: return null
            val lalu = hari.dropLast(1).takeLast(30)
            val bagian = ArrayList<Pair<Int, Bagian>>(); val kurang = ArrayList<String>()

            val t = kini.tidurMenit
            if (t != null) {
                val lama = lalu.takeLast(3).mapNotNull { it.tidurMenit }
                fun nilai(m: Int) = ((m - 240) / 2.4).coerceIn(0.0, 100.0)
                val n = if (lama.isEmpty()) nilai(t) else nilai(t) * 0.7 + lama.map(::nilai).average() * 0.3
                bagian += 45 to Bagian("Tidur", n.roundToInt(), Asisten.durasi(t))
            } else kurang += "tidur semalam"

            val biasa = lalu.mapNotNull { it.detakIstirahat }
            val d = kini.detakIstirahat
            if (d != null && biasa.size >= MIN_KEBIASAAN) {
                val b = biasa.average()
                bagian += 35 to Bagian("Detak istirahat", (100 - (d - b) * 10).coerceIn(0.0, 100.0).roundToInt(), "$d bpm, biasanya ${b.roundToInt()}")
            } else kurang += if (d == null) "detak saat istirahat hari ini" else "pembanding detak istirahat (${biasa.size} dari $MIN_KEBIASAAN hari)"

            if (bagian.isEmpty()) return null
            val kemarin = lalu.lastOrNull()?.beban ?: 0; val lusa = lalu.dropLast(1).lastOrNull()?.beban ?: 0
            bagian += 20 to Bagian("Beban latihan", (100 - (kemarin + lusa * 0.5) / 2.5).coerceIn(0.0, 100.0).roundToInt(), if (kemarin + lusa == 0) "Dua hari terakhir istirahat" else "Kemarin $kemarin, sebelumnya $lusa")

            val skor = (bagian.sumOf { it.first * it.second.nilai } / bagian.sumOf { it.first }.toDouble()).roundToInt()
            val awas = kini.spo2Rendah >= 2 || kini.detakTinggiDiam >= 3
            val (judul, saran) = when {
                awas -> "Cek dulu kondisimu" to "Ada angka yang perlu dicek hari ini, jadi tunda olahraga berat."
                skor >= 75 -> "Siap" to "Badanmu terlihat pulih. Latihan berat boleh kalau memang rencananya begitu."
                skor >= 50 -> "Cukup" to "Latihan sedang masih cocok. Simpan yang berat untuk besok."
                else -> "Perlu istirahat" to "Pilih jalan santai atau istirahat, dan usahakan tidur lebih awal."
            }
            return Kesiapan(skor, judul, saran, bagian.map { it.second }, kurang)
        }
    }
}

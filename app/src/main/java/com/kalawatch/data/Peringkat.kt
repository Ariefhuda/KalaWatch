package com.kalawatch.data

import com.kalawatch.geo.LatLon
import com.kalawatch.geo.jarak
import java.text.Normalizer
import kotlin.math.ln

/** Mencocokkan dan mengurutkan tempat. Tanpa kode Android dan internet supaya bisa diuji. */
object Peringkat {
    /** Batas "di sekitar sini": satu kota beserta pinggirannya. */
    const val DEKAT_M = 60_000.0

    /** Penyeragaman kata; dijalankan untuk puluhan ribu nama, jadi kata tunggal lewat peta, bukan regex. */
    private val KATA = mapOf(
        "jl" to "jalan", "jln" to "jalan", "gg" to "gang", "rsu" to "rs", "rsup" to "rs", "rsud" to "rs", "rsia" to "rs", "mesjid" to "masjid", "haji" to "h",
        "setiabudi" to "setia budi", "coffee" to "kopi", "coffe" to "kopi", "cafe" to "kafe", "pertamina" to "spbu", "indomart" to "indomaret",
        "plasa" to "plaza", "center" to "centre", "univ" to "universitas",
    )
    private val FRASA = listOf(
        "rumah sakit umum pusat" to "rs", "rumah sakit umum daerah" to "rs", "rumah sakit umum" to "rs", "rumah sakit" to "rs",
        "sm raja" to "sisingamangaraja", "rumah makan" to "rm", "pom bensin" to "spbu", "kuala namu" to "kualanamu",
    )
    /** Singkatan yang lazim diketik. Hanya berlaku untuk kata pencarian. */
    private val SINGKATAN = mapOf(
        "usu" to "universitas sumatera utara", "unimed" to "universitas negeri medan", "umsu" to "universitas muhammadiyah sumatera utara",
        "uinsu" to "universitas islam negeri sumatera utara", "polmed" to "politeknik negeri medan", "kno" to "bandara kualanamu",
    )
    private val AKSEN = Regex("\\p{Mn}+")

    fun baku(s: String): String {
        var t = s.lowercase()
        if (t.any { it.code > 127 }) t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(AKSEN, "")
        val b = StringBuilder(t.length)
        for (c in t) if (c.isLetterOrDigit()) b.append(c) else if (c != '\'' && b.isNotEmpty() && b.last() != ' ') b.append(' ')
        t = b.trim().split(' ').joinToString(" ") { KATA[it] ?: it }
        if (' ' in t) for ((dari, ke) in FRASA) if (dari in t) t = " $t ".replace(" $dari ", " $ke ").trim()
        return t
    }

    /** Beberapa bentuk pencarian: yang diketik, dan kepanjangannya kalau ada. */
    fun bentuk(kata: String): List<List<String>> {
        val asli = baku(kata).split(' ').filter { it.isNotEmpty() }
        val panjang = asli.flatMap { (SINGKATAN[it] ?: it).split(' ') }
        return listOf(asli, panjang).filter { it.isNotEmpty() }.distinct()
    }

    /** Kata yang diserahkan ke mesin cari luar. */
    fun panjangkan(kata: String): String = kata.trim().split(Regex("\\s+")).joinToString(" ") { SINGKATAN[it.lowercase()] ?: it }

    /** Salah ketik satu huruf (ganti, kurang, atau lebih). */
    internal fun mirip(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        val sa = a.substring(i); val sb = b.substring(i)
        return when {
            sa.length == sb.length -> sa.drop(1) == sb.drop(1) || sa.length >= 2 && sa[0] == sb[1] && sa[1] == sb[0] && sa.drop(2) == sb.drop(2)
            sa.length > sb.length -> sa.drop(1) == sb
            else -> sb.drop(1) == sa
        }
    }

    /** 0 = tidak cocok; makin besar makin cocok (sekitar 1,5 kalau namanya persis). */
    fun cocok(cari: List<String>, nama: List<String>, tambahan: String, alamat: String): Double {
        if (cari.isEmpty()) return 0.0
        var jumlah = 0.0; var luput = 0; var diNama = 0
        for (k in cari) {
            var n = 0.0
            for (t in nama) {
                n = maxOf(n, when {
                    t == k -> 1.0
                    k.length >= 2 && t.startsWith(k) -> 0.85
                    k.length >= 5 && t.length >= 4 && mirip(k, t) -> 0.6
                    else -> 0.0
                })
                if (n == 1.0) break
            }
            if (n > 0) diNama++
            else if (k.length >= 3) n = when { tambahan.contains(k) -> 0.6; alamat.contains(k) -> 0.45; else -> 0.0 }
            if (n == 0.0) luput++
            jumlah += n
        }
        // Kalimat panjang boleh meleset satu kata; pencarian pendek harus cocok semua.
        if (luput > (if (cari.size >= 4) 1 else 0) || diNama == 0 && luput > 0) return 0.0
        val urut = if (nama.size >= cari.size && cari.indices.all { nama[it].startsWith(cari[it]) }) 0.12 else 0.0
        return jumlah / cari.size + 0.38 * minOf(1.0, diNama.toDouble() / nama.size.coerceAtLeast(1)) + urut
    }

    private fun bonus(t: Tempat) = when (t.jenis) {
        "Mal", "Kampus", "Rumah sakit", "Bandara" -> 0.12
        "Jalan" -> 0.06
        else -> 0.0
    }

    fun nilai(cocok: Double, t: Tempat, dekat: LatLon?): Double {
        val km = if (dekat == null) 0.0 else jarak(t.lokasi, dekat) / 1000
        return cocok + bonus(t) + 0.4 * t.yakin - 0.17 * ln(1 + km)
    }

    private fun inti(nama: String) = baku(nama).split(' ').filter { it !in setOf("rs", "h", "dr", "medan") }.joinToString(" ")

    private fun sama(a: Tempat, b: Tempat): Boolean {
        if (a.jenis == "Rumah sakit" && b.jenis == a.jenis && inti(a.nama).let { it.isNotEmpty() && it == inti(b.nama) }) return jarak(a.lokasi, b.lokasi) < 20_000
        if (baku(a.nama) != baku(b.nama)) return false
        // Satu jalan panjang tercatat sebagai banyak ruas.
        return jarak(a.lokasi, b.lokasi) < when {
            a.jenis != b.jenis -> 400.0
            a.jenis == "Jalan" -> 8_000.0
            // Kampus dan mal luas; sumber yang berbeda menaruh titiknya di gerbang yang berbeda.
            a.jenis == "Kampus" || a.jenis == "Mal" -> 4_000.0
            else -> 400.0
        }
    }

    /**
     * Gabungkan hasil [osm] dan [luring]. Tempat yang sama diambil titiknya dari OpenStreetMap, karena dipetakan tangan.
     * Yang jauh hanya muncul kalau tidak ada yang dekat.
     */
    fun gabung(kata: String, osm: List<Tempat>, luring: List<Tempat>, dekat: LatLon?, maks: Int = 20): List<Tempat> {
        val b = bentuk(kata)
        fun skor(t: Tempat): Double {
            val nama = baku(t.nama).split(' ')
            val c = b.maxOfOrNull { cocok(it, nama, baku(t.jenis), baku(t.alamat)) } ?: 0.0
            return if (c <= 0) -9.0 else nilai(c, t, dekat)
        }
        val calon = (osm + luring).map { it to skor(it) }
        val tepat = calon.filter { it.second > -9 }
        // Mesin luar kadang mengenali nama lain; kalau tidak ada yang cocok hurufnya, urutannya dipercaya.
        val dipakai = (if (tepat.isNotEmpty()) tepat.sortedByDescending { it.second } else calon).map { it.first }
        val sekitar = if (dekat == null) dipakai else dipakai.filter { jarak(it.lokasi, dekat) < DEKAT_M }
        val hasil = ArrayList<Tempat>()
        for (t in sekitar.ifEmpty { dipakai.take(6) }) {
            if (hasil.none { sama(it, t) }) hasil += osm.firstOrNull { sama(it, t) } ?: t
            if (hasil.size >= maks) break
        }
        // Mencari kota lain ("Berastagi", "Jakarta") tetap harus bisa walau ada toko bernama sama di dekat sini.
        if (sekitar.isNotEmpty()) dipakai.filter { it !in sekitar && it.jenis == "Wilayah" && baku(it.nama) == baku(kata) }.take(2).forEach { t ->
            if (hasil.none { sama(it, t) }) hasil.add(minOf(1, hasil.size), t)
        }
        return hasil
    }

    fun terdekat(osm: List<Tempat>, luring: List<Tempat>, dekat: LatLon, maks: Int = 30): List<Tempat> {
        val hasil = ArrayList<Tempat>()
        for (t in osm + luring) if (hasil.none { sama(it, t) || jarak(it.lokasi, t.lokasi) < 40 && t.kelompok in "fj" && it.kelompok == t.kelompok }) hasil += t
        return hasil.sortedBy { jarak(it.lokasi, dekat) }.take(maks)
    }
}

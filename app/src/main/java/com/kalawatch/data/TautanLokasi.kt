package com.kalawatch.data

import com.kalawatch.geo.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.net.URLDecoder

/** Mengubah lokasi yang dibagikan (Google Maps, WhatsApp, geo:, atau koordinat biasa) menjadi titik di peta. */
object TautanLokasi {
    sealed interface Hasil
    data class Titik(val lokasi: LatLon, val nama: String?) : Hasil
    /** Tautan pendek: isinya baru ketahuan setelah dibuka. */
    data class Buka(val url: String) : Hasil
    /** Hanya nama tempat; perlu dicari. */
    data class Cari(val kata: String, val sekitar: LatLon? = null) : Hasil

    private const val A = """(-?\d{1,3}\.\d+)"""
    private const val PISAH = """\s*(?:,|%2C)\s*(?:\+|%20)*"""
    private val TEMPAT = Regex("""!3d$A!4d$A""")
    private val PARAM = Regex("""[?&](?:q|query|ll|sll|destination|daddr|center|mlat)=(?:loc:)?$A$PISAH$A""", RegexOption.IGNORE_CASE)
    private val CARI = Regex("""/(?:search|place|dir)/(?:[^?]*/)?$A$PISAH$A""")
    private val KAMERA = Regex("""@$A,$A""")
    private val POLOS = Regex("""(?<![\d.])$A\s*,\s*$A(?![\d.])""")
    private val GEO = Regex("""^geo:(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val URL = Regex("""https?://[^\s<>"]+""")
    private val NAMA_TEMPAT = Regex("""/maps/place/([^/@?]+)""")
    /** Nomor tempat Google; bagian depannya sel S2, yaitu perkiraan letaknya. */
    private val NOMOR = Regex("""(?:!1s|ftid=)0x([0-9a-f]{14,16})(?::|%3A)0x""", RegexOption.IGNORE_CASE)
    private val KATA = Regex("""[?&](?:q|query|destination|daddr)=([^&]+)""", RegexOption.IGNORE_CASE)

    /** Hanya situs peta yang dikenal yang pernah dibuka, bukan sembarang tautan. */
    fun dikenal(url: String): Boolean {
        val host = runCatching { URI(url.substringBefore('?')).host }.getOrNull()?.lowercase() ?: return false
        return host == "goo.gl" || host.endsWith(".goo.gl") || host == "g.co" ||
            Regex("""(^|\.)google\.(com|co\.[a-z]{2}|[a-z]{2,3}|com\.[a-z]{2})$""").containsMatchIn(host)
    }

    private fun urai(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun titik(m: MatchResult?): LatLon? {
        val a = m?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val b = m.groupValues[2].toDoubleOrNull() ?: return null
        return if (a in -90.0..90.0 && b in -180.0..180.0 && (a != 0.0 || b != 0.0)) LatLon(a, b) else null
    }

    fun baca(teks: String): Hasil? {
        val t = teks.trim()
        if (t.isEmpty()) return null
        if (t.startsWith("geo:", true) || t.startsWith("google.navigation:", true)) {
            val q = Regex("""[?&:]q=([^&]+)""").find(t)?.groupValues?.get(1)?.let(::urai)?.trim()
            val label = q?.let { Regex("""\(([^)]+)\)\s*$""").find(it)?.groupValues?.get(1) }
            q?.let { titik(POLOS.find(it)) }?.let { return Titik(it, label) }
            titik(GEO.find(t))?.let { return Titik(it, label ?: q) }
            return q?.takeIf { it.isNotBlank() }?.let { Cari(it) }
        }
        val url = URL.find(t)?.value?.trimEnd('.', ',', ')')
        if (url != null) {
            dariUrl(url)?.let { return it }
            if (dikenal(url)) return Buka(url)
            return titik(POLOS.find(t.replace(url, " ")))?.let { Titik(it, null) }
        }
        return titik(POLOS.find(t))?.let { Titik(it, null) }
    }

    /** Titik tempat (!3d!4d) paling tepat; "@" hanya posisi kamera peta, jadi dipakai terakhir. */
    fun dariUrl(url: String): Hasil? {
        val nama = NAMA_TEMPAT.find(url)?.groupValues?.get(1)?.let { urai(it) }?.takeIf { !POLOS.containsMatchIn(it) }
        for (u in listOf(url, urai(url))) {
            // Pada tautan rute, tujuan ada di pasangan terakhir.
            titik(TEMPAT.findAll(u).lastOrNull())?.let { return Titik(it, nama) }
            titik(PARAM.find(u))?.let { return Titik(it, nama) }
            titik(CARI.find(u))?.let { return Titik(it, nama) }
        }
        if (nama != null) { return titik(KAMERA.find(url))?.let { Titik(it, nama) } ?: Cari(nama, sel(url)) }
        titik(KAMERA.find(url))?.let { return Titik(it, null) }
        val kata = KATA.find(url)?.groupValues?.get(1)?.let { urai(it) }
        return if (kata != null && dikenal(url) && kata.length > 2 && !kata.startsWith("http")) Cari(kata, sel(url)) else null
    }

    private fun sel(url: String) = NOMOR.find(url)?.groupValues?.get(1)?.toULongOrNull(16)?.toLong()?.takeIf { it > 0 }?.let(::dariS2)

    /** Titik tengah sel S2. Untuk sebagian tempat Google melesetnya bisa beberapa kilometer, jadi hanya dipakai menyaring hasil pencarian. */
    internal fun dariS2(id: Long): LatLon {
        val muka = (id ushr 61).toInt(); var o = muka and 1; var i = 0; var j = 0
        for (k in 0 until 30) {
            val p = ((id ushr (59 - 2 * k)) and 3).toInt()
            val ij = S2_IJ[o][p]; i = i * 2 + (ij shr 1); j = j * 2 + (ij and 1); o = o xor S2_PUTAR[p]
        }
        fun uv(n: Int): Double { val s = (n + 0.5) / (1 shl 30); return if (s >= 0.5) (4 * s * s - 1) / 3 else (1 - 4 * (1 - s) * (1 - s)) / 3 }
        val u = uv(i); val v = uv(j)
        val (x, y, z) = when (muka) { 0 -> Triple(1.0, u, v); 1 -> Triple(-u, 1.0, v); 2 -> Triple(-u, -v, 1.0); 3 -> Triple(-1.0, -v, -u); 4 -> Triple(v, -1.0, -u); else -> Triple(v, u, -1.0) }
        return LatLon(Math.toDegrees(Math.atan2(z, Math.hypot(x, y))), Math.toDegrees(Math.atan2(y, x)))
    }
    private val S2_IJ = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(0, 2, 3, 1), intArrayOf(3, 2, 0, 1), intArrayOf(3, 1, 0, 2))
    private val S2_PUTAR = intArrayOf(1, 0, 0, 3)

    /** Hasil akhir: titik dan namanya. Melempar [IOException] dengan pesan yang bisa ditampilkan. */
    suspend fun selesaikan(teks: String, dekat: LatLon?, cari: suspend (String, LatLon?) -> List<Tempat>): Tempat {
        var h = baca(teks) ?: throw IOException("Tidak ada lokasi di teks yang dibagikan")
        if (h is Buka) h = withContext(Dispatchers.IO) { ikuti((h as Buka).url) }
        return when (val x = h) {
            is Titik -> Tempat(x.nama ?: namaDariTeks(teks) ?: "Lokasi yang dibagikan", "Dari tautan", x.lokasi)
            is Cari -> cariTempat(x, dekat, cari)
            is Buka -> throw IOException(TANPA_TITIK)
        }
    }

    /** Google Maps menulis nama tempat di baris pertama, tautannya di bawah. */
    internal fun namaDariTeks(teks: String): String? =
        teks.trim().lineSequence().first().trim().takeIf { l -> l.length in 3..60 && baca(l) == null && !l.contains("://") && teks.contains("://") && teks.trim().contains('\n') }

    /** Tautan yang hanya memuat "Nama, Jl. Anu No.1, Kecamatan, Kota": dicari namanya dulu, lalu jalannya. */
    internal suspend fun cariTempat(x: Cari, dekat: LatLon?, cari: suspend (String, LatLon?) -> List<Tempat>): Tempat {
        val bagian = x.kata.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val nama = bagian.firstOrNull() ?: throw IOException("Nama tempatnya kosong")
        val pusat = x.sekitar ?: dekat
        fun sah(t: Tempat) = x.sekitar == null || com.kalawatch.geo.jarak(t.lokasi, x.sekitar) < 5_000
        cari(nama, pusat).firstOrNull(::sah)?.let { return it }
        val jalan = bagian.drop(1).firstOrNull { Regex("""^(jl|jln|jalan|gg|gang)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            ?.replace(Regex("""\s+No\b.*$""", RegexOption.IGNORE_CASE), "")
        if (jalan != null) cari(jalan, pusat).firstOrNull(::sah)?.let { return it.copy(nama = nama, alamat = "Perkiraan, dari alamat $jalan") }
        throw IOException("\"$nama\" tidak ditemukan di peta. Minta pin lokasinya, atau cari nama jalannya.")
    }

    private fun ikuti(awal: String): Hasil {
        var url = awal
        val klien = RoutingClient.http.newBuilder().followRedirects(false).followSslRedirects(false).build()
        repeat(8) {
            if (!dikenal(url)) throw IOException("Tautan ini mengarah ke situs yang bukan peta")
            klien.newCall(Request.Builder().url(url.replaceFirst("http://", "https://")).build()).execute().use { r ->
                val lokasi = r.header("Location")
                if (r.code in 300..399 && lokasi != null) {
                    url = r.request.url.resolve(lokasi)?.toString() ?: throw IOException(TANPA_TITIK)
                    dariUrl(url)?.let { return it }
                } else {
                    if (!r.isSuccessful) throw IOException("Tautan tidak bisa dibuka (${r.code})")
                    val isi = r.peekBody(600_000).string()
                    titik(TEMPAT.find(isi))?.let { return Titik(it, null) }
                    titik(PARAM.find(isi.replace("&amp;", "&")))?.let { return Titik(it, null) }
                    throw IOException(TANPA_TITIK)
                }
            }
        }
        throw IOException(TANPA_TITIK)
    }

    private const val TANPA_TITIK = "Tautan ini tidak memuat titik lokasi. Lokasi langsung (live) tidak bisa dibaca; minta temanmu kirim pin biasa."
}

package com.kalawatch.data

import com.kalawatch.geo.LatLon
import com.kalawatch.geo.formatJarak
import com.kalawatch.geo.jarak
import com.kalawatch.geo.proyeksi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Garis rute dengan jarak di tiap titiknya. */
class GarisRute(val rute: Rute) {
    private val titik = rute.titik
    private val kumulatif = DoubleArray(titik.size).also { for (i in 1 until titik.size) it[i] = it[i - 1] + jarak(titik[i - 1], titik[i]) }
    val panjang = kumulatif.lastOrNull() ?: 0.0

    /** Jarak sepanjang rute ke tempat terdekat dari [p] yang letaknya masuk akal dengan [kira], atau null kalau [p] jauh dari rute. */
    fun letak(p: LatLon, kira: Double, maks: Double = 60.0): Double? {
        var nilai = Double.MAX_VALUE; var hasil: Double? = null
        for (i in 0 until titik.lastIndex) {
            val x = proyeksi(p, titik[i], titik[i + 1])
            if (x.meter > maks) continue
            val s = kumulatif[i] + x.t * (kumulatif[i + 1] - kumulatif[i])
            // Rute bisa melewati jalan yang sama dua kali; yang urutannya cocok yang dipilih.
            val n = x.meter + abs(s - kira) * 0.05
            if (n < nilai) { nilai = n; hasil = s }
        }
        return hasil
    }

    fun titikDi(s: Double): LatLon {
        val i = (1 until titik.size).firstOrNull { kumulatif[it] >= s } ?: return titik.last()
        val d = kumulatif[i] - kumulatif[i - 1]
        val t = if (d <= 0) 0.0 else ((s - kumulatif[i - 1]) / d).coerceIn(0.0, 1.0)
        return LatLon(titik[i - 1].lat + t * (titik[i].lat - titik[i - 1].lat), titik[i - 1].lon + t * (titik[i].lon - titik[i - 1].lon))
    }

    fun potong(a: Double, b: Double): List<LatLon> =
        listOf(titikDi(a)) + titik.indices.filter { kumulatif[it] > a && kumulatif[it] < b }.map { titik[it] } + titikDi(b)

    /** Nama jalan di tengah ruas [a]..[b]. */
    fun jalan(a: Double, b: Double): String {
        val total = rute.langkah.sumOf { it.jarak }.takeIf { it > 0 } ?: return ""
        val m = (a + b) / 2 * total / panjang.coerceAtLeast(1.0)
        var s = 0.0
        for (l in rute.langkah) { s += l.jarak; if (m <= s) return l.nama }
        return ""
    }
}

enum class JenisMacet { MACET, PERBAIKAN, DITUTUP, HAMBATAN }

/** Satu bagian rute yang tersendat. [mulai] dan [akhir] meter dari awal rute, [tunda] detik lebih lama dari biasanya. */
data class RuasMacet(val mulai: Double, val akhir: Double, val tunda: Int, val jenis: JenisMacet, val jalan: String, val titik: List<LatLon>) {
    val penting get() = tunda >= 60 || jenis == JenisMacet.DITUTUP
}

data class KabarMacet(val rute: Rute, val ruas: List<RuasMacet>) {
    fun diDepan(s: Double) = ruas.filter { it.akhir > s + 20 }

    /** Detik tambahan karena macet yang belum dilewati. */
    fun tunda(s: Double): Double = diDepan(s).sumOf { it.tunda * ((it.akhir - maxOf(s, it.mulai)) / (it.akhir - it.mulai).coerceAtLeast(1.0)).coerceIn(0.0, 1.0) }
}

/** "Macet 800 m lagi" dan "Jl. Gatot Subroto, tambah 4 mnt". */
fun kalimatMacet(r: RuasMacet, s: Double): Pair<String, String> {
    val apa = when (r.jenis) {
        JenisMacet.MACET -> "Macet"; JenisMacet.PERBAIKAN -> "Perbaikan jalan"
        JenisMacet.DITUTUP -> "Jalan ditutup"; JenisMacet.HAMBATAN -> "Ada hambatan"
    }
    val judul = if (r.mulai - s > 40) "$apa ${formatJarak(r.mulai - s)} lagi" else "$apa, sisa ${formatJarak((r.akhir - s).coerceAtLeast(10.0))}"
    val lama = if (r.tunda >= 30) "tambah ${(r.tunda / 60.0).roundToInt().coerceAtLeast(1)} mnt" else ""
    return judul to listOf(r.jalan, lama).filter { it.isNotBlank() }.joinToString(", ").replaceFirstChar { it.uppercase() }
}

/** Kapan jam diberi tahu: sekali untuk tiap macet, saat jaraknya tinggal sekitar dua menit. */
class AturanMacet {
    private val sudah = mutableListOf<LatLon>()

    fun periksa(k: KabarMacet, s: Double, kecepatan: Double): RuasMacet? {
        val batas = (kecepatan * 120).coerceIn(1_000.0, 3_000.0)
        val r = k.ruas.firstOrNull { it.penting && it.mulai > s && it.mulai - s <= batas && !dikenal(it) } ?: return null
        sudah += r.titik.first()
        return r
    }

    private fun dikenal(r: RuasMacet) = sudah.any { jarak(it, r.titik.first()) < 500 }
}

/** Menanyakan kemacetan di sepanjang rute yang sedang dipakai ke TomTom, dengan kunci milik pengguna. */
object MacetRute {
    class Ditolak(kode: Int) : IOException("TomTom menolak kunci ($kode)")

    /** @param dari meter dari awal rute; yang sudah dilewati tidak ditanyakan lagi. */
    suspend fun ambil(kunci: String, garis: GarisRute, dari: Double = 0.0): KabarMacet = withContext(Dispatchers.IO) {
        val t = jarangkan(garis.potong(dari.coerceIn(0.0, garis.panjang), garis.panjang))
        if (t.size < 2) return@withContext KabarMacet(garis.rute, emptyList())
        fun f(x: LatLon) = String.format(Locale.US, "%.6f,%.6f", x.lat, x.lon)
        val url = "https://api.tomtom.com/routing/1/calculateRoute/${f(t.first())}:${f(t.last())}/json" +
            "?traffic=true&travelMode=car&sectionType=traffic&reconstructionMode=track&key=${java.net.URLEncoder.encode(kunci, "UTF-8")}"
        val badan = t.joinToString(",", "{\"supportingPoints\":[", "]}") { String.format(Locale.US, "{\"latitude\":%.6f,\"longitude\":%.6f}", it.lat, it.lon) }
        RoutingClient.http.newCall(Request.Builder().url(url).post(badan.toRequestBody("application/json".toMediaType())).build()).execute().use {
            if (it.code == 401 || it.code == 403) throw Ditolak(it.code)
            if (!it.isSuccessful) throw IOException("TomTom menjawab ${it.code}")
            baca(it.body?.string().orEmpty(), garis, dari)
        }
    }

    /** Titik yang terlalu rapat dibuang supaya kirimannya kecil. */
    private fun jarangkan(t: List<LatLon>): List<LatLon> {
        val l = mutableListOf(t.first())
        for (p in t.drop(1).dropLast(1)) if (jarak(l.last(), p) >= 12) l += p
        if (jarak(l.last(), t.last()) > 1) l += t.last()
        return l
    }

    fun baca(json: String, garis: GarisRute, dari: Double = 0.0): KabarMacet {
        val r = Json.parseToJsonElement(json).jsonObject["routes"]!!.jsonArray.first().jsonObject
        val t = r["legs"]!!.jsonArray.flatMap { it.jsonObject["points"]!!.jsonArray }.map { LatLon(it.angka("latitude")!!, it.angka("longitude")!!) }
        val jauh = DoubleArray(t.size); for (i in 1 until t.size) jauh[i] = jauh[i - 1] + jarak(t[i - 1], t[i])
        val ruas = r["sections"]?.jsonArray.orEmpty().filter { it.teks("sectionType") == "TRAFFIC" }.mapNotNull { x ->
            val i = x.bulat("startPointIndex") ?: return@mapNotNull null
            val j = x.bulat("endPointIndex") ?: return@mapNotNull null
            if (i !in t.indices || j !in t.indices || j <= i) return@mapNotNull null
            val a = garis.letak(t[i], dari + jauh[i]) ?: return@mapNotNull null
            val b = garis.letak(t[j], a + jauh[j] - jauh[i]) ?: return@mapNotNull null
            if (b - a < 15) return@mapNotNull null
            val jenis = when (x.teks("simpleCategory")) {
                "JAM" -> JenisMacet.MACET; "ROAD_WORK" -> JenisMacet.PERBAIKAN; "ROAD_CLOSURE" -> JenisMacet.DITUTUP; else -> JenisMacet.HAMBATAN
            }
            RuasMacet(a, b, x.bulat("delayInSeconds") ?: 0, jenis, "", emptyList())
        }.sortedBy { it.mulai }
        // Ruas sejenis yang bersambungan dijadikan satu, supaya jam tidak bergetar beberapa kali untuk satu antrean.
        val gabung = mutableListOf<RuasMacet>()
        for (x in ruas) {
            val l = gabung.lastOrNull()
            if (l != null && l.jenis == x.jenis && x.mulai - l.akhir < 200) gabung[gabung.lastIndex] = l.copy(akhir = maxOf(l.akhir, x.akhir), tunda = l.tunda + x.tunda)
            else gabung += x
        }
        return KabarMacet(garis.rute, gabung.map { it.copy(jalan = garis.jalan(it.mulai, it.akhir), titik = garis.potong(it.mulai, it.akhir)) })
    }

    private fun JsonElement.teks(k: String) = jsonObject[k]?.jsonPrimitive?.contentOrNull
    private fun JsonElement.angka(k: String) = jsonObject[k]?.jsonPrimitive?.doubleOrNull
    private fun JsonElement.bulat(k: String) = jsonObject[k]?.jsonPrimitive?.intOrNull
}

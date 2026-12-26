package com.kalawatch.data

import com.kalawatch.geo.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Pencarian tempat di OpenStreetMap.
 * - Photon (komoot) dipakai selagi mengetik: memang dibuat untuk itu dan mengutamakan yang dekat.
 * - Nominatim melarang pencarian selagi mengetik dan membatasi 1 permintaan per detik, jadi hanya dipakai
 *   saat pengguna menekan tombol cari.
 */
object GeocodeClient {
    private const val PHOTON = "https://photon.komoot.io"
    @Volatile private var terakhir = 0L

    /** Hanya perkiraan wilayah (sekitar 1 km) yang dikirim, bukan posisi persis. */
    private fun kira(d: Double) = String.format(Locale.US, "%.2f", d)

    suspend fun photon(kata: String, dekat: LatLon?): List<Tempat> {
        val url = "$PHOTON/api/".toHttpUrl().newBuilder().addQueryParameter("q", Peringkat.panjangkan(kata)).addQueryParameter("limit", "20").apply {
            if (dekat != null) {
                addQueryParameter("lat", kira(dekat.lat)); addQueryParameter("lon", kira(dekat.lon))
                addQueryParameter("zoom", "12"); addQueryParameter("location_bias_scale", "0.1")
            }
        }.build()
        return bacaPhoton(ambil(url))
    }

    suspend fun sekitar(k: Kelompok, dekat: LatLon): List<Tempat> = coroutineScope {
        k.tag.map { tag ->
            async {
                val url = "$PHOTON/reverse".toHttpUrl().newBuilder()
                    .addQueryParameter("lat", String.format(Locale.US, "%.3f", dekat.lat)).addQueryParameter("lon", String.format(Locale.US, "%.3f", dekat.lon))
                    .addQueryParameter("radius", "8").addQueryParameter("limit", "30").addQueryParameter("osm_tag", tag).build()
                runCatching { bacaPhoton(ambil(url)) }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten().filter { it.kelompok == k.kode }
    }

    /** Hanya hasil di Indonesia; "Sun Plaza" di Rumania tidak berguna di sini. */
    /** Nama jalan atau tempat di titik yang dipilih pengguna. */
    suspend fun balik(p: LatLon): String? {
        val url = "$PHOTON/reverse".toHttpUrl().newBuilder()
            .addQueryParameter("lat", String.format(Locale.US, "%.4f", p.lat)).addQueryParameter("lon", String.format(Locale.US, "%.4f", p.lon)).build()
        return bacaPhoton(ambil(url)).firstOrNull()?.nama
    }

    internal fun bacaPhoton(json: String): List<Tempat> = Json.parseToJsonElement(json).jsonObject["features"]!!.jsonArray.mapNotNull { f ->
        val p = f.jsonObject["properties"]!!.jsonObject
        fun teks(k: String) = p[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (teks("countrycode") != "ID") return@mapNotNull null
        val c = f.jsonObject["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        val (kode, jenis) = jenisOsm(teks("osm_key"), teks("osm_value"), teks("name"))
        val jalan = teks("street")?.let { s -> teks("housenumber")?.let { "$s No. $it" } ?: s }
        val nama = teks("name") ?: jenis.takeIf { it.isNotEmpty() && kode != 'l' } ?: jalan ?: return@mapNotNull null
        val alamat = listOfNotNull(jalan, teks("district") ?: teks("locality"), teks("city") ?: teks("county")).distinct().filter { it != nama }.joinToString(", ")
        Tempat(nama, alamat.ifEmpty { teks("state").orEmpty() }, LatLon(c[1].jsonPrimitive.double, c[0].jsonPrimitive.double), jenis, kode)
    }

    internal fun jenisOsm(kunci: String?, nilai: String?, nama: String?): Pair<Char, String> = when (kunci) {
        "highway" -> if (nilai == "bus_stop") 't' to "Halte" else 'l' to "Jalan"
        "amenity" -> when (nilai) {
            "restaurant", "fast_food", "food_court" -> 'm' to "Tempat makan"
            "cafe" -> 'k' to "Kafe"
            "fuel" -> 'f' to "SPBU"
            "atm" -> 'a' to "ATM"
            "bank" -> 'a' to "Bank"
            "hospital" -> 's' to "Rumah sakit"
            "clinic", "doctors" -> 's' to "Klinik"
            "pharmacy" -> 'o' to "Apotek"
            "university", "college" -> 'u' to "Kampus"
            "school", "kindergarten" -> 'u' to "Sekolah"
            "place_of_worship" -> Peringkat.baku(nama.orEmpty()).let { n ->
                when {
                    Regex("\\b(masjid|musholl?ah?|mushalla|surau|langgar|masjidil)\\b|^al |^nurul ").containsMatchIn(n) -> 'j' to "Masjid"
                    Regex("\\b(gereja|hkbp|gbkp|gki|gkps|katedral|church|paroki|gpdi|gbi)\\b").containsMatchIn(n) -> 'g' to "Gereja"
                    else -> 'l' to "Rumah ibadah"
                }
            }
            "marketplace" -> 'b' to "Pasar"
            else -> 'l' to ""
        }
        "shop" -> when (nilai) {
            "convenience" -> 'i' to "Minimarket"
            "mall", "department_store" -> 'b' to "Mal"
            "car_repair", "motorcycle_repair", "tyres" -> 'c' to "Bengkel"
            else -> 'b' to "Toko"
        }
        "tourism" -> if (nilai in setOf("hotel", "guest_house", "hostel", "motel")) 'h' to "Penginapan" else 'w' to "Wisata"
        "aeroway" -> 't' to "Bandara"
        "railway" -> 't' to "Stasiun"
        "place", "boundary" -> 'l' to "Wilayah"
        else -> 'l' to ""
    }

    /** Dipakai hanya setelah tombol cari ditekan. Terkurung di sekitar [dekat]; kalau kosong, baru seluruh Indonesia. */
    suspend fun nominatim(kata: String, dekat: LatLon?): List<Tempat> {
        val lokal = if (dekat == null) emptyList() else mintaNominatim(kata, dekat)
        return lokal.ifEmpty { mintaNominatim(kata, null) }
    }

    /** Untuk nama tempat dari tautan yang dibagikan. */
    suspend fun cari(kata: String, dekat: LatLon?): List<Tempat> {
        val a = runCatching { photon(kata, dekat) }.getOrDefault(emptyList())
        return Peringkat.gabung(kata, a + nominatim(kata, dekat), emptyList(), dekat)
    }

    private suspend fun mintaNominatim(kata: String, kurung: LatLon?): List<Tempat> {
        val tunggu = 1_100 - (System.currentTimeMillis() - terakhir)
        if (tunggu > 0) delay(tunggu)
        terakhir = System.currentTimeMillis()
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", Peringkat.panjangkan(kata)).addQueryParameter("format", "jsonv2").addQueryParameter("limit", "15")
            .addQueryParameter("accept-language", "id").addQueryParameter("countrycodes", "id").apply {
                if (kurung != null) {
                    val d = 0.45
                    addQueryParameter("viewbox", listOf(kurung.lon - d, kurung.lat + d, kurung.lon + d, kurung.lat - d).joinToString(",") { kira(it) })
                    addQueryParameter("bounded", "1")
                }
            }.build()
        return Json.parseToJsonElement(ambil(url)).jsonArray.map { bacaNominatim(it.jsonObject) }
    }

    private fun bacaNominatim(o: JsonObject): Tempat {
        fun teks(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        val lengkap = teks("display_name")
        val nama = teks("name").ifBlank { lengkap.substringBefore(',') }
        val (kode, jenis) = jenisOsm(teks("category"), teks("type"), nama)
        return Tempat(nama, lengkap.removePrefix(nama).trim(' ', ',').split(", ").take(4).joinToString(", "), LatLon(teks("lat").toDouble(), teks("lon").toDouble()), jenis, kode)
    }

    /** Permintaan yang benar-benar dibatalkan kalau pengguna lanjut mengetik. */
    private suspend fun ambil(url: HttpUrl): String {
        val respon = suspendCancellableCoroutine<Response> { l ->
            val panggil = RoutingClient.http.newCall(Request.Builder().url(url).build())
            l.invokeOnCancellation { panggil.cancel() }
            panggil.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (l.isActive) l.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) { if (l.isActive) l.resume(response) else response.close() }
            })
        }
        return withContext(Dispatchers.IO) {
            respon.use { if (!it.isSuccessful) throw IOException("Pencarian gagal (${it.code})"); it.body?.string().orEmpty() }
        }
    }
}

package com.kalawatch.data

import com.kalawatch.geo.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Penghitung rute memakai server OSRM publik FOSSGIS (gratis, data OpenStreetMap). */
object RoutingClient {
    private const val BASIS = "https://routing.openstreetmap.de"

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "KalaWatch/1.0 (Android)").build())
        }
        .build()

    /** Kode jawaban server untuk satu ubin, atau null kalau tidak terhubung. Untuk memeriksa kunci yang dimasukkan pengguna. */
    suspend fun periksaUbin(url: String): Int? = withContext(Dispatchers.IO) {
        runCatching { http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { it.code } }.getOrNull()
    }

    suspend fun rute(dari: LatLon, ke: LatLon, moda: Moda): Rute = withContext(Dispatchers.IO) {
        val koordinat = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", dari.lon, dari.lat, ke.lon, ke.lat)
        // Server FOSSGIS memakai "driving" di path untuk semua profil; profilnya dipilih lewat routed-xxx.
        val url = "$BASIS/routed-${moda.profil}/route/v1/driving/$koordinat" +
            "?overview=full&geometries=geojson&steps=true"
        val respon = http.newCall(Request.Builder().url(url).build()).execute()
        respon.use {
            if (!it.isSuccessful) throw IOException("Server rute menolak (${it.code})")
            parse(it.body?.string().orEmpty())
        }
    }

    /** Ubah jawaban JSON OSRM menjadi [Rute]. Terpisah supaya bisa diuji tanpa internet. */
    fun parse(json: String): Rute {
        val akar = Json.parseToJsonElement(json).jsonObject
        val kode = akar["code"]?.jsonPrimitive?.content
        if (kode != "Ok") throw IOException(if (kode == "NoRoute") "Rute tidak ditemukan" else "Gagal menghitung rute ($kode)")
        val r = akar["routes"]!!.jsonArray.first().jsonObject
        val titik = r["geometry"]!!.jsonObject["coordinates"]!!.jsonArray.map { it.jsonArray.keLatLon() }
        val langkah = r["legs"]!!.jsonArray.flatMap { leg ->
            leg.jsonObject["steps"]!!.jsonArray.map { s ->
                val o = s.jsonObject
                val m = o["maneuver"]!!.jsonObject
                Langkah(
                    tipe = m["type"]!!.jsonPrimitive.content,
                    modifier = m["modifier"]?.jsonPrimitive?.content,
                    keluarKe = m["exit"]?.jsonPrimitive?.int,
                    nama = namaJalan(o),
                    lokasi = m["location"]!!.jsonArray.keLatLon(),
                    jarak = o["distance"]!!.jsonPrimitive.double,
                    durasi = o["duration"]!!.jsonPrimitive.double,
                )
            }
        }
        return Rute(titik, r["distance"]!!.jsonPrimitive.double, r["duration"]!!.jsonPrimitive.double, langkah)
    }

    private fun namaJalan(o: JsonObject): String {
        val nama = o["name"]?.jsonPrimitive?.content.orEmpty()
        val ref = o["ref"]?.jsonPrimitive?.content.orEmpty()
        return nama.ifBlank { ref }
    }

    private fun JsonArray.keLatLon() = LatLon(this[1].jsonPrimitive.double, this[0].jsonPrimitive.double)
}

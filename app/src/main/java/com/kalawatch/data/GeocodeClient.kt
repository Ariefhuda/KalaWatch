package com.kalawatch.data

import com.kalawatch.geo.LatLon
import com.kalawatch.geo.formatJarak
import com.kalawatch.geo.jarak
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.util.Locale

/**
 * Pencarian tempat lewat Nominatim (OpenStreetMap). Aturan pakainya: maksimal 1 permintaan per detik,
 * jadi permintaan dijeda di sini, dan layar hanya mencari setelah pengguna berhenti mengetik.
 */
object GeocodeClient {
    private var terakhir = 0L

    private const val DEKAT_M = 60_000.0

    /** Tempat di sekitar pengguna selalu di atas; yang jauh tetap ditampilkan di bawahnya. */
    suspend fun cari(kata: String, dekat: LatLon?): List<Tempat> {
        val umum = minta(kata, dekat, hanyaDekat = false)
        if (dekat == null) return umum
        val lokal = if (umum.any { jarak(it.lokasi, dekat) < DEKAT_M }) emptyList()
            else runCatching { minta(kata, dekat, hanyaDekat = true) }.getOrDefault(emptyList())
        return urutkan(lokal + umum, dekat).map { it.copy(alamat = "${formatJarak(jarak(it.lokasi, dekat))}, ${it.alamat}") }
    }

    internal fun urutkan(semua: List<Tempat>, dekat: LatLon): List<Tempat> =
        semua.distinctBy { it.lokasi }.sortedBy { if (jarak(it.lokasi, dekat) < DEKAT_M) 0 else 1 }.take(8)

    private suspend fun minta(kata: String, dekat: LatLon?, hanyaDekat: Boolean): List<Tempat> = withContext(Dispatchers.IO) {
        val tunggu = 1_100 - (System.currentTimeMillis() - terakhir)
        if (tunggu > 0) delay(tunggu)
        terakhir = System.currentTimeMillis()

        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", kata)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("limit", "8")
            .addQueryParameter("accept-language", "id")
            .apply {
                // Utamakan hasil di sekitar posisi sekarang (±50 km), tapi tetap boleh di luar.
                if (dekat != null) {
                    val d = 0.45
                    addQueryParameter(
                        "viewbox",
                        String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", dekat.lon - d, dekat.lat + d, dekat.lon + d, dekat.lat - d),
                    )
                    if (hanyaDekat) addQueryParameter("bounded", "1")
                }
            }
            .build()
        val respon = RoutingClient.http.newCall(Request.Builder().url(url).build()).execute()
        respon.use {
            if (!it.isSuccessful) throw IOException("Pencarian gagal (${it.code})")
            Json.parseToJsonElement(it.body?.string().orEmpty()).jsonArray.map { e ->
                val o = e.jsonObject
                val lengkap = o["display_name"]?.jsonPrimitive?.content.orEmpty()
                val nama = o["name"]?.jsonPrimitive?.content?.takeIf { n -> n.isNotBlank() } ?: lengkap.substringBefore(',')
                Tempat(
                    nama = nama,
                    alamat = lengkap,
                    lokasi = LatLon(o["lat"]!!.jsonPrimitive.content.toDouble(), o["lon"]!!.jsonPrimitive.content.toDouble()),
                )
            }
        }
    }
}

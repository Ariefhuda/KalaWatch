package com.kalawatch.data

import com.kalawatch.geo.LatLon
import com.kalawatch.link.Jam
import com.kalawatch.link.PbW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.IOException
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class HariCuaca(val kode: Int, val maks: Int, val min: Int, val terbit: String, val terbenam: String)
data class JamCuaca(val kode: Int, val suhu: Int, val angin: Double, val arah: Int)
data class InfoCuaca(
    val suhu: Int, val lembap: Int, val kode: Int, val angin: Double, val arahAngin: Int, val uv: Double, val tekanan: Double,
    val hari: List<HariCuaca>, val perJam: List<JamCuaca>, val waktu: Long = System.currentTimeMillis(),
)

/** Cuaca dari Open-Meteo (gratis, tanpa kunci). Lokasi dibulatkan ±1 km sebelum dikirim. */
object Cuaca {
    val kini = MutableStateFlow<InfoCuaca?>(null)

    suspend fun ambil(p: LatLon): InfoCuaca = withContext(Dispatchers.IO) {
        val url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f", p.lat, p.lon) +
            "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,surface_pressure,uv_index" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset&hourly=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m" +
            "&forecast_days=7&forecast_hours=23&timezone=auto"
        RoutingClient.http.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Cuaca gagal dimuat (${it.code})")
            urai(it.body?.string().orEmpty()).also { c -> kini.value = c }
        }
    }

    fun urai(json: String): InfoCuaca {
        val o = Json.parseToJsonElement(json).jsonObject
        val c = o["current"]!!.jsonObject; val d = o["daily"]!!.jsonObject; val h = o["hourly"]!!.jsonObject
        fun JsonObject.d(k: String) = this[k]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
        fun JsonObject.l(k: String) = this[k]!!.jsonArray.map { it.jsonPrimitive.content }
        fun List<String>.i(n: Int) = getOrNull(n)?.toDoubleOrNull()?.roundToInt() ?: 0
        val dk = d.l("weather_code"); val dx = d.l("temperature_2m_max"); val dn = d.l("temperature_2m_min"); val dt = d.l("sunrise"); val db = d.l("sunset")
        val hs = h.l("temperature_2m"); val hk = h.l("weather_code"); val ha = h.l("wind_speed_10m"); val hr = h.l("wind_direction_10m")
        return InfoCuaca(
            c.d("temperature_2m").roundToInt(), c.d("relative_humidity_2m").roundToInt(), c.d("weather_code").toInt(),
            c.d("wind_speed_10m"), c.d("wind_direction_10m").roundToInt(), c.d("uv_index"), c.d("surface_pressure"),
            dk.indices.map { HariCuaca(dk.i(it), dx.i(it), dn.i(it), dt[it], db[it]) },
            hs.indices.map { JamCuaca(hk.i(it), hs.i(it), ha[it].toDoubleOrNull() ?: 0.0, hr.i(it)) },
        )
    }

    /**
     * Kode WMO ke kode jam. Hanya kode 0..18 yang dipakai: menurut catatan Gadgetbridge,
     * kode di atas 33 bisa membuat jam Xiaomi macet.
     */
    fun kodeJam(wmo: Int): Int = when (wmo) {
        0, 1 -> 0; 2 -> 1; 3 -> 2; 45, 48 -> 18
        51, 53, 55, 61 -> 7; 56, 57, 66, 67 -> 6; 63 -> 8; 65 -> 9; 71, 77 -> 14; 73 -> 15; 75 -> 16
        80, 81 -> 3; 82 -> 9; 85, 86 -> 13; 95 -> 4; 96, 99 -> 5
        else -> 1
    }

    fun nama(wmo: Int): String = when (wmo) {
        0 -> "Cerah"; 1 -> "Cerah berawan"; 2 -> "Berawan"; 3 -> "Mendung"; 45, 48 -> "Berkabut"
        51, 53, 55, 56, 57 -> "Gerimis"; 61, 66 -> "Hujan ringan"; 63 -> "Hujan"; 65, 67 -> "Hujan lebat"
        71, 73, 75, 77, 85, 86 -> "Salju"; 80, 81 -> "Hujan sebentar"; 82 -> "Hujan deras"; 95, 96, 99 -> "Hujan petir"
        else -> "Berawan"
    }

    private fun beaufort(kmh: Double): Int = listOf(1.0, 6.0, 12.0, 20.0, 29.0, 39.0, 50.0, 62.0, 75.0, 89.0, 103.0, 118.0).count { kmh >= it }
    private fun satuan(v: Int, s: String) = PbW().str(1, s).sint(2, v)
    private fun rentang(a: Int, b: Int) = PbW().sint(1, a).sint(2, b)
    private val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

    fun kirimKeJam(c: InfoCuaca, tempat: String) {
        val kunci = "accu:${Math.abs(tempat.hashCode()) % 1000000}"
        fun meta() = PbW().str(1, OffsetDateTime.now().format(ISO)).str(2, "").str(3, tempat).str(4, kunci).bool(5, true)
        fun waktu(s: String) = runCatching { LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toOffsetDateTime().format(ISO) }.getOrDefault("")
        val kini = PbW().msg(1, meta()).uint(2, kodeJam(c.kode)).msg(3, satuan(c.suhu, "℃")).msg(4, satuan(c.lembap, "%"))
            .msg(5, satuan(beaufort(c.angin), "${c.arahAngin}")).msg(6, satuan(c.uv.roundToInt(), "")).msg(7, satuan(0, "Unknown"))
            .msg(8, PbW()).float(9, (c.tekanan * 100).toFloat())
        Jam.kirim(PbW().uint(1, 10).uint(2, 0).msg(12, PbW().msg(1, kini)).toBytes())

        val harian = PbW()
        c.hari.forEach { h ->
            harian.msg(1, PbW().msg(1, satuan(0, "Unknown")).msg(2, rentang(kodeJam(h.kode), kodeJam(h.kode)))
                .msg(3, rentang(h.maks, h.min)).str(4, "℃").msg(5, PbW().str(1, waktu(h.terbit)).str(2, waktu(h.terbenam))))
        }
        Jam.kirim(PbW().uint(1, 10).uint(2, 1).msg(12, PbW().msg(2, PbW().msg(1, meta()).msg(2, harian))).toBytes())

        val jam = PbW()
        c.perJam.forEach { h ->
            jam.msg(1, PbW().msg(1, satuan(0, "Unknown")).msg(2, rentang(0, kodeJam(h.kode))).msg(3, rentang(0, h.suhu))
                .str(4, "℃").msg(6, satuan(beaufort(h.angin), "${h.arah}")))
        }
        Jam.kirim(PbW().uint(1, 10).uint(2, 2).msg(12, PbW().msg(2, PbW().msg(1, meta()).msg(2, jam))).toBytes())
        Jam.log("Cuaca dikirim ke jam: ${c.suhu}°, ${nama(c.kode)}")
    }
}

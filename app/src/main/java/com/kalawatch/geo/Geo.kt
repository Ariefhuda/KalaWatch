package com.kalawatch.geo

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Satu titik di bumi (derajat). */
data class LatLon(val lat: Double, val lon: Double)

private const val R_BUMI = 6_371_000.0
private fun rad(d: Double) = d * PI / 180
private fun deg(r: Double) = r * 180 / PI

/** Jarak dua titik dalam meter (haversine). */
fun jarak(a: LatLon, b: LatLon): Double {
    val dLat = rad(b.lat - a.lat)
    val dLon = rad(b.lon - a.lon)
    val h = sin(dLat / 2).let { it * it } + cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2).let { it * it }
    return 2 * R_BUMI * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Arah dari a ke b, 0 = utara, searah jarum jam (derajat 0..360). */
fun arah(a: LatLon, b: LatLon): Double {
    val y = sin(rad(b.lon - a.lon)) * cos(rad(b.lat))
    val x = cos(rad(a.lat)) * sin(rad(b.lat)) - sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lon - a.lon))
    return (deg(atan2(y, x)) + 360) % 360
}

/** Titik yang digeser [meter] ke arah [arahDerajat]. Dipakai untuk membuat rute uji. */
fun geser(a: LatLon, arahDerajat: Double, meter: Double): LatLon {
    val d = meter / R_BUMI
    val t = rad(arahDerajat)
    val lat1 = rad(a.lat)
    val lon1 = rad(a.lon)
    val lat2 = asin(sin(lat1) * cos(d) + cos(lat1) * sin(d) * cos(t))
    val lon2 = lon1 + atan2(sin(t) * sin(d) * cos(lat1), cos(d) - sin(lat1) * sin(lat2))
    return LatLon(deg(lat2), deg(lon2))
}

/**
 * Hasil memproyeksikan titik ke satu ruas garis a→b.
 * [t] 0..1 = posisi di ruas, [meter] = jarak tegak lurus titik ke ruas.
 */
data class Proyeksi(val t: Double, val meter: Double, val titik: LatLon)

/** Proyeksi titik p ke ruas a→b, memakai bidang datar lokal (cukup akurat untuk ruas pendek). */
fun proyeksi(p: LatLon, a: LatLon, b: LatLon): Proyeksi {
    val k = cos(rad(p.lat)) * R_BUMI * PI / 180
    val m = R_BUMI * PI / 180
    val ax = (a.lon - p.lon) * k
    val ay = (a.lat - p.lat) * m
    val bx = (b.lon - p.lon) * k
    val by = (b.lat - p.lat) * m
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
    val cx = ax + t * dx
    val cy = ay + t * dy
    val titik = LatLon(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon))
    return Proyeksi(t, sqrt(cx * cx + cy * cy), titik)
}

/** "350 m", "1,2 km". Dibulatkan supaya enak dibaca sekilas di jam. */
fun formatJarak(meter: Double): String = when {
    meter >= 10_000 -> "${(meter / 1000).roundToInt()} km"
    meter >= 1_000 -> "${((meter / 100).roundToInt() / 10.0).toString().replace('.', ',')} km"
    meter >= 100 -> "${((meter / 50).roundToInt() * 50)} m"
    else -> "${((meter / 10).roundToInt() * 10).coerceAtLeast(10)} m"
}

/** "12 mnt", "1 j 5 mnt". */
fun formatDurasi(detik: Double): String {
    val menit = (detik / 60).roundToInt().coerceAtLeast(1)
    return if (menit < 60) "$menit mnt" else "${menit / 60} j ${menit % 60} mnt"
}

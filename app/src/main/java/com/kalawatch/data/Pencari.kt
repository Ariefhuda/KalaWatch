package com.kalawatch.data

import android.content.Context
import com.kalawatch.geo.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Satu pintu untuk mencari tempat: data luring di HP dan OpenStreetMap. */
class Pencari(private val konteks: Context) {
    suspend fun siapkan() { withContext(Dispatchers.Default) { runCatching { TempatLuring.ambil(konteks) } } }

    suspend fun luring(kata: String, dekat: LatLon?): List<Tempat> = withContext(Dispatchers.Default) {
        Peringkat.gabung(kata, emptyList(), runCatching { TempatLuring.ambil(konteks).cari(kata, dekat) }.getOrDefault(emptyList()), dekat)
    }

    /** [lengkap] = tombol cari ditekan. Gagal internet tidak masalah selama data luring punya jawabannya. */
    suspend fun cari(kata: String, dekat: LatLon?, lengkap: Boolean = false): List<Tempat> = coroutineScope {
        val lokal = async(Dispatchers.Default) { runCatching { TempatLuring.ambil(konteks).cari(kata, dekat) }.getOrDefault(emptyList()) }
        val daring = buildList {
            add(async { runCatching { GeocodeClient.photon(kata, dekat) } })
            if (lengkap) add(async { runCatching { GeocodeClient.nominatim(kata, dekat) } })
        }.awaitAll()
        val dalam = lokal.await()
        if (dalam.isEmpty() && daring.all { it.isFailure }) throw daring.first().exceptionOrNull()!!
        withContext(Dispatchers.Default) { Peringkat.gabung(kata, daring.flatMap { it.getOrDefault(emptyList()) }, dalam, dekat) }
    }

    suspend fun dalam(selatan: Double, barat: Double, utara: Double, timur: Double): List<Tempat> =
        withContext(Dispatchers.Default) { runCatching { TempatLuring.ambil(konteks).dalam(selatan, barat, utara, timur) }.getOrDefault(emptyList()) }

    /** Sebutan untuk titik yang dipilih di peta: tempat terdekat, atau nama jalannya. Null kalau tidak diketahui. */
    suspend fun namaTitik(p: LatLon): String? {
        val t = withContext(Dispatchers.Default) { runCatching { TempatLuring.ambil(konteks).paling(p, 40.0) }.getOrNull() }
        return t?.let { "Dekat ${it.nama}" } ?: runCatching { GeocodeClient.balik(p) }.getOrNull()
    }

    suspend fun sekitar(k: Kelompok, dekat: LatLon): List<Tempat> = coroutineScope {
        val lokal = async(Dispatchers.Default) { runCatching { TempatLuring.ambil(konteks).terdekat(k, dekat, 10_000.0) }.getOrDefault(emptyList()) }
        Peringkat.terdekat(GeocodeClient.sekitar(k, dekat), lokal.await(), dekat)
    }
}

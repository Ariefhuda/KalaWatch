package com.kalawatch.data

import android.content.Context
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.jarak
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Daftar tempat yang ikut di dalam aplikasi (Medan, Binjai, dan sebagian Deli Serdang; dari Overture Maps),
 * jadi pencarian di sana langsung keluar dan tetap jalan tanpa internet. Dibuat oleh alat/buat_data_tempat.py.
 */
class TempatLuring(masuk: InputStream) {
    private class Baris(val t: Tempat, val nama: List<String>, val jenis: String, val alamat: String)

    private val semua: List<Baris> = GZIPInputStream(masuk).bufferedReader().useLines { l ->
        l.mapNotNull { b ->
            val k = b.split('\t')
            if (k.size < 7) return@mapNotNull null
            val t = Tempat(k[0], k[3], LatLon(k[4].toInt() / 1e5, k[5].toInt() / 1e5), k[2], k[1][0], (k[6].toInt() + 0.5f) / 10)
            Baris(t, Peringkat.baku(k[0]).split(' '), Peringkat.baku(k[2]), Peringkat.baku(k[3]))
        }.toList()
    }
    val jumlah get() = semua.size

    fun cari(kata: String, dekat: LatLon?, maks: Int = 25): List<Tempat> {
        val b = Peringkat.bentuk(kata)
        return semua.asSequence().mapNotNull { r ->
            val c = b.maxOf { Peringkat.cocok(it, r.nama, r.jenis, r.alamat) }
            if (c <= 0) null else r.t to Peringkat.nilai(c, r.t, dekat)
        }.sortedByDescending { it.second }.take(maks).map { it.first }.toList()
    }

    fun terdekat(k: Kelompok, dekat: LatLon, radius: Double, maks: Int = 30): List<Tempat> =
        semua.asSequence().filter { it.t.kelompok == k.kode && it.t.yakin > 0.6f }.map { it.t to jarak(it.t.lokasi, dekat) }
            .filter { it.second < radius }.sortedBy { it.second }.take(maks).map { it.first }.toList()

    /** Tempat di dalam kotak peta, yang paling meyakinkan lebih dulu. */
    fun dalam(selatan: Double, barat: Double, utara: Double, timur: Double, maks: Int = 300): List<Tempat> =
        semua.asSequence().map { it.t }.filter { it.lokasi.lat in selatan..utara && it.lokasi.lon in barat..timur }
            .sortedByDescending { it.yakin }.take(maks).toList()

    fun paling(p: LatLon, radius: Double): Tempat? =
        semua.asSequence().map { it.t to jarak(it.t.lokasi, p) }.filter { it.second < radius }.minByOrNull { it.second }?.first

    companion object {
        @Volatile private var ada: TempatLuring? = null
        fun ambil(c: Context): TempatLuring = ada ?: synchronized(this) {
            ada ?: TempatLuring(c.applicationContext.assets.open("tempat/medan.bin")).also { ada = it }
        }
    }
}

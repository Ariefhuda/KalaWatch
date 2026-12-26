package com.kalawatch

import com.kalawatch.data.GeocodeClient
import com.kalawatch.data.Kelompok
import com.kalawatch.data.Peringkat
import com.kalawatch.data.Tempat
import com.kalawatch.data.TempatLuring
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.geser
import com.kalawatch.geo.jarak
import com.kalawatch.nav.PetaJam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PencarianTest {
    private val medan = LatLon(3.5952, 98.6722)

    private fun teratas(kata: String, n: Int = 1) = Peringkat.gabung(kata, emptyList(), data.cari(kata, medan), medan).take(n)

    @Test fun tempatTerkenalDiMedanKetemu() {
        for ((kata, harap) in listOf(
            "sun plaza" to "Sun Plaza", "istana maimun" to "Istana Maimun", "ucok durian" to "Ucok Durian", "rs adam malik" to "RSUP Haji Adam Malik",
            "mesjid raya al mashun" to "Masjid Raya Al-Mashun", "merdeka walk" to "Merdeka Walk", "sate memeng" to "Sate Memeng",
        )) assertEquals(kata, harap, teratas(kata).firstOrNull()?.nama)
    }

    @Test fun singkatanDanSalahKetik() {
        assertTrue(teratas("usu", 8).any { "Sumatera Utara" in it.nama || "USU" in it.nama })
        assertTrue(teratas("indomart", 3).all { "indomaret" in it.nama.lowercase() })
        assertTrue(teratas("istana maimum", 3).any { it.nama == "Istana Maimun" })
    }

    @Test fun selaluDiSekitarDanCepat() {
        val t0 = System.nanoTime(); data.jumlah
        println("Muat data: ${(System.nanoTime() - t0) / 1_000_000} ms")
        val mulai = System.nanoTime()
        for (k in listOf("ko", "kopi", "indomaret", "masjid raya", "jalan setia budi")) {
            val h = data.cari(k, medan)
            assertTrue(k, h.isNotEmpty() && h.all { jarak(it.lokasi, medan) < Peringkat.DEKAT_M })
        }
        println("5 pencarian: ${(System.nanoTime() - mulai) / 1_000_000} ms dari ${data.jumlah} tempat")
    }

    @Test fun kelompokTerurutDariYangTerdekat() {
        for (k in Kelompok.entries) {
            val h = Peringkat.terdekat(emptyList(), data.terdekat(k, medan, 10_000.0), medan)
            assertTrue(k.label, h.size >= 5)
            assertEquals(h.map { jarak(it.lokasi, medan) }.sorted(), h.map { jarak(it.lokasi, medan) })
        }
    }

    @Test fun yangJauhTidakMenyela() {
        val dekat = Tempat("Sun Plaza", "Medan", geser(medan, 90.0, 1_400.0))
        val jauh = Tempat("Sun Plaza", "Jakarta", LatLon(-6.2, 106.8))
        assertEquals(listOf("Medan"), Peringkat.gabung("sun plaza", listOf(jauh, dekat), emptyList(), medan).map { it.alamat })
        assertEquals(listOf("Jakarta"), Peringkat.gabung("sun plaza", listOf(jauh), emptyList(), medan).map { it.alamat })
        val kota = Tempat("Jakarta", "", LatLon(-6.2, 106.8), "Wilayah")
        val toko = Tempat("Hotel Jakarta", "Medan", geser(medan, 0.0, 900.0))
        assertTrue(kota in Peringkat.gabung("jakarta", listOf(kota, toko), emptyList(), medan))
    }

    @Test fun titikOsmDipakaiUntukTempatYangSama() {
        val osm = Tempat("Ucok Durian", "OSM", medan); val lain = Tempat("Ucok Durian", "Overture", geser(medan, 0.0, 200.0), yakin = 1f)
        assertEquals(listOf("OSM"), Peringkat.gabung("ucok durian", listOf(osm), listOf(lain), medan).map { it.alamat })
    }

    @Test fun photonHanyaIndonesia() {
        fun f(nama: String, neg: String) = """{"geometry":{"coordinates":[98.67,3.58]},"properties":{"name":"$nama","countrycode":"$neg","osm_key":"amenity","osm_value":"fuel","street":"Jalan A","city":"Medan"}}"""
        val h = GeocodeClient.bacaPhoton("""{"features":[${f("X", "RO")},${f("SPBU 14", "ID")}]}""")
        assertEquals(1, h.size)
        assertEquals("Jalan A, Medan", h[0].alamat); assertEquals('f', h[0].kelompok); assertEquals(3.58, h[0].lokasi.lat, 1e-9)
    }

    @Test fun petaJamMendahuluiPosisiGps() {
        val a = medan; val b = geser(a, 0.0, 100.0); val c = geser(b, 90.0, 100.0)
        val isi = PetaJam.Isi(listOf(a, b, c), a, 0.0, b, "", "", "", kecepatan = 10.0, meterKeBelokan = 300.0)
        assertEquals(30.0, jarak(a, PetaJam.majukan(isi, 3.0).posisi), 0.5)
        val belok = PetaJam.majukan(isi, 12.0)
        assertEquals(20.0, jarak(b, belok.posisi), 1.0); assertEquals(90.0, belok.arah, 1.0); assertEquals(180.0, belok.meterKeBelokan!!, 0.01)
        // Tidak menebak lewat belokan, dan diam kalau tidak bergerak.
        assertEquals(100.0, jarak(a, PetaJam.majukan(isi.copy(meterKeBelokan = 100.0), 60.0).posisi), 0.5)
        assertEquals(a, PetaJam.majukan(isi.copy(kecepatan = 0.0), 5.0).posisi)
    }

    companion object {
        private val data by lazy { TempatLuring(File("src/main/assets/tempat/medan.bin").inputStream()) }
    }
}

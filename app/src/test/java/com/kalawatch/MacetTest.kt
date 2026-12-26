package com.kalawatch

import com.kalawatch.data.*
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.geser
import org.junit.Assert.*
import org.junit.Test

class MacetTest {
    // 2000 m ke utara lalu 1000 m ke timur.
    private val awal = LatLon(3.5896, 98.6738)
    private val sudut = geser(awal, 0.0, 2000.0)
    private val titik = (0..20).map { geser(awal, 0.0, it * 100.0) } + (1..10).map { geser(sudut, 90.0, it * 100.0) }
    private val rute = Rute(titik, 3000.0, 300.0, listOf(
        Langkah("depart", null, null, "Jl. Utara", awal, 2000.0, 200.0),
        Langkah("turn", "right", null, "Jl. Timur", sudut, 1000.0, 100.0),
        Langkah("arrive", null, null, "", titik.last(), 0.0, 0.0),
    ))
    private val garis = GarisRute(rute)

    private fun jawaban(vararg ruas: String, t: List<LatLon> = titik) =
        """{"routes":[{"summary":{},"legs":[{"points":[${t.joinToString(",") { """{"latitude":${it.lat},"longitude":${it.lon}}""" }}]}],"sections":[{"startPointIndex":0,"endPointIndex":30,"sectionType":"TRAVEL_MODE"}${ruas.joinToString("") { ",$it" }}]}]}"""
    private fun ruas(a: Int, b: Int, jenis: String, tunda: Int?) =
        """{"startPointIndex":$a,"endPointIndex":$b,"sectionType":"TRAFFIC","simpleCategory":"$jenis"${tunda?.let { ""","delayInSeconds":$it""" }.orEmpty()}}"""

    @Test fun ruas_macet_diletakkan_di_rute_dengan_nama_jalannya() {
        val k = MacetRute.baca(jawaban(ruas(5, 12, "JAM", 240), ruas(23, 26, "ROAD_CLOSURE", null)), garis)
        assertEquals(2, k.ruas.size)
        assertEquals(500.0, k.ruas[0].mulai, 3.0); assertEquals(1200.0, k.ruas[0].akhir, 3.0)
        assertEquals("Jl. Utara", k.ruas[0].jalan); assertEquals("Jl. Timur", k.ruas[1].jalan)
        assertEquals(JenisMacet.DITUTUP, k.ruas[1].jenis); assertTrue(k.ruas[1].penting)
    }

    @Test fun antrean_bersambung_jadi_satu() {
        val k = MacetRute.baca(jawaban(ruas(5, 8, "JAM", 50), ruas(9, 12, "JAM", 70)), garis)
        assertEquals(1, k.ruas.size); assertEquals(120, k.ruas[0].tunda)
    }

    @Test fun ruas_di_luar_rute_dibuang() {
        val jauh = titik.map { geser(it, 90.0, 400.0) }.take(21)
        assertTrue(MacetRute.baca(jawaban(ruas(5, 12, "JAM", 240), t = jauh), garis).ruas.isEmpty())
    }

    @Test fun jawaban_untuk_sisa_rute_tetap_di_tempat_yang_benar() {
        // Rute bolak-balik di jalan yang sama: 1000 m pergi, 1000 m pulang.
        val t = (0..10).map { geser(awal, 0.0, it * 100.0) } + (1..10).map { geser(awal, 0.0, 1000 - it * 100.0) }
        val g = GarisRute(Rute(t, 2000.0, 200.0, rute.langkah))
        val k = MacetRute.baca(jawaban(ruas(2, 5, "JAM", 90), t = t.drop(12)), g, dari = 1200.0)
        assertEquals(1400.0, k.ruas.single().mulai, 5.0); assertEquals(1700.0, k.ruas.single().akhir, 5.0)
    }

    @Test fun tunda_berkurang_selama_antrean_dilewati() {
        val k = MacetRute.baca(jawaban(ruas(5, 15, "JAM", 200)), garis)
        assertEquals(200.0, k.tunda(0.0), 1.0); assertEquals(100.0, k.tunda(1000.0), 2.0); assertEquals(0.0, k.tunda(1600.0), 0.1)
    }

    @Test fun jam_diberi_tahu_sekali_saat_mendekat() {
        val k = MacetRute.baca(jawaban(ruas(15, 19, "JAM", 180)), garis)
        val a = AturanMacet()
        assertNull(a.periksa(k, 100.0, 8.0))
        assertNotNull(a.periksa(k, 600.0, 8.0))
        assertNull(a.periksa(k, 700.0, 8.0))
        // Cek berikutnya bergeser sedikit: antrean yang sama tidak diumumkan ulang.
        assertNull(a.periksa(MacetRute.baca(jawaban(ruas(16, 19, "JAM", 300)), garis), 800.0, 8.0))
    }

    @Test fun tersendat_sebentar_tidak_menggetarkan_jam() {
        assertNull(AturanMacet().periksa(MacetRute.baca(jawaban(ruas(5, 8, "JAM", 25)), garis), 0.0, 8.0))
    }

    @Test fun kalimatnya_jelas() {
        val r = MacetRute.baca(jawaban(ruas(10, 15, "JAM", 240)), garis).ruas.single()
        assertEquals("Macet 800 m lagi" to "Jl. Utara, tambah 4 mnt", kalimatMacet(r, 200.0))
        assertEquals("Macet, sisa 300 m", kalimatMacet(r, 1200.0).first)
    }
}

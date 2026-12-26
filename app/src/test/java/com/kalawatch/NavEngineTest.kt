package com.kalawatch

import com.kalawatch.data.Langkah
import com.kalawatch.data.Moda
import com.kalawatch.data.RoutingClient
import com.kalawatch.data.Rute
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.formatJarak
import com.kalawatch.geo.geser
import com.kalawatch.nav.AturanPeringatan
import com.kalawatch.nav.JenisPeringatan
import com.kalawatch.nav.NavEngine
import com.kalawatch.nav.Panah
import com.kalawatch.nav.kalimat
import com.kalawatch.nav.kalimatLengkap
import com.kalawatch.nav.panahDari
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavEngineTest {
    // Rute uji di Medan: 1000 m ke utara, lalu belok kanan 500 m ke timur.
    private val awal = LatLon(3.5896, 98.6738)
    private val sudut = geser(awal, 0.0, 1000.0)
    private val akhir = geser(sudut, 90.0, 500.0)
    private val titik = (0..10).map { geser(awal, 0.0, it * 100.0) } + (1..5).map { geser(sudut, 90.0, it * 100.0) }
    private val rute = Rute(
        titik = titik,
        jarak = 1500.0,
        durasi = 150.0,
        langkah = listOf(
            Langkah("depart", null, null, "Jl. Utara", awal, 1000.0, 100.0),
            Langkah("turn", "right", null, "Jl. Timur", sudut, 500.0, 50.0),
            Langkah("arrive", null, null, "", akhir, 0.0, 0.0),
        ),
    )

    @Test
    fun jarakKeBelokanBenar() {
        val e = NavEngine(rute)
        val k = e.perbarui(geser(awal, 0.0, 300.0))
        assertEquals(1, k.langkahBerikut)
        assertEquals(700.0, k.jarakKeManuver, 3.0)
        assertEquals(1200.0, k.sisaJarak, 3.0)
        assertEquals(120.0, k.sisaDetik, 1.0)
        assertFalse(k.keluarJalur)
        assertFalse(k.tiba)
    }

    @Test
    fun posisiSedikitMelencengTetapDitempel() {
        val e = NavEngine(rute)
        val k = e.perbarui(geser(geser(awal, 0.0, 500.0), 90.0, 15.0))
        assertEquals(15.0, k.jarakKeRute, 1.0)
        assertEquals(500.0, k.jarakKeManuver, 3.0)
        assertFalse(k.keluarJalur)
    }

    @Test
    fun setelahBelokManuverBerikutnyaTiba() {
        val e = NavEngine(rute)
        e.perbarui(geser(awal, 0.0, 950.0))
        val k = e.perbarui(geser(sudut, 90.0, 200.0))
        assertEquals(2, k.langkahBerikut)
        assertEquals("arrive", k.manuver.tipe)
        assertEquals(300.0, k.jarakKeManuver, 3.0)
    }

    @Test
    fun keluarJalurSetelahTigaPosisi() {
        val e = NavEngine(rute)
        e.perbarui(geser(awal, 0.0, 200.0))
        val jauh = geser(geser(awal, 0.0, 300.0), 270.0, 120.0)
        assertFalse(e.perbarui(jauh).keluarJalur)
        assertFalse(e.perbarui(jauh).keluarJalur)
        assertTrue(e.perbarui(jauh).keluarJalur)
    }

    @Test
    fun berangkatDariDalamGangBukanKeluarJalur() {
        val e = NavEngine(rute)
        val rumah = geser(awal, 270.0, 90.0)
        repeat(6) { assertFalse(e.perbarui(rumah).keluarJalur) }
        // Malah menjauh: baru dihitung ulang.
        val menjauh = geser(awal, 270.0, 200.0)
        repeat(2) { e.perbarui(menjauh) }
        assertTrue(e.perbarui(menjauh).keluarJalur)
    }

    @Test
    fun satuLoncatanGpsTidakDianggapKeluarJalur() {
        val e = NavEngine(rute)
        e.perbarui(geser(awal, 0.0, 200.0))
        e.perbarui(geser(geser(awal, 0.0, 300.0), 270.0, 120.0))
        assertFalse(e.perbarui(geser(awal, 0.0, 320.0)).keluarJalur)
    }

    @Test
    fun tibaDiDekatTujuan() {
        val e = NavEngine(rute)
        e.perbarui(geser(sudut, 90.0, 300.0))
        assertTrue(e.perbarui(geser(sudut, 90.0, 490.0)).tiba)
    }

    @Test
    fun peringatanTiapAmbangSekali() {
        val a = AturanPeringatan(Moda.KENDARAAN.ambang)
        assertEquals(JenisPeringatan.MANUVER_BARU, a.periksa(1, 700.0))
        assertNull(a.periksa(1, 650.0))
        assertEquals(JenisPeringatan.MENDEKAT, a.periksa(1, 480.0))
        assertNull(a.periksa(1, 470.0))
        assertEquals(JenisPeringatan.MENDEKAT, a.periksa(1, 190.0))
        assertEquals(JenisPeringatan.MENDEKAT, a.periksa(1, 45.0))
        assertNull(a.periksa(1, 20.0))
        // Manuver berikutnya muncul lagi.
        assertEquals(JenisPeringatan.MANUVER_BARU, a.periksa(2, 300.0))
        assertNull(a.periksa(2, 250.0))
        assertEquals(JenisPeringatan.MENDEKAT, a.periksa(2, 150.0))
    }

    @Test
    fun loncatBeberapaAmbangSekaligusHanyaSekaliKirim() {
        val a = AturanPeringatan(Moda.KENDARAAN.ambang)
        a.periksa(1, 700.0)
        assertEquals(JenisPeringatan.MENDEKAT, a.periksa(1, 40.0))
        assertNull(a.periksa(1, 30.0))
    }

    @Test
    fun modeHanyaDekat() {
        val a = AturanPeringatan(Moda.KENDARAAN.ambang, hanyaDekat = true)
        assertNull(a.periksa(1, 700.0))
        assertNull(a.periksa(1, 400.0))
        assertNull(a.periksa(1, 150.0))
        assertEquals(JenisPeringatan.MENDEKAT, a.periksa(1, 48.0))
        assertNull(a.periksa(1, 10.0))
        // Belokan yang sangat dekat dengan belokan sebelumnya tetap dikirim.
        assertEquals(JenisPeringatan.MANUVER_BARU, a.periksa(2, 30.0))
    }

    @Test
    fun kalimatDanPanah() {
        val kiri = Langkah("turn", "left", null, "Jl. Sudirman", awal, 0.0, 0.0)
        assertEquals("Belok kiri", kalimat(kiri))
        assertEquals("Belok kiri · Jl. Sudirman", kalimatLengkap(kiri))
        assertEquals(Panah.KIRI, panahDari(kiri))
        assertEquals("⬅️", panahDari(kiri).emoji)

        val bundaran = Langkah("roundabout", "right", 2, "", awal, 0.0, 0.0)
        assertEquals("Masuk bundaran, keluar ke-2", kalimat(bundaran))
        assertEquals(Panah.BUNDARAN, panahDari(bundaran))

        assertEquals("Ambil cabang kanan", kalimat(Langkah("fork", "slight right", null, "", awal, 0.0, 0.0)))
        assertEquals("Putar balik", kalimat(Langkah("continue", "uturn", null, "", awal, 0.0, 0.0)))
        assertEquals(Panah.TIBA, panahDari(Langkah("arrive", "left", null, "", awal, 0.0, 0.0)))
    }

    @Test
    fun formatJarakEnakDibaca() {
        assertEquals("10 m", formatJarak(3.0))
        assertEquals("40 m", formatJarak(43.0))
        assertEquals("200 m", formatJarak(212.0))
        assertEquals("1,2 km", formatJarak(1234.0))
        assertEquals("15 km", formatJarak(15_400.0))
    }

    @Test
    fun parseJawabanOsrm() {
        val json = """
            {"code":"Ok","routes":[{"distance":812.4,"duration":95.1,
              "geometry":{"type":"LineString","coordinates":[[98.6738,3.5896],[98.6740,3.5920],[98.6760,3.5921]]},
              "legs":[{"steps":[
                {"distance":300.2,"duration":40,"name":"Jalan Balai Kota","maneuver":{"type":"depart","location":[98.6738,3.5896]}},
                {"distance":512.2,"duration":55.1,"name":"","ref":"Jl. Lintas","maneuver":{"type":"turn","modifier":"right","location":[98.6740,3.5920]}},
                {"distance":0,"duration":0,"name":"","maneuver":{"type":"arrive","location":[98.6760,3.5921]}}
              ]}]}]}
        """.trimIndent()
        val r = RoutingClient.parse(json)
        assertEquals(3, r.titik.size)
        assertEquals(3.5896, r.titik[0].lat, 1e-9)
        assertEquals(98.6738, r.titik[0].lon, 1e-9)
        assertEquals(3, r.langkah.size)
        assertEquals("right", r.langkah[1].modifier)
        assertEquals("Jl. Lintas", r.langkah[1].nama)
        assertEquals(812.4, r.jarak, 1e-9)
    }
}

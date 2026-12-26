package com.kalawatch

import com.kalawatch.data.Cuaca
import com.kalawatch.data.TautanLokasi
import com.kalawatch.geo.LatLon
import com.kalawatch.geo.geser
import com.kalawatch.link.Alarm
import com.kalawatch.link.AlarmJam
import com.kalawatch.link.PbR
import com.kalawatch.link.PbW
import com.kalawatch.link.gantiBidang
import com.kalawatch.nav.JenisOlahraga
import com.kalawatch.nav.MesinRekam
import com.kalawatch.nav.belahKm
import com.kalawatch.nav.formatPace
import com.kalawatch.nav.gpx
import com.kalawatch.sehat.IdFile
import com.kalawatch.sehat.Pengurai
import com.kalawatch.sehat.TahapTidur
import com.kalawatch.sehat.TitikGps
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

class FiturBaruTest {
    private fun titik(s: String) = (TautanLokasi.baca(s) as TautanLokasi.Titik).lokasi

    @Test fun tautan_berbagai_bentuk() {
        val p = LatLon(3.5835, 98.6805)
        listOf(
            "geo:3.5835,98.6805", "geo:0,0?q=3.5835,98.6805(Rumah)", "google.navigation:q=3.5835,98.6805&mode=w",
            "https://maps.google.com/?q=3.5835,98.6805", "https://www.google.com/maps/search/?api=1&query=3.5835%2C98.6805",
            "https://www.google.com/maps/search/3.5835,+98.6805?entry=tts",
            "Lokasi saya https://maps.google.com/maps?q=3.5835%2C98.6805&z=17&hl=id", "3.5835, 98.6805",
            "https://www.google.com/maps/place/Istana+Maimun/@3.57,98.68,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d3.5835!4d98.6805",
            "https://www.google.com/maps/dir/?api=1&destination=3.5835,98.6805",
        ).forEach { assertEquals(it, p, titik(it)) }
    }

    @Test fun tautan_nama_dan_pendek() {
        assertEquals("Istana Maimun", (TautanLokasi.baca("https://www.google.com/maps/place/Istana+Maimun/@3.57,98.68,17z/data=!8m2!3d3.5835!4d98.6805") as TautanLokasi.Titik).nama)
        assertTrue(TautanLokasi.baca("Cek ini https://maps.app.goo.gl/AbCdEf123") is TautanLokasi.Buka)
        assertEquals(TautanLokasi.Cari("Istana Maimun"), TautanLokasi.baca("geo:0,0?q=Istana+Maimun"))
        assertNull(TautanLokasi.baca("halo apa kabar"))
    }

    @Test fun tautan_google_tanpa_koordinat() {
        // Nomor tempat Monas; selnya menunjuk ke Jakarta Pusat.
        val h = TautanLokasi.baca("https://www.google.com/maps/place/Monas,+Jl.+Silang,+Jakarta/data=!4m2!3m1!1s0x2e69f5d2e764b12d:0x3d2ad6e1e0e9bcc8") as TautanLokasi.Cari
        assertTrue(com.kalawatch.geo.jarak(h.sekitar!!, LatLon(-6.1754, 106.8272)) < 100)
        fun t(n: String, y: Double, x: Double) = com.kalawatch.data.Tempat(n, "", LatLon(y, x))
        val hasil = kotlinx.coroutines.runBlocking {
            TautanLokasi.cariTempat(h, LatLon(3.58, 98.67)) { k, _ -> if (k == "Monas") listOf(t("Monas Medan", 3.58, 98.67), t("Monas", -6.1753, 106.8271)) else emptyList() }
        }
        assertEquals("Monas", hasil.nama)
        val jalan = kotlinx.coroutines.runBlocking {
            TautanLokasi.cariTempat(TautanLokasi.Cari("Warung Baru, Jl. Karya No.7, Medan"), null) { k, _ -> if (k == "Jl. Karya") listOf(t("Jalan Karya", 3.6, 98.66)) else emptyList() }
        }
        assertEquals("Warung Baru", jalan.nama); assertTrue(jalan.alamat.startsWith("Perkiraan"))
        assertEquals("Sun Plaza", TautanLokasi.namaDariTeks("Sun Plaza\nJl. KH. Zainul Arifin\nhttps://maps.app.goo.gl/abc"))
        assertNull(TautanLokasi.namaDariTeks("https://maps.app.goo.gl/abc"))
    }

    @Test fun rute_jam_tidak_memotong_sudut() {
        val sudut = LatLon(3.5900, 98.6700)
        val rute = listOf(LatLon(3.5800, 98.6700), sudut, LatLon(3.5900, 98.6800))
        val isi = com.kalawatch.nav.PetaJam.Isi(rute, LatLon(3.5897, 98.6700), 0.0, sudut, "", "", "")
        assertEquals(sudut, com.kalawatch.nav.PetaJam.belah(isi).second[1])
        assertTrue(com.kalawatch.nav.PetaJam.belah(isi.copy(rute = emptyList())).second.isEmpty())
        assertEquals(98.6700 to true, com.kalawatch.nav.PetaJam.majukan(isi.copy(rute = emptyList(), belokan = null, kecepatan = 10.0), 2.0).posisi.let { (Math.round(it.lon * 1e4) / 1e4) to (it.lat > 3.5898) })
    }

    @Test fun tautan_situs_asing_tidak_dibuka() {
        assertFalse(TautanLokasi.dikenal("https://google.com.jahat.net/maps"))
        assertFalse(TautanLokasi.dikenal("https://notgoogle.com/"))
        assertFalse(TautanLokasi.dikenal("https://jahat.net/?x=google.com"))
        assertTrue(TautanLokasi.dikenal("https://www.google.co.id/maps"))
        assertNull(TautanLokasi.baca("https://jahat.net/abc"))
    }

    @Test fun rekam_menghitung_jarak_dan_menolak_lompatan() {
        val m = MesinRekam(JenisOlahraga.LARI, 0); var p = LatLon(3.58, 98.67)
        for (i in 0..400) { m.tik(i * 1000L); m.posisi(p, 5f, i * 1000L); p = geser(p, 90.0, 2.5) }
        assertEquals(1000.0, m.data.jarakM, 10.0)
        assertEquals(400_000L, m.data.durasiMs)
        assertEquals("6:4", formatPace(m.data.pace).take(3))
        val sebelum = m.data.jarakM
        assertFalse(m.posisi(geser(p, 0.0, 500.0), 5f, 401_000)); assertFalse(m.posisi(p, 80f, 402_000))
        assertEquals(sebelum, m.data.jarakM, 0.0)
    }

    @Test fun rekam_jeda_tidak_menambah_jarak_atau_waktu() {
        val m = MesinRekam(JenisOlahraga.JALAN, 0); val p = LatLon(3.58, 98.67)
        m.posisi(p, 5f, 0); m.posisi(geser(p, 0.0, 10.0), 5f, 10_000); m.jeda(10_000, true)
        m.posisi(geser(p, 0.0, 300.0), 5f, 200_000); m.jeda(300_000, false)
        m.posisi(geser(p, 0.0, 600.0), 5f, 301_000); m.tik(310_000)
        assertEquals(10.0, m.data.jarakM, 0.1); assertEquals(20_000L, m.data.durasiMs)
    }

    @Test fun diam_dengan_gps_goyang_tidak_menambah_jarak() {
        val m = MesinRekam(JenisOlahraga.LARI, 0); val p = LatLon(3.58, 98.67)
        for (i in 0..300) m.posisi(geser(p, i * 77.0 % 360, 1.8), 6f, i * 1000L)
        assertTrue(m.data.jarakM < 5)
    }

    @Test fun belahan_km_dan_gpx() {
        val t = (0..250).map { val p = geser(LatLon(3.58, 98.67), 90.0, it * 10.0); TitikGps(1_000L + it * 3, p.lat, p.lon) }
        val b = belahKm(t)
        assertEquals(3, b.size); assertEquals(300.0, b[0].pace, 1.0); assertEquals(500.0, b[2].meter, 2.0)
        val m = MesinRekam(JenisOlahraga.LARI, 0); m.posisi(LatLon(1.0, 2.0), 5f, 0)
        val x = gpx(m.keLari(5_000))
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(x.byteInputStream())
        assertTrue(x.contains("lat=\"1.0\" lon=\"2.0\""))
    }

    private fun berkas(id: IdFile, isi: ByteArray): ByteArray {
        val a = id.keByte() + 0 + isi
        return a + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(CRC32().apply { update(a) }.value.toInt()).array()
    }
    private fun bb(n: Int, f: ByteBuffer.() -> Unit) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).let { it.array().copyOf(it.position()) }

    @Test fun id_file_bolak_balik_dan_crc() {
        val id = IdFile(1_798_109_162, 28, 2, true, 0x16, IdFile.GPS)
        assertEquals(id, IdFile.baca(id.keByte()))
        val f = berkas(id, byteArrayOf(1, 2, 3)); assertTrue(Pengurai.sah(f)); f[9] = 9; assertFalse(Pengurai.sah(f))
    }

    @Test fun data_harian_versi_3() {
        val id = IdFile(1_000_000, 28, 3, false, IdFile.HARIAN, IdFile.RINCI)
        // Grup: langkah(16b) kalori(8b) - jarak(16b) detak(8b) - - spo2(8b) stres(8b)
        val kepala = byteArrayOf(0x9A.toByte(), 0x0C, 0xC0.toByte(), 0x0C, 0xC0.toByte())
        val menit = bb(20) { putShort(42); put(7); putShort(30); put(88.toByte()); put(97); put(40) }
        val m = Pengurai.harian(id, berkas(id, kepala + menit + menit))!!
        assertEquals(2, m.size)
        assertEquals(1_000_060L, m[1].waktu)
        with(m[0]) { assertEquals(42, langkah); assertEquals(7, kalori); assertEquals(30, jarakM); assertEquals(88, detak); assertEquals(97, spo2); assertEquals(40, stres) }
        assertNull(Pengurai.harian(id.copy(versi = 9), berkas(id, kepala)))
    }

    @Test fun data_terpotong_tidak_melempar() {
        for (sub in listOf(IdFile.HARIAN, IdFile.TIDUR, IdFile.TIDUR_TAHAP, IdFile.UKUR_MANUAL)) for (v in 1..5) for (n in 0..60) {
            val id = IdFile(1_000_000, 28, v, false, sub, 0); val f = berkas(id, ByteArray(n) { (it * 37 + n).toByte() })
            Pengurai.harian(id, f); Pengurai.tidur(id, f); Pengurai.tidurTahap(id, f)
            Pengurai.manual(id, f)
            Pengurai.gps(id, f); Pengurai.ringkasOlahraga(id, f)
        }
    }

    @Test fun tidur_dengan_tahap() {
        val id = IdFile(1_000_000, 28, 2, false, IdFile.TIDUR, 0)
        val paket = ByteBuffer.allocate(23).order(ByteOrder.LITTLE_ENDIAN).putInt(0xfffcfafb.toInt()).put(17).putLong(1_000_000).put(0).put(17)
            .order(ByteOrder.BIG_ENDIAN).putShort(6).putShort(((1 shl 12) or 30).toShort()).putShort(((2 shl 12) or 60).toShort()).array().copyOf(23)
        ByteBuffer.wrap(paket).putShort(21, ((3 shl 12) or 10).toShort())
        val isi = byteArrayOf(0xE0.toByte(), 1) + bb(8) { putInt(1_000_000); putInt(1_006_000) } + paket
        val t = Pengurai.tidur(id, berkas(id, isi))!!
        assertEquals(100, t.total)
        assertEquals(listOf(TahapTidur.RINGAN, TahapTidur.LELAP, TahapTidur.REM), t.tahap.map { it.jenis })
        assertEquals(1_001_800L, t.tahap[1].waktu)
    }

    @Test fun ringkasan_lari_jam() {
        val id = IdFile(1_798_109_162, 28, 2, true, 0x16, IdFile.RINGKAS)
        val isi = ByteArray(6) + bb(60) {
            putShort(1); putInt(1_798_109_162); putInt(1_798_110_387); putInt(1223); putInt(0); putInt(3037); putShort(254); putShort(228)
            putInt(383); putInt(0); putFloat(9.4f); putInt(3141); putShort(166); put(173.toByte()); put(190.toByte()); put(122); put(0)
        }
        val r = Pengurai.ringkasOlahraga(id, berkas(id, isi))!!
        assertEquals("Lari", r.jenis); assertEquals(3037, r.jarakM); assertEquals(1223L, r.aktif)
        assertEquals(3141, r.langkah); assertEquals(173, r.detakRata); assertEquals(190, r.detakMaks); assertEquals(254, r.kalori)
    }

    @Test fun ganti_bidang_menjaga_sisanya() {
        val asli = PbW().uint(1, 1).uint(2, 10).msg(8, PbW().uint(1, 1).uint(2, 45)).uint(99, 7).toBytes()
        val r = PbR(gantiBidang(asli, 2, PbW().uint(2, 30)))
        assertEquals(30, r.int(2)); assertEquals(1, r.int(1)); assertEquals(45, r.msg(8)?.int(2)); assertEquals(7, r.int(99))
        assertArrayEquals(asli, gantiBidang(asli, 50, PbW()))
    }

    @Test fun alarm_bolak_balik() {
        for (a in listOf(AlarmJam(3, 5, 30, true, 0), AlarmJam(1, 23, 0, false, 127), AlarmJam(2, 0, 5, true, 31, true)))
            assertEquals(a, Alarm.baca(PbR(PbW().uint(1, a.id).msg(2, Alarm.rincian(a)).toBytes())))
    }

    @Test fun cuaca_terurai_dan_kode_aman() {
        val c = Cuaca.urai("""{"current":{"temperature_2m":27.4,"relative_humidity_2m":88,"weather_code":3,"wind_speed_10m":5.2,"wind_direction_10m":120,"surface_pressure":1008.1,"uv_index":0.0},
            "daily":{"weather_code":[61],"temperature_2m_max":[31.6],"temperature_2m_min":[23.9],"sunrise":["2026-12-25T06:25"],"sunset":["2026-12-25T18:22"]},
            "hourly":{"temperature_2m":[27.0],"weather_code":[3],"wind_speed_10m":[5.0],"wind_direction_10m":[100]}}""")
        assertEquals(27, c.suhu); assertEquals(32, c.hari[0].maks); assertEquals(1, c.perJam.size)
        assertTrue((0..120).all { Cuaca.kodeJam(it) in 0..18 })
    }

    @Test fun alarm_hp_berikutnya_dan_simpan() {
        // 25 Desember 2026 hari Jumat.
        val kini = java.time.LocalDateTime.of(2026, 12, 25, 19, 0, 30)
        fun a(j: Int, m: Int, hari: Int) = com.kalawatch.link.AlarmJam(1, j, m, true, hari)
        val f = com.kalawatch.link.AlarmHp
        assertEquals(java.time.LocalDateTime.of(2026, 12, 25, 19, 1), f.berikutnya(a(19, 1, 0), kini))
        assertEquals(java.time.LocalDateTime.of(2026, 12, 26, 19, 0), f.berikutnya(a(19, 0, 0), kini))
        assertEquals(java.time.LocalDateTime.of(2026, 12, 28, 6, 0), f.berikutnya(a(6, 0, 0b0011111), kini))
        assertEquals(java.time.LocalDateTime.of(2027, 1, 1, 6, 0), f.berikutnya(a(6, 0, 0b0010000), kini))
        val l = listOf(a(6, 0, 31), com.kalawatch.link.AlarmJam(2, 21, 5, false, 0))
        assertEquals(l, f.urai(f.tulis(l))); assertTrue(f.urai("").isEmpty()); assertTrue(f.urai("1,99,0,1,0;rusak").isEmpty())
    }
}

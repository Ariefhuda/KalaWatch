package com.kalawatch

import com.kalawatch.geo.LatLon
import com.kalawatch.geo.geser
import com.kalawatch.sehat.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneOffset

class AnalisisTest {
    private val awal = 1_768_867_200L
    private val d = LocalDate.of(2026, 1, 20)

    /** Kepala file 8 byte yang tidak dibaca, isi, lalu 4 byte CRC. */
    private fun berkas(peta: List<Int>, bagian: List<Triple<Long, Int, (Int) -> ByteArray>>, kepala: Int, np: Int): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        o.write(ByteArray(8)); peta.forEach(o::write)
        bagian.forEach { (mulai, n, baris) ->
            val k = ByteBuffer.allocate(kepala).order(ByteOrder.LITTLE_ENDIAN); k.putInt(np, n); k.putInt(np + 4, mulai.toInt())
            o.write(k.array()); for (i in 0 until n) o.write(baris(i))
        }
        o.write(ByteArray(4))
        return o.toByteArray()
    }
    private fun id(sub: Int, versi: Int): IdFile {
        val b = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN); b.putInt(awal.toInt()); b.put(0); b.put(versi.toByte()); b.put((0x80 or (sub shl 2)).toByte())
        return IdFile.baca(b.array())
    }

    @Test fun rincian_lari_dengan_jeda() {
        val f = berkas(listOf(0xEC, 0xCC, 0xC0), listOf(
            Triple(awal, 60) { i -> byteArrayOf(0x12, (100 + i).toByte(), 0, 25, 90) },
            Triple(awal + 300, 30) { _ -> byteArrayOf(0x03, 0, 0, (128 + 10).toByte(), 90) },
        ), 13, 4)
        val x = Pengurai.rinciOlahraga(id(0x16, 2), f)!!
        assertEquals(90, x.size); assertEquals(159, x[59].detak); assertNull(x[60].detak)
        assertEquals(awal + 300, x[60].waktu); assertEquals(60 * 2 + 30 * 3, x.sumOf { it.langkah!! })
    }

    @Test fun rincian_rusak_atau_asing_ditolak() {
        val baris = { _: Int -> byteArrayOf(120, 1) }
        assertEquals(40, Pengurai.rinciOlahraga(id(0x08, 1), berkas(listOf(0xC0), listOf(Triple(awal, 40, baris)), 8, 0))!!.size)
        assertNull(Pengurai.rinciOlahraga(id(0x08, 2), berkas(listOf(0xC0), listOf(Triple(awal, 40, baris)), 8, 0)))
        assertNull(Pengurai.rinciOlahraga(id(0x08, 1), berkas(listOf(0xCC), listOf(Triple(awal, 40, baris)), 8, 0)))
        assertNull(Pengurai.rinciOlahraga(id(0x08, 1), berkas(listOf(0xC0), listOf(Triple(awal, 40, baris)), 8, 0).copyOf(50)))
        assertNull(Pengurai.rinciOlahraga(id(0x08, 1), berkas(listOf(0xC0), listOf(Triple(5L, 40, baris)), 8, 0)))
    }

    @Test fun zona_beban_dan_pulih() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 5), listOf(99, 100, 120, 140, 160, 180, 215).map { Latihan.zona(it, 200) })
        assertEquals(180, Latihan.batasBawah(5, 200)); assertEquals(187, Latihan.detakMaks(30)); assertEquals(195, Latihan.detakMaks(30, 195))
        // Sepuluh menit di zona 4, lalu turun 30 bpm dalam semenit.
        val x = (0L until 600).map { DetikOlahraga(awal + it, 165) } + (0L..60).map { DetikOlahraga(awal + 600 + it, (165 - it / 2).toInt()) }
        val h = Latihan.olah(x, 200)!!
        assertEquals(10.0, h.menitZona[3], 0.3); assertTrue(h.beban in 40..44); assertTrue(h.pulih!! in 28..31)
        assertNull(Latihan.olah(x.take(20), 200))
        // Jeda setengah jam bukan latihan.
        assertTrue(Latihan.olah(x.take(100) + x.take(100).map { it.copy(waktu = it.waktu + 1800) }, 200)!!.menitZona.sum() < 4)
    }

    @Test fun kesiapan_jujur_soal_data() {
        fun h(i: Long, tidur: Int?, detak: Int?, beban: Int = 0) = HariSehat(d.minusDays(i), langkah = 100, tidurMenit = tidur, detakIstirahat = detak, beban = beban)
        assertNull(Kesiapan.hitung(listOf(HariSehat(d)))); assertNull(Kesiapan.hitung(emptyList()))
        // Detak saja tanpa pembanding belum cukup.
        assertNull(Kesiapan.hitung(listOf(h(1, null, 60), h(0, null, 61))))
        val biasa = (10L downTo 1L).map { h(it, 460, 60) }
        val segar = Kesiapan.hitung(biasa + h(0, 480, 59))!!; assertTrue(segar.skor >= 90); assertTrue(segar.kurang.isEmpty())
        val capek = Kesiapan.hitung(biasa.dropLast(1) + h(1, 300, 60, 250) + h(0, 290, 70))!!; assertTrue("${capek.skor}", capek.skor < 35)
        assertTrue(Kesiapan.hitung(listOf(h(0, 480, 60)))!!.kurang.single().contains("0 dari 5"))
        assertEquals("Cek dulu kondisimu", Kesiapan.hitung(biasa + h(0, 480, 59).copy(spo2Rendah = 3))!!.judul)
    }

    @Test fun pola_hanya_yang_jelas() {
        val acak = java.util.Random(7)
        val jelas = (30L downTo 0L).map { i -> val lama = i % 2 == 0L; HariSehat(d.minusDays(i), tidurMenit = if (lama) 480 + acak.nextInt(20) else 330 + acak.nextInt(20), detakIstirahat = (if (lama) 58 else 66) + acak.nextInt(3)) }
        val p = PencariPola.cari(jelas).first(); assertTrue(p.judul, "detak istirahat lebih rendah" in p.judul)
        assertTrue(PencariPola.cari(jelas.takeLast(10)).isEmpty())
        // Data acak tanpa hubungan jarang boleh menghasilkan pola.
        val palsu = (0 until 200).count { n -> val r = java.util.Random(n.toLong()); PencariPola.cari((40L downTo 0L).map { HariSehat(d.minusDays(it), langkah = 3000 + r.nextInt(9000), tidurMenit = 300 + r.nextInt(240), detakIstirahat = 55 + r.nextInt(15), stres = 20 + r.nextInt(40), olahragaMenit = r.nextInt(30)) }).isNotEmpty() }
        assertTrue("$palsu dari 200", palsu < 20)
    }

    @Test fun laporan_dan_csv() {
        val l = Laporan.susun((14L downTo 0L).map { HariSehat(d.minusDays(it), langkah = if (it > 7) 4000 else 6000, tidurMenit = if (it > 7) null else 420) })!!
        assertEquals("6.000", l.baris[0].kini); assertEquals("Naik 2.000", l.baris[0].ket); assertNull(l.baris[1].ket); assertEquals("7 jam", l.baris[1].kini); assertNull(l.baris[2].kini)
        assertNull(Laporan.susun((3L downTo 0L).map { HariSehat(d.minusDays(it), langkah = 1, olahragaMenit = 30) })!!.baris[4].ket)
        val csv = Laporan.csvOlahraga(listOf(Lari(1, awal, awal + 600, "Lari", "hp", 1500.0, 600, emptyList())), ZoneOffset.UTC) { HasilLatihan(listOf(1.0, 2.0, 3.0, 4.0, 0.5), 30, null) }
        assertEquals("2026-01-20 00:00;Lari;HP;1,50;10,00;;;;;1,00;2,00;3,00;4,00;0,50;30", csv.lines()[1].trim())
        assertEquals(2, Laporan.csvMenit(listOf(Menit(awal, 0, 0, 0, null, null, null), Menit(awal + 60, 5, 0, 3, 80, null, null)), ZoneOffset.UTC).trim().lines().size)
    }

    @Test fun pelatih_sabar_dan_tidak_cerewet() {
        val p = Pelatih(ModePelatih.DETAK, 150, 0)
        val aba = (0..180).filter { p.periksa(it * 1000L, 160, null) != null }
        assertEquals(listOf(8, 68, 128), aba)
        val q = Pelatih(ModePelatih.DETAK, 150, 0)
        assertTrue((0..100).all { q.periksa(it * 1000L, if (it % 5 == 0) 140 else 160, null) == null })
        val r = Pelatih(ModePelatih.PACE, 0, 360)
        assertNull(r.periksa(0, null, null)); assertNull(r.periksa(1_000, null, 400.0)); assertEquals(Aba.CEPAT, r.periksa(17_000, null, 400.0))
        assertNull(Pelatih(ModePelatih.PACE, 0, 360).run { periksa(0, null, 370.0); periksa(20_000, null, 370.0) })
    }

    @Test fun pace_kini_mengabaikan_berhenti() {
        val t = (0..20).map { val p = geser(LatLon(3.58, 98.67), 90.0, it * 9.0); TitikGps(awal + it * 3, p.lat, p.lon) }
        assertEquals(333.0, Pelatih.paceKini(t, awal + 60)!!, 6.0)
        assertNull(Pelatih.paceKini(t, awal + 80)); assertNull(Pelatih.paceKini(t.take(2), awal + 3))
    }

    @Test fun gpx_membawa_detak() {
        val l = Lari(1, awal, awal + 60, "Lari", "jam", 100.0, 60, listOf(TitikGps(awal, 3.58, 98.67), TitikGps(awal + 30, 3.581, 98.67)))
        val x = com.kalawatch.nav.gpx(l, listOf(DetikOlahraga(awal, 120), DetikOlahraga(awal + 10, 130)))
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(x.byteInputStream())
        val hr = doc.getElementsByTagNameNS("http://www.garmin.com/xmlschemas/TrackPointExtension/v1", "hr")
        assertEquals(1, hr.length); assertEquals("120", hr.item(0).textContent)
    }
}

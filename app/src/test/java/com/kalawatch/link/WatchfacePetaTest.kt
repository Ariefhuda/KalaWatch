package com.kalawatch.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

class WatchfacePetaTest {
    private fun sumber(n: String) = javaClass.classLoader!!.getResourceAsStream(n)!!.readBytes()

    private val semua = listOf("kala_peta.face", "kala_luncur.face")

    @Test fun petaTerbacaKembaliPersis() = semua.forEach { nama ->
        val cetakan = sumber(nama)
        val img = ImageIO.read(javaClass.classLoader!!.getResourceAsStream("contoh_peta.png"))
        val px = IntArray(390 * 450).also { img.getRGB(0, 0, 390, 450, it, 0, 390) }
        val hasil = WatchfacePeta.buat(cetakan, px, "167210065")
        assertEquals(cetakan.size, hasil.size)
        // Peta sungguhan cukup dihaluskan sedikit. Kalau perlu lebih dari 4 piksel, jalannya mulai rusak.
        val rata = WatchfacePeta.palet(px); val jadi = latar(hasil)
        val tipis = (1..4).firstOrNull { WatchfacePeta.keRgb565(if (it == 1) rata else WatchfacePeta.haluskan(rata, it)).contentEquals(jadi) }
        println("$nama: penghalusan $tipis")
        assertTrue(nama, tipis != null)
    }

    /** Jam tidak menampilkan gambar dari file besar. Yang terbukti tampil: 61 KB. */
    @Test fun cetakanCukupKecilUntukJam() = semua.forEach { assertTrue("$it ${sumber(it).size}", sumber(it).size <= 64_536) }

    /** Tanpa ruang sisa, hasilnya harus sama byte demi byte dengan compiler. */
    @Test fun encoderSamaDenganCompiler() {
        val d = sumber("kala_peta.face"); val o = WatchfacePeta.offsetLatar(d)
        val n = java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(o + 8)
        assertArrayEquals(d.copyOfRange(o + 20, o + 12 + n), WatchfacePeta.rleTepat(latar(d), n - 8))
    }

    private fun latar(d: ByteArray): ByteArray {
        val o = WatchfacePeta.offsetLatar(d)
        val n = java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(o + 8)
        return WatchfacePeta.uraiRle(d.copyOfRange(o + 12, o + 12 + n))
    }

    /** Aliran buatan compiler sendiri harus bisa diurai jadi satu layar penuh. */
    @Test fun pengurasiCocokDenganCompiler() = semua.forEach { assertEquals(390 * 450 * 2, latar(sumber(it)).size) }

    @Test fun panahMeluncurMengikutiRute() {
        val a = com.kalawatch.geo.LatLon(3.59, 98.67); val b = com.kalawatch.geo.geser(a, 0.0, 20.0); val c = com.kalawatch.geo.geser(b, 90.0, 500.0)
        val isi = com.kalawatch.nav.PetaJam.Isi(listOf(a, b, c), a, 0.0, null, "", "", "", kecepatan = 12.0)
        val t = com.kalawatch.nav.PetaJam.titikLuncur(isi)
        assertEquals(WatchfacePeta.BINGKAI, t.size)
        // 11 bingkai x 0,2 detik x 12 m/detik = 26,4 m: 20 m ke utara, lalu 6,4 m ke timur.
        assertEquals(6.4, com.kalawatch.geo.jarak(b, t.last()), 0.5)
        assertTrue(com.kalawatch.nav.PetaJam.titikLuncur(isi.copy(kecepatan = 0.0)).all { com.kalawatch.geo.jarak(it, a) < 0.1 })
    }

    @Test fun bingkaiPanahMasukKeFile() {
        val c = sumber("kala_luncur.face")
        assertEquals(WatchfacePeta.BINGKAI, WatchfacePeta.bingkai(c).size)
        assertTrue(WatchfacePeta.bingkai(sumber("kala_peta.face")).isEmpty())
        // Lurus, belok tajam, keluar kotak, dan di sudut layar: semuanya harus lolos pemeriksaan di buat().
        for (jalur in listOf(List(20) { 195 to 288 - 4 * it }, List(20) { 195 + 2 * it to 288 - 2 * it }, List(20) { 195 - 30 * it to 288 }, List(20) { 0 to 0 }, List(20) { 389 to 449 }))
            WatchfacePeta.buat(c, IntArray(390 * 450), "167210065", jalur)
        val (_, _, g) = WatchfacePeta.susunBingkai(List(20) { 195 to 288 - 2 * it })
        assertEquals(WatchfacePeta.BINGKAI, g.distinct().size)
    }

    /** Di jam, piksel transparan di bingkai panah tampil sebagai kotak putih. Jadi semuanya harus pejal dan sewarna dengan petanya. */
    @Test fun bingkaiPanahMenyatuDenganPeta() {
        val c = sumber("kala_luncur.face")
        val r = java.util.Random(2)
        val ramai = IntArray(390 * 450) { i -> if (i / 390 !in 200..340 || i % 390 !in 130..260) 0x07080D else if ((i % 390 / 7 + i / 390 / 5) % 3 == 0) 0x6A738C else if (r.nextInt(9) == 0) 0xF6C453 else 0x07080D }
        for (px in listOf(IntArray(390 * 450) { 0xF6C453 }, ramai)) {
            val d = WatchfacePeta.buat(c, px, "167210065", List(14) { 195 to 288 - 2 * it })
            for (b in WatchfacePeta.bingkai(d)) {
                val m = WatchfacePeta.uraiRle(d.copyOfRange(b.first - 8, b.last + 1))
                assertEquals(WatchfacePeta.PANAH_LEBAR * WatchfacePeta.PANAH_TINGGI * 4, m.size)
                assertTrue((3 until m.size step 4).all { m[it] == 0xFF.toByte() })
                if (px !== ramai) assertTrue(m[2].toInt() and 0xff > 0xE0 && m[0].toInt() and 0xff < 0x70)
            }
        }
    }

    /** Jalan di bawah panah tidak boleh hilang: tepi kotaknya harus sama persis dengan peta di sekitarnya. */
    @Test fun jalanDiBawahPanahTidakTerpotong() {
        val c = sumber("kala_luncur.face")
        // Jalan miring selebar 16 piksel dengan rute emas di tengahnya, melewati posisi panah.
        val px = IntArray(390 * 450) { i -> val x = i % 390; val y = i / 390; val d = x - 195 - (y - 288) / 3; if (d in -4..4) 0xF6C453 else if (d in -8..8) 0x6A738C else 0x07080D }
        val d = WatchfacePeta.buat(c, px, "167210065", List(12) { 195 to 288 - 2 * it })
        val b = WatchfacePeta.bingkai(d)[0]; val m = WatchfacePeta.uraiRle(d.copyOfRange(b.first - 8, b.last + 1))
        val (kiri, atas, _) = WatchfacePeta.susunBingkai(List(12) { 195 to 288 - 2 * it })
        for (y in listOf(0, WatchfacePeta.PANAH_TINGGI - 1)) for (x in 0 until WatchfacePeta.PANAH_LEBAR) {
            val warna = px[(atas + y) * 390 + kiri + x]; val o = 4 * (y * WatchfacePeta.PANAH_LEBAR + x)
            assertTrue("$x,$y", Math.abs((m[o + 2].toInt() and 0xff) - (warna shr 16 and 0xff)) < 12)
        }
    }

    /** Peta seramai apa pun tetap harus jadi, bukan gagal di tengah navigasi. */
    @Test fun petaSangatRamaiTetapMuat() {
        val r = java.util.Random(1)
        val px = IntArray(390 * 450) { i -> if (i / 390 < 334) r.nextInt() else 0 }
        WatchfacePeta.buat(sumber("kala_peta.face"), px, "167210065")
    }

    @Test fun idBisaDiganti() {
        val cetakan = sumber("kala_peta.face")
        val hasil = WatchfacePeta.buat(cetakan, IntArray(390 * 450) { 0xFF000000.toInt() }, "167210066")
        assertEquals("167210066", FileWatchface.periksa(hasil)?.first)
    }

    @Test fun rleTepatPanjang() {
        val m = ByteArray(2000) { (it / 6).toByte() }
        for (t in listOf(1500, 2100, 2997, 3000)) {
            val a = WatchfacePeta.rleTepat(m, t)!!
            assertEquals(t, a.size)
            val dgnKepala = byteArrayOf(0xe0.toByte(), 0x21, 0xa5.toByte(), 0x5a) +
                java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt((m.size shl 4) or 2).array() + a
            assertArrayEquals(m, WatchfacePeta.uraiRle(dgnKepala))
        }
    }

    @Test fun petaTidakPernahMemakaiNomorYangSedangAktif() {
        fun wf(id: String, aktif: Boolean) = WfInfo(id = id, nama = "", aktif = aktif, bisaDihapus = true)
        assertEquals("167210065", WatchfaceNav.pilihId(emptyList()))
        assertEquals("167210066", WatchfaceNav.pilihId(listOf(wf("265210011", false), wf("167210065", true))))
        assertEquals("167210067", WatchfaceNav.pilihId(listOf(wf("167210066", true))))
        assertEquals("167210067", WatchfaceNav.pilihId(listOf(wf("167210065", false), wf("167210066", true))))
        // Daftar basi: 65 baru saja dipasang tapi belum muncul di daftar.
        assertEquals("167210067", WatchfaceNav.pilihId(listOf(wf("167210066", true)), terpasang = "167210065"))
        // Semua nomor masih ada di jam: tetap bukan yang aktif.
        val penuh = (5..8).map { wf("16721006$it", it == 8) }
        assertEquals("167210065", WatchfaceNav.pilihId(penuh))
    }
}

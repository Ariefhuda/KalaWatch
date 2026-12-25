package com.kalawatch.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.imageio.ImageIO

class WatchfacePetaTest {
    private fun sumber(n: String) = javaClass.classLoader!!.getResourceAsStream(n)!!.readBytes()

    private val semua = listOf("kala_peta.face", "kala_nav.face", "kala_lari.face")

    @Test fun petaAsliTerbacaKembaliTanpaKehilanganWarna() = semua.forEach { nama ->
        val cetakan = sumber(nama)
        val img = ImageIO.read(javaClass.classLoader!!.getResourceAsStream("contoh_peta.png"))
        val px = IntArray(390 * 450).also { img.getRGB(0, 0, 390, 450, it, 0, 390) }
        val hasil = WatchfacePeta.buat(cetakan, px, "167210065")
        assertEquals(cetakan.size, hasil.size)
        assertArrayEquals(nama, WatchfacePeta.keRgb565(px), latar(hasil))
    }

    private fun latar(d: ByteArray): ByteArray {
        val o = WatchfacePeta.offsetLatar(d)
        val n = java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(o + 8)
        return WatchfacePeta.uraiRle(d.copyOfRange(o + 12, o + 12 + n))
    }

    /** Aliran buatan compiler sendiri harus bisa diurai jadi satu layar penuh. */
    @Test fun pengurasiCocokDenganCompiler() = semua.forEach { assertEquals(390 * 450 * 2, latar(sumber(it)).size) }

    @Test(expected = WatchfacePeta.Galat::class) fun gambarTerlaluRumitDitolak() {
        val r = java.util.Random(1)
        WatchfacePeta.buat(sumber("kala_peta.face"), IntArray(390 * 450) { r.nextInt() }, "167210065")
    }

    @Test fun idBisaDiganti() {
        val cetakan = sumber("kala_peta.face")
        val hasil = WatchfacePeta.buat(cetakan, IntArray(390 * 450) { 0xFF000000.toInt() }, "167210066")
        assertEquals("167210066", FileWatchface.periksa(hasil)?.first)
    }

    @Test fun rleTepatPanjang() {
        val m = ByteArray(2000) { (it * 7).toByte() }
        for (t in listOf(2008, 2100, 2999, 3000)) {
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
        assertEquals("167210065", WatchfaceNav.pilihId(listOf(wf("167210066", true))))
        assertEquals("167210065", WatchfaceNav.pilihId(listOf(wf("167210065", false), wf("167210066", true))))
    }

    @Test fun tempatDekatDiAtasTempatJauh() {
        val medan = com.kalawatch.geo.LatLon(3.59, 98.67)
        val jauh = com.kalawatch.data.Tempat("jauh", "", com.kalawatch.geo.LatLon(-2.5, 140.7))
        val dekat = com.kalawatch.data.Tempat("dekat", "", com.kalawatch.geo.LatLon(3.60, 98.70))
        assertEquals(listOf("dekat", "jauh"), com.kalawatch.data.GeocodeClient.urutkan(listOf(jauh, dekat, jauh), medan).map { it.nama })
    }
}

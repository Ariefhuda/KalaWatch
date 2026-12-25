package com.kalawatch

import com.kalawatch.sehat.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AsistenTest {
    private val d = LocalDate.of(2026, 1, 20)
    private fun minggu(kini: HariSehat, istirahat: Int = 60) =
        (7L downTo 1L).map { HariSehat(d.minusDays(it), langkah = 5000, detakIstirahat = istirahat, tidurMenit = 450) } + kini
    private fun temuan(h: HariSehat, k: String) = Asisten.nilai(minggu(h), 8000, 18).first { it.kunci == k }

    @Test fun oksigen_rendah_berulang_perlu_dicek_tapi_satu_bacaan_tidak() {
        assertEquals(Tingkat.PERHATIAN, temuan(HariSehat(d, spo2Rata = 90, spo2Min = 86, spo2Rendah = 3), "spo2").tingkat)
        assertEquals(Tingkat.SARAN, temuan(HariSehat(d, spo2Rata = 97, spo2Min = 88, spo2Rendah = 1), "spo2").tingkat)
        assertEquals(Tingkat.BAIK, temuan(HariSehat(d, spo2Rata = 97, spo2Min = 95), "spo2").tingkat)
    }

    @Test fun detak_dibandingkan_dengan_kebiasaan_sendiri() {
        assertEquals(Tingkat.SARAN, temuan(HariSehat(d, detakIstirahat = 70), "detak").tingkat)
        assertEquals(Tingkat.BAIK, temuan(HariSehat(d, detakIstirahat = 62), "detak").tingkat)
        val baru = Asisten.nilai(listOf(HariSehat(d, detakIstirahat = 90)), 8000).first { it.kunci == "detak" }
        assertEquals(Tingkat.INFO, baru.tingkat)
    }

    @Test fun tanpa_data_tidak_mengarang() {
        val kosong = listOf(HariSehat(d))
        assertTrue(Asisten.nilai(kosong, 8000).none { it.kunci in listOf("spo2", "detak", "tidur", "stres") })
        assertTrue(Asisten.jawab("oksigen darahku?", kosong, 8000).startsWith("Belum ada"))
        assertTrue("belum bisa menilai" in Asisten.jawab("boleh lari hari ini?", kosong, 8000))
        assertTrue("belum bisa menilai" in Asisten.jawab("boleh lari hari ini?", listOf(HariSehat(d, detakIstirahat = 74)), 8000))
        Asisten.nilai(emptyList(), 8000); Asisten.jawab("gimana kondisiku", emptyList(), 8000)
    }

    @Test fun gejala_darurat_selalu_diarahkan_ke_pertolongan() {
        val sehat = minggu(HariSehat(d, spo2Rata = 98, spo2Min = 97, detakIstirahat = 60))
        listOf("dada sakit abis lari", "kok SESAK ya", "oksigen normal tapi sesak napas").forEach { assertTrue(it, "119" in Asisten.jawab(it, sehat, 8000)) }
    }

    @Test fun detak_saat_bergerak_tidak_dihitung_istirahat() {
        val awal = 1_768_867_200L
        val lari = (0 until 30).map { Menit(awal + it * 60, 150, 0, 0, 160, null, null) }
        val diam = (60 until 90).map { Menit(awal + it * 60, 0, 0, 0, 62, null, null) }
        val h = Asisten.ringkas(d, lari + diam, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(62, h.detakIstirahat); assertEquals(160, h.detakMaks); assertEquals(0, h.detakTinggiDiam)
        val tinggi = Asisten.ringkas(d, diam.map { it.copy(detak = 125) }, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(Tingkat.PERHATIAN, Asisten.nilai(listOf(tinggi), 8000).first().tingkat)
    }

    @Test fun ringkasan_untuk_ai_menandai_data_kosong() {
        val s = Asisten.ringkasanTeks(minggu(HariSehat(d, langkah = 100)), 8000)
        assertTrue("2026-01-20 | 100 | - |" in s)
    }
}

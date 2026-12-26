package com.kalawatch.sehat

import android.content.Context
import com.kalawatch.link.Jam
import com.kalawatch.link.Setelan
import java.time.LocalDate
import java.time.LocalTime

/** Mengirim kesiapan pagi dan temuan yang perlu diperhatikan ke jam, sekali per jenis per hari. */
object Pengingat {
    fun periksa(ctx: Context) {
        val set = Setelan(ctx)
        if (!set.pengingatSehat && !set.kabarPagi || !Jam.siap) return
        val app = ctx.applicationContext
        Thread {
            runCatching {
                val hari = LocalDate.now()
                val g = Gudang.ambil(app)
                val data = Asisten.muat(g, set.umur)
                val sp = app.getSharedPreferences("pengingat", Context.MODE_PRIVATE)
                if (set.kabarPagi && sp.getString("pagi", "") != "$hari" && sudahBangun(g, data.last())) Kesiapan.hitung(data)?.let { k ->
                    val isi = k.bagian.joinToString(", ") { "${it.nama.lowercase()} ${it.ket}" }.replaceFirstChar(Char::uppercase)
                    if (Jam.notifikasi(app.packageName, "Kala Watch", "Kesiapan ${k.skor}/100, ${k.judul.lowercase()}", "${k.saran} $isi.")) sp.edit().putString("pagi", "$hari").apply()
                }
                if (!set.pengingatSehat) return@runCatching
                val temuan = Asisten.nilai(data, set.targetLangkah, LocalTime.now().hour).filter { it.tingkat == Tingkat.PERHATIAN }
                temuan.filter { sp.getString(it.kunci, "") != "$hari" }.forEach {
                    if (Jam.notifikasi(app.packageName, "Kala Watch", it.judul, it.isi)) sp.edit().putString(it.kunci, "$hari").apply()
                }
            }.onFailure { Jam.log("Pengingat gagal: ${it.javaClass.simpleName}") }
        }.start()
    }

    /** Pagi, tidurnya sudah selesai 20 menit lebih, dan sudah mulai bergerak. Tidur yang masih jalan juga dikirim jam. */
    private fun sudahBangun(g: Gudang, h: HariSehat): Boolean {
        if (LocalTime.now().hour !in 4..11 || h.langkah < 30) return false
        val kini = System.currentTimeMillis() / 1000
        val akhir = g.tidurSelesaiAntara(kini - 12 * 3600, kini + 60).maxOfOrNull { it.selesai } ?: return false
        return kini - akhir >= 20 * 60
    }
}

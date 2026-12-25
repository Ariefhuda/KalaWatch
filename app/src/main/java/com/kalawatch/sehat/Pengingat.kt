package com.kalawatch.sehat

import android.content.Context
import com.kalawatch.link.Jam
import com.kalawatch.link.Setelan
import java.time.LocalDate
import java.time.LocalTime

/** Mengirim temuan yang perlu diperhatikan ke jam, sekali per jenis per hari. Mati sampai dinyalakan pengguna. */
object Pengingat {
    fun periksa(ctx: Context) {
        val set = Setelan(ctx)
        if (!set.pengingatSehat || !Jam.siap) return
        val app = ctx.applicationContext
        Thread {
            runCatching {
                val hari = LocalDate.now()
                val temuan = Asisten.nilai(Asisten.muat(Gudang.ambil(app)), set.targetLangkah, LocalTime.now().hour).filter { it.tingkat == Tingkat.PERHATIAN }
                val sp = app.getSharedPreferences("pengingat", Context.MODE_PRIVATE)
                temuan.filter { sp.getString(it.kunci, "") != "$hari" }.forEach {
                    if (Jam.notifikasi(app.packageName, "Kala Watch", it.judul, it.isi)) sp.edit().putString(it.kunci, "$hari").apply()
                }
            }.onFailure { Jam.log("Pengingat gagal: ${it.javaClass.simpleName}") }
        }.start()
    }
}

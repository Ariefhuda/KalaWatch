package com.kalawatch.link

import android.os.Handler
import android.os.Looper

/**
 * Pola getar untuk kiri dan kanan. Redmi Watch 3 firmware 1.1.40 menolak getaran khusus (2/46 dan 2/59 dijawab
 * "tidak dikenal"), jadi polanya disusun dengan menyalakan dan menghentikan getar "cari jam".
 */
object Getar {
    /** Urutan milidetik: getar, diam, getar, dan seterusnya. Selalu berakhir dengan getar. */
    enum class Pola(vararg val ms: Long) {
        KIRI(1_300),
        KANAN(450, 550, 450),
        LAIN(450, 550, 450, 550, 450),
    }

    private val utama = Handler(Looper.getMainLooper())

    /** @return false kalau jam sedang tidak tersambung. */
    fun kirim(p: Pola): Boolean {
        utama.removeCallbacksAndMessages(null)
        if (!Jam.getarkan(true)) return false
        var t = 0L
        p.ms.forEachIndexed { i, ms -> t += ms; utama.postDelayed({ Jam.getarkan(i % 2 == 1) }, t) }
        // Kalau perintah berhentinya hilang di jalan, jam tidak boleh terus bergetar.
        utama.postDelayed({ Jam.getarkan(false) }, t + 700)
        return true
    }
}

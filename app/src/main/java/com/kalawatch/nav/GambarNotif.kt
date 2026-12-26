package com.kalawatch.nav

import android.app.Service
import android.graphics.Bitmap
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.kalawatch.geo.jarak
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Peta untuk notifikasi navigasi dan rekaman. Hanya digambar saat layar HP menyala dan posisinya sudah bergeser. */
class GambarNotif(private val service: Service, private val lingkup: CoroutineScope) {
    private var gambar: Bitmap? = null
    private var kecil: Bitmap? = null
    private var terakhir: PetaJam.Isi? = null
    private var waktu = 0L
    private var sibuk = false
    private val layar = service.getSystemService(PowerManager::class.java)

    fun minta(isi: PetaJam.Isi) {
        val kini = System.currentTimeMillis()
        val t = terakhir
        if (sibuk || !layar.isInteractive || kini - waktu < 8_000) return
        if (t != null && gambar != null && jarak(t.posisi, isi.posisi) < 12 && t.belokan == isi.belokan) return
        sibuk = true; waktu = kini
        lingkup.launch {
            try {
                PetaJam.gambarLebar(service, isi)?.let { b ->
                    gambar = b
                    kecil = Bitmap.createBitmap(b, (b.width - b.height) / 2, 0, b.height, b.height)
                    terakhir = isi
                }
            } finally { sibuk = false }
        }
    }

    fun pasang(n: NotificationCompat.Builder): NotificationCompat.Builder {
        val g = gambar ?: return n
        return n.setLargeIcon(kecil).setStyle(NotificationCompat.BigPictureStyle().bigPicture(g).bigLargeIcon(null as Bitmap?))
    }
}

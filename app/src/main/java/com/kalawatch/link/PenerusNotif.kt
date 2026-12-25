package com.kalawatch.link

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Meneruskan notifikasi HP ke jam lewat koneksi langsung (tanpa Mi Fitness). */
class PenerusNotif : NotificationListenerService() {
    private val terakhir = HashMap<String, Pair<String, Long>>()

    override fun onListenerConnected() = Musik.mulai(this)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!Jam.siap || !Setelan(this).teruskanNotif) return
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName || sbn.packageName in ABAIKAN || sbn.packageName in Setelan(this).dibisukan) return
        if (sbn.packageName == GOOGLE_MAPS && sbn.isOngoing) { petunjukMaps(n); return }
        // Panggilan masuk berstatus "berjalan", tapi justru paling penting sampai ke jam.
        val panggilan = n.category == Notification.CATEGORY_CALL && n.fullScreenIntent != null
        if ((sbn.isOngoing && !panggilan) || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_PROGRESS) return

        val e = n.extras
        val judul = (e.getCharSequence(Notification.EXTRA_TITLE) ?: "").toString().trim()
        val isi = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString().trim()
        if (judul.isEmpty() && isi.isEmpty()) return

        // Aplikasi chat sering memperbarui notifikasi yang sama; jangan kirim isi yang sama dua kali.
        val kunci = sbn.key
        val sekarang = System.currentTimeMillis()
        val tanda = "$judul|$isi"
        terakhir[kunci]?.let { (t, w) -> if (t == tanda && sekarang - w < 60_000) return }
        terakhir[kunci] = tanda to sekarang
        if (terakhir.size > 200) terakhir.keys.take(100).forEach { terakhir.remove(it) }

        val namaApp = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)
        Jam.notifikasi(sbn.packageName, namaApp, judul.ifEmpty { namaApp }, isi.take(500), id = (sbn.key.hashCode() and 0x7FFFFFFF))
    }

    private var mapsTerakhir = ""
    private var mapsWaktu = 0L

    /** Navigasi Google Maps memperbarui notifikasinya tiap beberapa detik; jam cukup dikabari saat petunjuknya berganti. */
    private fun petunjukMaps(n: Notification) {
        if (!Setelan(this).teruskanGoogleMaps || com.kalawatch.nav.NavRepository.sesi.value != null) return
        val judul = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val isi = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (judul.isEmpty() || !judul.any { it.isDigit() } && isi.isEmpty()) return
        // Jarak berubah terus, jadi yang dibandingkan hanya bagian petunjuknya.
        val inti = "$judul|$isi".replace(Regex("""[\d.,]+\s*(km|m|ft|mi)\b"""), "")
        val dekat = Regex("""^(\d{1,2}|1\d\d) m\b""").containsMatchIn(judul)
        val kunci = "$inti|$dekat"
        val kini = System.currentTimeMillis()
        if (kunci == mapsTerakhir || kini - mapsWaktu < 4_000) return
        mapsTerakhir = kunci; mapsWaktu = kini
        Jam.notifikasi(GOOGLE_MAPS, "Google Maps", judul, isi, id = 77)
    }

    companion object {
        private const val GOOGLE_MAPS = "com.google.android.apps.maps"
        private val ABAIKAN = setOf("android", "com.android.systemui", "com.xiaomi.wearable", "com.mi.health")
    }
}

package com.kalawatch.watch

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kalawatch.R
import com.kalawatch.data.Langkah
import com.kalawatch.geo.formatJarak
import android.graphics.Bitmap
import com.kalawatch.geo.LatLon
import com.kalawatch.link.Jam
import com.kalawatch.nav.NavRepository
import com.kalawatch.nav.Pengaturan
import com.kalawatch.nav.PetaMini
import com.kalawatch.nav.kalimatLengkap
import com.kalawatch.nav.panahDari

/**
 * Pengirim petunjuk ke Redmi Watch 3.
 *
 * Kita tidak bicara Bluetooth langsung ke jam. Kita memasang notifikasi biasa di HP, lalu Mi Fitness
 * meneruskannya lewat Bluetooth ke jam, dan jam bergetar. Notifikasi lama dihapus dan diganti notifikasi
 * baru (nomor baru), karena Mi Fitness sering tidak meneruskan notifikasi yang hanya diperbarui.
 */
class WatchNotifier(private val context: Context) {
    private val nm = NotificationManagerCompat.from(context)
    private val pengaturan = Pengaturan(context)
    private var idTerakhir = 0

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(KANAL, "Petunjuk ke jam", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Petunjuk belokan saat jam tidak tersambung langsung"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 120, 250)
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    /** Petunjuk manuver: judul "⬅️ 200 m", isi "Belok kiri · Jl. Sudirman". */
    fun kirimManuver(l: Langkah, jarakMeter: Double, tambahan: String? = null) {
        val p = panahDari(l)
        val panah = if (pengaturan.teksSaja) p.teks else p.emoji
        val isi = listOfNotNull(kalimatLengkap(l), tambahan).joinToString("\n")
        kirim("$panah ${formatJarak(jarakMeter)}", isi, petaSekarang(l.lokasi))
    }

    /** Peta mini dari keadaan navigasi saat ini, dibekukan saat petunjuk dikirim. */
    private fun petaSekarang(belokan: LatLon?): ((Int) -> Bitmap)? {
        val sesi = NavRepository.sesi.value ?: return null
        val k = NavRepository.kemajuan.value
        val pos = k?.titikDiRute ?: NavRepository.posisi.value?.titik ?: return null
        val arah = k?.arahRute ?: NavRepository.posisi.value?.arah?.toDouble() ?: 0.0
        val rute = sesi.rute.titik
        return { ukuran -> PetaMini.gambar(ukuran, rute, pos, arah, belokan) }
    }

    /**
     * @param peta kalau ada, gambar ini dipakai sebagai ikon notifikasi di jam (peta mini).
     */
    fun kirim(judul: String, isi: String, peta: ((Int) -> Bitmap)? = null) {
        if (!pengaturan.kirimKeJam) return
        // Kalau Kala Watch tersambung langsung ke jam, kirim lewat Bluetooth tanpa Mi Fitness.
        if (Jam.siap) {
            // Satu kartu saja: hapus petunjuk sebelumnya dulu, seperti Gadgetbridge.
            if (idLangsung != 0) Jam.hapusNotifikasi(idLangsung, paketLangsung)
            Jam.penyediaIkon.remove(paketLangsung)
            idLangsung = 9000 + (idBerikut++ % 50)
            // Jam menyimpan ikon per nama paket, jadi tiap peta baru memakai nama paket baru
            // supaya jam meminta gambarnya lagi.
            paketLangsung = if (peta != null) "${context.packageName}.peta${idBerikut % 1000}" else context.packageName
            if (peta != null) Jam.penyediaIkon[paketLangsung] = peta
            Jam.notifikasi(paketLangsung, "Kala Watch", judul, isi, id = idLangsung)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        if (idTerakhir != 0) nm.cancel(idTerakhir)
        idTerakhir = ID_AWAL + (idBerikut++ % 1000)
        val n = NotificationCompat.Builder(context, KANAL)
            .setSmallIcon(R.drawable.ic_nav)
            .setContentTitle(judul)
            .setContentText(isi)
            .setStyle(NotificationCompat.BigTextStyle().bigText(isi))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            // Hilang sendiri dari HP setelah 2 menit supaya laci notifikasi tidak penuh.
            .setTimeoutAfter(120_000)
            .build()
        try {
            nm.notify(idTerakhir, n)
        } catch (_: SecurityException) {
        }
    }

    fun bersihkan() {
        if (idTerakhir != 0) nm.cancel(idTerakhir)
        idTerakhir = 0
        if (idLangsung != 0 && Jam.siap) Jam.hapusNotifikasi(idLangsung, paketLangsung)
        Jam.penyediaIkon.remove(paketLangsung)
        idLangsung = 0
    }

    /** Kirim contoh petunjuk dengan peta mini di sekitar posisi sekarang. */
    fun kirimTesPeta(pusat: LatLon?) {
        val p = pusat ?: LatLon(3.5952, 98.6722)
        val (rute, pos, belok) = PetaMini.contoh(p)
        kirim("➡️ 120 m", "Tes peta mini Kala Watch\nBelok kanan, lalu lurus", { u -> PetaMini.gambar(u, rute, pos, 0.0, belok) })
    }

    companion object {
        private var idLangsung = 0
        private var paketLangsung = ""
        const val KANAL = "petunjuk_jam"
        private const val ID_AWAL = 2000
        private var idBerikut = 0
    }
}

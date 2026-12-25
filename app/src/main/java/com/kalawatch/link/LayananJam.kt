package com.kalawatch.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kalawatch.R
import com.kalawatch.ui.MainActivity
import com.google.android.gms.location.LocationServices
import com.kalawatch.data.Cuaca
import com.kalawatch.geo.LatLon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Menjaga koneksi ke jam tetap hidup di latar belakang. */
class LayananJam : Service() {
    private val lingkup = CoroutineScope(Dispatchers.Main + Job())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Jam.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(KANAL, "Koneksi jam", NotificationManager.IMPORTANCE_MIN))
        }
        val tipe = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, ID, buat("Menyambung ke jam…"), tipe)
        Jam.cuacaDiminta = { cuaca(paksa = true) }
        lingkup.launch {
            // Cuaca di jam disegarkan tiap jam selama tersambung.
            while (true) { if (Jam.siap) cuaca(paksa = false); kotlinx.coroutines.delay(5 * 60_000L) }
        }
        lingkup.launch {
            Jam.keadaan.collect { k ->
                val teks = when (k.tahap) {
                    Tahap.SIAP -> "Tersambung" + (k.baterai?.let { ", baterai jam $it%" } ?: "")
                    else -> k.pesan
                }
                nm.notify(ID, buat(teks))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AKSI_STOP) {
            Jam.putuskan()
            stopSelf()
            return START_NOT_STICKY
        }
        if (Jam.keadaan.value.tahap != Tahap.SIAP) Jam.sambung()
        return START_STICKY
    }

    private var memuatCuaca = false

    @android.annotation.SuppressLint("MissingPermission")
    private fun cuaca(paksa: Boolean) {
        val lama = Cuaca.kini.value
        if (memuatCuaca || (!paksa && lama != null && System.currentTimeMillis() - lama.waktu < 60 * 60_000L)) return
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        memuatCuaca = true
        LocationServices.getFusedLocationProviderClient(this).lastLocation.addOnCompleteListener { t ->
            val l = if (t.isSuccessful) t.result else null
            if (l == null) { memuatCuaca = false; return@addOnCompleteListener }
            lingkup.launch {
                val segar = lama?.takeIf { System.currentTimeMillis() - it.waktu < 10 * 60_000L }
                runCatching { segar ?: Cuaca.ambil(LatLon(l.latitude, l.longitude)) }
                    .onSuccess { c -> if (Jam.siap) Cuaca.kirimKeJam(c, "Lokasi saya") }
                    .onFailure { Jam.log("Cuaca gagal: ${it.message}") }
                memuatCuaca = false
            }
        }
    }

    override fun onDestroy() {
        Jam.cuacaDiminta = null
        lingkup.cancel()
        super.onDestroy()
    }

    private fun buat(teks: String): Notification {
        val buka = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, LayananJam::class.java).setAction(AKSI_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, KANAL)
            .setSmallIcon(R.drawable.ic_kala)
            .setContentTitle("Kala Watch")
            .setContentText(teks)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(buka)
            .addAction(0, "Putuskan", stop)
            .build()
    }

    companion object {
        private const val KANAL = "koneksi_jam"
        private const val ID = 7
        private const val AKSI_STOP = "stop"

        fun mulai(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, LayananJam::class.java))
        fun stop(ctx: Context) = ctx.startService(Intent(ctx, LayananJam::class.java).setAction(AKSI_STOP))
    }
}

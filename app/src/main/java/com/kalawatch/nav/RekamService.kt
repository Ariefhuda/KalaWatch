package com.kalawatch.nav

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
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kalawatch.R
import com.kalawatch.link.Jam
import com.kalawatch.link.WatchfaceNav
import com.kalawatch.sehat.Gudang
import com.kalawatch.sehat.Sinkron
import com.kalawatch.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Merekam olahraga dengan GPS HP. Tetap jalan saat layar mati, dan peta di jam ikut diperbarui. */
class RekamService : Service() {
    private val lingkup = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mesin: MesinRekam? = null
    private lateinit var gps: LocationTracker
    private var arahTerakhir = 0.0
    private var kmTerakhir = 0
    private var petaPertama = true
    private var berhenti = false
    private var pelatih: com.kalawatch.sehat.Pelatih? = null
    private var abaSampai = 0L
    private lateinit var gambar: GambarNotif

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        gps = LocationTracker(this, 1_000, ::olah)
        gambar = GambarNotif(this, lingkup)
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(KANAL, "Rekam olahraga", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            MULAI -> if (mesin == null) mulai(JenisOlahraga.valueOf(intent.getStringExtra("jenis") ?: "LARI"))
            JEDA -> mesin?.let { it.jeda(kini(), !it.data.jeda); terbitkan(paksa = true) }
            SIMPAN -> selesai(simpan = true)
            BUANG -> selesai(simpan = false)
        }
        if (mesin == null && !berhenti) stopSelf()
        return START_NOT_STICKY
    }

    private fun kini() = System.currentTimeMillis()

    private fun mulai(j: JenisOlahraga) {
        val m = MesinRekam(j, kini())
        mesin = m
        pelatih = com.kalawatch.link.Setelan(this).let { com.kalawatch.sehat.Pelatih(it.modePelatih, it.pelatihDetak, it.pelatihPace) }
        Rekam.kini.value = m.data
        ServiceCompat.startForeground(this, ID, status(m.data), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        gps.mulai()
        Sinkron.pantauDetak(true)
        // Notifikasi pembuka hanya menunda kemunculan peta.
        if (!Pengaturan(this).petaWatchface) Jam.notifikasi(packageName, "Kala Watch", "${j.label} dimulai", "Detak dan jarak direkam.")
        lingkup.launch { Sinkron.detakLangsung.collect { mesin?.detak(it) } }
        lingkup.launch {
            var n = 0
            while (true) {
                delay(1_000)
                val x = mesin ?: break
                x.tik(kini()); x.catatDetik(kini()); latih(x); terbitkan()
                // Simpan berkala: kalau aplikasi dimatikan sistem, rekaman tidak hilang semua.
                if (++n % 60 == 0 && x.data.jarakM >= 100) { val l = x.keLari(kini()); withContext(Dispatchers.IO) { Gudang.ambil(this@RekamService).tambahLari(l) } }
            }
        }
    }

    /** Aba dari pelatih: jam bergetar, dan abanya tampil di HP serta di peta jam selama 15 detik. */
    private fun latih(m: MesinRekam) {
        val d = m.data
        if (d.aba != null && kini() > abaSampai) m.aba(null)
        if (d.jeda) return
        val pace = com.kalawatch.sehat.Pelatih.paceKini(d.titik, kini() / 1000)
        val aba = pelatih?.periksa(kini(), d.detak, pace) ?: return
        val pelan = aba == com.kalawatch.sehat.Aba.PELAN
        m.aba(if (pelan) "Pelan dulu" else "Percepat")
        abaSampai = kini() + 15_000
        val ket = if (com.kalawatch.link.Setelan(this).modePelatih == com.kalawatch.sehat.ModePelatih.DETAK) "Detak ${d.detak} bpm" else "Pace ${formatPace(pace)}/km"
        Jam.notifikasi(packageName, "Kala Watch", if (pelan) "Pelan dulu" else "Percepat", ket)
        NavRepository.posisi.value?.let { petaJam(true, it) }
    }

    private fun olah(p: Posisi) {
        NavRepository.posisi.value = p
        val m = mesin ?: return
        val lama = m.data.titik.lastOrNull()
        val masuk = m.posisi(p.titik, p.akurasi, kini())
        if (masuk && lama != null) arahTerakhir = p.arah?.toDouble() ?: com.kalawatch.geo.arah(com.kalawatch.geo.LatLon(lama.lat, lama.lon), p.titik)
        val km = (m.data.jarakM / 1000).toInt()
        val kmBaru = km > kmTerakhir
        if (kmBaru) {
            kmTerakhir = km
            Jam.notifikasi(packageName, "Kala Watch", "$km km", "Waktu ${formatWaktu(m.data.durasiMs / 1000)}, pace ${formatPace(m.data.pace)}/km")
        }
        // Saat berhenti posisinya tidak dicatat lagi, tapi peta jam tetap perlu tahu.
        if (masuk || p.kecepatan < 0.7f) petaJam(kmBaru, p)
    }

    private fun petaJam(paksa: Boolean, p: Posisi) {
        val d = mesin?.data ?: return
        d.titik.lastOrNull()?.let { gambar.minta(PetaJam.Isi(d.rute.takeLast(600), com.kalawatch.geo.LatLon(it.lat, it.lon), arahTerakhir, null, "", "", "", jejak = true)) }
        // Saat navigasi berjalan, NavService yang mengatur peta di jam.
        if (!Pengaturan(this).petaWatchface || NavRepository.sesi.value != null) return
        val t = d.titik.lastOrNull() ?: return
        WatchfaceNav.perbarui(
            this,
            PetaJam.Isi(
                rute = d.rute.takeLast(600), posisi = com.kalawatch.geo.LatLon(t.lat, t.lon), arah = arahTerakhir, belokan = null, panah = "",
                jarak = "${formatKm(d.jarakM)} km",
                keterangan = (d.aba ?: "${formatWaktu(d.durasiMs / 1000)}   ${formatPace(d.pace)}/km") + (d.detak?.let { "   $it bpm" } ?: ""),
                jejak = true,
                kecepatan = p.kecepatan.toDouble(),
                waktu = p.waktu,
            ),
            paksa = paksa || petaPertama,
        )
        petaPertama = false
    }

    private var statusTerakhir = 0L
    @android.annotation.SuppressLint("MissingPermission") // ditangkap runCatching; tanpa izin, notifikasinya saja yang tidak tampil
    private fun terbitkan(paksa: Boolean = false) {
        val d = mesin?.data ?: return
        Rekam.kini.value = d
        if (!paksa && kini() - statusTerakhir < 5_000) return
        statusTerakhir = kini()
        runCatching { NotificationManagerCompat.from(this).notify(ID, status(d)) }
    }

    private fun selesai(simpan: Boolean) {
        val m = mesin ?: return
        berhenti = true
        mesin = null
        m.tik(kini())
        gps.berhenti()
        Sinkron.pantauDetak(false)
        if (NavRepository.sesi.value == null && !PetaBebas.aktif) WatchfaceNav.selesai()
        val l = m.keLari(kini())
        lingkup.launch {
            withContext(Dispatchers.IO) {
                val g = Gudang.ambil(this@RekamService)
                if (simpan && l.titik.size >= 2) g.tambahLari(l) else g.hapusRekaman(l.mulai)
            }
            Rekam.kini.value = null
            if (simpan && l.titik.size >= 2) {
                Rekam.baruSelesai.value = l.mulai
                Jam.notifikasi(packageName, "Kala Watch", "${l.jenis} tersimpan", "${formatKm(l.jarakM)} km dalam ${formatWaktu(l.durasi)}")
            }
            Gudang.berubah()
            ServiceCompat.stopForeground(this@RekamService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun status(d: Rekaman): Notification {
        fun aksi(a: String, kode: Int) = PendingIntent.getService(this, kode, Intent(this, RekamService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, KANAL).setSmallIcon(R.drawable.ic_kala)
            .setContentTitle("${d.jenis.label} ${formatKm(d.jarakM)} km" + if (d.jeda) ", dijeda" else "")
            .setContentText("${formatWaktu(d.durasiMs / 1000)}, pace ${formatPace(d.pace)}/km")
            .setOngoing(true).setSilent(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, if (d.jeda) "Lanjut" else "Jeda", aksi(JEDA, 11)).addAction(0, "Selesai", aksi(SIMPAN, 12)).let(gambar::pasang).build()
    }

    override fun onDestroy() {
        gps.berhenti(); lingkup.cancel()
        if (mesin != null) Rekam.kini.value = null
        super.onDestroy()
    }

    companion object {
        private const val KANAL = "rekam"
        private const val ID = 21
        private const val MULAI = "mulai"; private const val JEDA = "jeda"; private const val SIMPAN = "simpan"; private const val BUANG = "buang"

        fun mulai(c: Context, j: JenisOlahraga) =
            ContextCompat.startForegroundService(c, Intent(c, RekamService::class.java).setAction(MULAI).putExtra("jenis", j.name))
        private fun perintah(c: Context, a: String) { c.startService(Intent(c, RekamService::class.java).setAction(a)) }
        fun jeda(c: Context) = perintah(c, JEDA)
        fun simpan(c: Context) = perintah(c, SIMPAN)
        fun buang(c: Context) = perintah(c, BUANG)
    }
}

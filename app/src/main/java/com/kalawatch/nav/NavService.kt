package com.kalawatch.nav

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
import com.kalawatch.data.RoutingClient
import com.kalawatch.geo.formatDurasi
import com.kalawatch.geo.formatJarak
import com.kalawatch.ui.MainActivity
import com.kalawatch.watch.WatchNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Navigasi yang tetap jalan walau layar mati atau HP di saku: membaca GPS tiap detik, menghitung
 * kemajuan, mengirim petunjuk ke jam, dan menghitung ulang rute kalau keluar jalur.
 */
class NavService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var jam: WatchNotifier
    private lateinit var gps: LocationTracker
    private var mesin: NavEngine? = null
    private var aturan: AturanPeringatan? = null
    private var selesai = false
    private var statusTerakhir = 0L
    private lateinit var gambar: GambarNotif

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        jam = WatchNotifier(this)
        gambar = GambarNotif(this, scope)
        gps = LocationTracker(this, 1_000, ::olah)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(KANAL_STATUS, "Navigasi berjalan", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AKSI_STOP) {
            hentikan()
            return START_NOT_STICKY
        }
        val sesi = NavRepository.sesi.value
        if (sesi == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, ID_STATUS, status("Menuju ${sesi.namaTujuan}", "Menunggu GPS…"),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
        pakaiRute(sesi)
        gps.mulai()
        return START_NOT_STICKY
    }

    private fun pakaiRute(sesi: Sesi) {
        mesin = NavEngine(sesi.rute)
        val p = Pengaturan(this)
        // Notifikasi menutupi peta sekitar 10 detik dan menahan pembaruannya, jadi saat peta tampil
        // jam cukup diingatkan sekali, tepat sebelum belok. Panah dan jaraknya sudah ada di peta.
        aturan = AturanPeringatan(sesi.moda.ambang, p.hanyaDekat || petaTampil())
        selesai = false
        pantauMacet(sesi)
    }

    private val aturanMacet = com.kalawatch.data.AturanMacet()
    private var tugasMacet: kotlinx.coroutines.Job? = null
    private var ringkasanMacet = false

    /** Selama navigasi, kemacetan di sisa rute dicek tiap dua menit. */
    private fun pantauMacet(sesi: Sesi) {
        tugasMacet?.cancel()
        val kunci = Pengaturan(this).kunciRute(sesi.moda) ?: return
        tugasMacet = scope.launch {
            val garis = com.kalawatch.data.GarisRute(sesi.rute)
            while (true) {
                val dari = NavRepository.kemajuan.value?.takeIf { NavRepository.sesi.value?.rute === sesi.rute }?.sepanjang ?: 0.0
                try {
                    val k = com.kalawatch.data.MacetRute.ambil(kunci, garis, dari)
                    NavRepository.macet.value = k
                    com.kalawatch.link.Jam.log("Macet di rute: ${k.ruas.size} ruas, ${k.ruas.sumOf { it.tunda }} detik")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: com.kalawatch.data.MacetRute.Ditolak) {
                    com.kalawatch.link.Jam.log("Cek macet berhenti: ${e.message}"); return@launch
                } catch (e: Exception) {
                    // Tanpa internet kabar lama tetap dipakai; dicoba lagi di putaran berikutnya.
                    com.kalawatch.link.Jam.log("Cek macet gagal: ${e.message}")
                }
                delay(120_000)
            }
        }
    }

    /** Jam bergetar sekali untuk tiap macet di depan. Ditunda kalau belokan sudah dekat, supaya petunjuk beloknya tidak tertimpa. */
    private fun ingatkanMacet(kabar: com.kalawatch.data.KabarMacet, k: Kemajuan, pos: Posisi) {
        if (k.jarakKeManuver < maxOf(120.0, pos.kecepatan * 12.0)) return
        val tanda = if (Pengaturan(this).teksSaja) "" else "🚧 "
        aturanMacet.periksa(kabar, k.sepanjang, pos.kecepatan.toDouble())?.let {
            val (judul, isi) = com.kalawatch.data.kalimatMacet(it, k.sepanjang)
            jam.kirim(tanda + judul, isi)
            ringkasanMacet = true
            return
        }
        // Di awal perjalanan: satu ringkasan kalau macetnya masih jauh.
        if (ringkasanMacet) return
        ringkasanMacet = true
        val r = kabar.diDepan(k.sepanjang).firstOrNull { it.penting } ?: return
        val (judul, isi) = com.kalawatch.data.kalimatMacet(r, k.sepanjang)
        jam.kirim(tanda + judul, "$isi\nTiba lebih lambat sekitar ${formatDurasi(kabar.tunda(k.sepanjang))}")
    }

    private fun petaTampil() = Pengaturan(this).petaWatchface && com.kalawatch.link.Jam.siap

    private fun olah(pos: Posisi) {
        NavRepository.posisi.value = pos
        val m = mesin ?: return
        if (selesai || NavRepository.menghitungUlang.value) return
        val mentah = m.perbarui(pos.titik, pos.akurasi)
        val kabar = NavRepository.macet.value?.takeIf { it.rute === m.rute }
        val k = if (kabar == null) mentah else mentah.copy(sisaDetik = mentah.sisaDetik + kabar.tunda(mentah.sepanjang))
        NavRepository.kemajuan.value = k

        when {
            k.tiba -> {
                selesai = true
                jam.kirim("🏁 Tiba", "Sampai di ${NavRepository.sesi.value?.namaTujuan ?: "tujuan"}")
                perbaruiStatus("Sudah tiba 🎉", "", paksa = true)
                scope.launch { delay(4_000); hentikan() }
            }
            k.keluarJalur -> hitungUlang(pos)
            else -> {
                val peringatan = aturan?.periksa(k.langkahBerikut, k.jarakKeManuver) != null
                perbaruiPetaJam(k, paksa = peringatan, pos)
                if (peringatan) jam.kirimManuver(
                    k.manuver, k.jarakKeManuver,
                    "Sisa ${formatJarak(k.sisaJarak)}, tiba ${java.text.SimpleDateFormat("HH.mm", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() + (k.sisaDetik * 1000).toLong()))}",
                )
                if (kabar != null && !peringatan) ingatkanMacet(kabar, k, pos)
                NavRepository.sesi.value?.let { gambar.minta(isiPetaJam(it.rute, k, false, pos.kecepatan.toDouble(), pos.waktu)) }
                perbaruiStatus(
                    "${formatJarak(k.jarakKeManuver)} · ${kalimatLengkap(k.manuver)}",
                    kabar?.diDepan(k.sepanjang)?.firstOrNull { it.penting && it.mulai - k.sepanjang < 5_000 }?.let { com.kalawatch.data.kalimatMacet(it, k.sepanjang).toList().joinToString(" · ") }
                        ?: "Sisa ${formatJarak(k.sisaJarak)} · ${formatDurasi(k.sisaDetik)}",
                )
            }
        }
    }

    private var petaPertama = true

    /** Watchface peta: dipaksa saat ada peringatan belokan atau pertama kali, selain itu mengikuti jeda di WatchfaceNav. */
    private fun perbaruiPetaJam(k: Kemajuan, paksa: Boolean, pos: Posisi) {
        if (!Pengaturan(this).petaWatchface) return
        val sesi = NavRepository.sesi.value ?: return
        isiPetaJam(sesi.rute, k, Pengaturan(this).teksSaja, pos.kecepatan.toDouble(), pos.waktu).let { com.kalawatch.link.WatchfaceNav.perbarui(this, it, paksa = paksa || petaPertama) }
        petaPertama = false
    }

    private fun hitungUlang(pos: Posisi) {
        val sesi = NavRepository.sesi.value ?: return
        NavRepository.menghitungUlang.value = true
        jam.kirim("⚠️ Keluar jalur", "Menghitung ulang rute…")
        perbaruiStatus("Keluar jalur", "Menghitung ulang rute…", paksa = true)
        scope.launch {
            val baru = runCatching { RoutingClient.rute(pos.titik, sesi.tujuan, sesi.moda) }.getOrNull()
            if (baru != null && NavRepository.sesi.value != null) {
                val s = sesi.copy(rute = baru)
                NavRepository.sesi.value = s
                pakaiRute(s)
            } else {
                // Gagal (mis. sinyal hilang): coba lagi beberapa detik kemudian dengan rute lama.
                delay(5_000)
                mesin = NavEngine(sesi.rute)
            }
            NavRepository.menghitungUlang.value = false
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // ditangkap runCatching; tanpa izin, notifikasinya saja yang tidak tampil
    private fun perbaruiStatus(judul: String, isi: String, paksa: Boolean = false) {
        val kini = System.currentTimeMillis()
        if (!paksa && kini - statusTerakhir < 3_000) return
        statusTerakhir = kini
        runCatching { NotificationManagerCompat.from(this).notify(ID_STATUS, status(judul, isi)) }
    }

    private fun status(judul: String, isi: String) = NotificationCompat.Builder(this, KANAL_STATUS)
        .setSmallIcon(R.drawable.ic_nav)
        .setContentTitle(judul)
        .setContentText(isi)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .addAction(
            0, "Stop",
            PendingIntent.getService(this, 1, Intent(this, NavService::class.java).setAction(AKSI_STOP), PendingIntent.FLAG_IMMUTABLE),
        )
        .let(gambar::pasang)
        .build()

    private fun hentikan() {
        gps.berhenti()
        jam.bersihkan()
        // Kalau layar peta masih terbuka, petanya tetap hidup di jam (lihat PetaBebas).
        if (!Rekam.aktif && !PetaBebas.aktif) com.kalawatch.link.WatchfaceNav.selesai()
        NavRepository.sesi.value = null
        NavRepository.kemajuan.value = null
        NavRepository.macet.value = null
        NavRepository.menghitungUlang.value = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        gps.berhenti()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val KANAL_STATUS = "status_navigasi"
        private const val ID_STATUS = 1
        private const val AKSI_STOP = "com.kalawatch.STOP"

        fun mulai(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, NavService::class.java))

        fun stop(context: Context) {
            context.startService(Intent(context, NavService::class.java).setAction(AKSI_STOP))
        }
    }
}

/** Isi peta jam untuk satu posisi di rute; dipakai navigasi dan simulasinya. */
fun isiPetaJam(rute: com.kalawatch.data.Rute, k: Kemajuan, teksSaja: Boolean, kecepatan: Double, waktu: Long): PetaJam.Isi {
    val p = panahDari(k.manuver)
    return PetaJam.Isi(
        rute = rute.titik,
        posisi = k.titikDiRute,
        arah = k.arahRute,
        belokan = k.manuver.lokasi,
        panah = if (teksSaja) p.teks else p.emoji,
        jarak = formatJarak(k.jarakKeManuver),
        // Arah belokannya sudah ditunjukkan panah, jadi ruang sempit ini dipakai untuk nama jalannya.
        keterangan = k.manuver.nama.ifBlank { kalimat(k.manuver) },
        kecepatan = kecepatan,
        waktu = waktu,
        meterKeBelokan = k.jarakKeManuver,
        tujuan = rute.titik.lastOrNull(),
        macet = NavRepository.macet.value?.takeIf { it.rute === rute }?.diDepan(k.sepanjang)?.map { it.titik }.orEmpty(),
    )
}

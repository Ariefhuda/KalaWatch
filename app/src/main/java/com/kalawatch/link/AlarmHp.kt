package com.kalawatch.link

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.kalawatch.R
import com.kalawatch.ui.MainActivity
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Alarm yang disimpan di HP dan menggetarkan jam. Dipakai untuk jam yang menolak alarm dari HP
 * (Redmi Watch 3 firmware 1.1.40 membalas status 1). Kalau jam terputus, HP yang berbunyi.
 */
object AlarmHp {
    const val MAKS = 10
    private const val LAMA_MS = 60_000L
    private const val KANAL_BUNYI = "alarm_bunyi"
    private const val KANAL_DIAM = "alarm_diam"
    private const val ID_NOTIF = 7100
    private val utama = Handler(Looper.getMainLooper())
    private val berhenti = Runnable { Jam.getarkan(false) }

    private fun sp(c: Context) = c.getSharedPreferences("alarm_hp", Context.MODE_PRIVATE)

    fun daftar(c: Context): List<AlarmJam> = urai(sp(c).getString("isi", "").orEmpty())

    internal fun urai(s: String): List<AlarmJam> = s.split(';').mapNotNull { x ->
        val a = x.split(',').map { it.toIntOrNull() ?: return@mapNotNull null }
        if (a.size == 5 && a[1] in 0..23 && a[2] in 0..59) AlarmJam(a[0], a[1], a[2], a[3] == 1, a[4]) else null
    }.sortedBy { it.jam * 60 + it.menit }

    internal fun tulis(l: List<AlarmJam>) = l.joinToString(";") { "${it.id},${it.jam},${it.menit},${if (it.nyala) 1 else 0},${it.hari}" }

    /** Waktu bunyi berikutnya setelah [kini]. */
    internal fun berikutnya(a: AlarmJam, kini: LocalDateTime): LocalDateTime {
        var t = kini.withHour(a.jam).withMinute(a.menit).withSecond(0).withNano(0)
        if (!t.isAfter(kini)) t = t.plusDays(1)
        if (a.hari != 0) while (a.hari and (1 shl (t.dayOfWeek.value - 1)) == 0) t = t.plusDays(1)
        return t
    }

    private fun ganti(c: Context, l: List<AlarmJam>) {
        sp(c).edit().putString("isi", tulis(l)).apply()
        Alarm.daftar.value = daftar(c)
        jadwalkan(c)
    }

    fun simpan(c: Context, a: AlarmJam) {
        val l = daftar(c)
        val id = if (a.id != 0) a.id else (1..MAKS).firstOrNull { n -> l.none { it.id == n } } ?: return
        ganti(c, l.filter { it.id != id } + a.copy(id = id, cerdas = false))
    }

    fun hapus(c: Context, id: Int) = ganti(c, daftar(c).filter { it.id != id })

    private fun niat(c: Context, aksi: String, id: Int) = PendingIntent.getBroadcast(
        c, id, Intent(c, PenerimaAlarm::class.java).setAction(aksi).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun jadwalkan(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val l = daftar(c)
        val buka = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        for (id in 1..MAKS) {
            val p = niat(c, BUNYI, id)
            am.cancel(p)
            val a = l.firstOrNull { it.id == id && it.nyala } ?: continue
            val t = berikutnya(a, LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            try { am.setAlarmClock(AlarmManager.AlarmClockInfo(t, buka), p) } catch (_: SecurityException) { Jam.log("Izin alarm belum diberikan") }
        }
    }

    fun bunyikan(c: Context, id: Int) {
        val a = daftar(c).firstOrNull { it.id == id && it.nyala } ?: return
        if (a.hari == 0) simpan(c, a.copy(nyala = false)) else jadwalkan(c)
        val keJam = Jam.siap && Jam.getarkan(true)
        Jam.log("Alarm %02d.%02d: ".format(a.jam, a.menit) + if (keJam) "jam digetarkan" else "jam terputus, HP berbunyi")
        utama.removeCallbacks(berhenti)
        if (keJam) utama.postDelayed(berhenti, LAMA_MS)
        beritahu(c, a, bunyi = !keJam)
    }

    fun matikan(c: Context) {
        utama.removeCallbacks(berhenti)
        Jam.getarkan(false)
        c.getSystemService(NotificationManager::class.java).cancel(ID_NOTIF)
        Jam.log("Alarm dimatikan")
    }

    private fun beritahu(c: Context, a: AlarmJam, bunyi: Boolean) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(KANAL_BUNYI, "Alarm saat jam terputus", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(true)
        })
        nm.createNotificationChannel(NotificationChannel(KANAL_DIAM, "Alarm di jam", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(c, if (bunyi) KANAL_BUNYI else KANAL_DIAM)
            .setSmallIcon(R.drawable.ic_nav).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentTitle("Alarm %02d.%02d".format(a.jam, a.menit))
            .setContentText(if (bunyi) "Jam terputus, jadi HP yang berbunyi." else "Jam sedang bergetar.")
            .setDeleteIntent(niat(c, MATIKAN, 0)).addAction(0, "Matikan", niat(c, MATIKAN, 0))
            .setTimeoutAfter(if (bunyi) 5 * LAMA_MS else LAMA_MS).build()
        if (bunyi) n.flags = n.flags or Notification.FLAG_INSISTENT
        nm.notify(ID_NOTIF, n)
    }

    const val BUNYI = "com.kalawatch.ALARM"
    const val MATIKAN = "com.kalawatch.ALARM_MATIKAN"
}

class PenerimaAlarm : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            AlarmHp.BUNYI -> AlarmHp.bunyikan(c, i.getIntExtra("id", 0))
            AlarmHp.MATIKAN -> AlarmHp.matikan(c)
        }
    }
}

/** Alarm sistem hilang saat HP dinyalakan ulang atau jamnya digeser, jadi dijadwalkan lagi di sini. */
class PenerimaBoot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) return
        AlarmHp.jadwalkan(c)
        val set = Setelan(c)
        val izin = Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (i.action == Intent.ACTION_BOOT_COMPLETED && set.lengkap && set.sambungOtomatis && izin) runCatching { LayananJam.mulai(c) }
    }
}

package com.kalawatch.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews
import com.kalawatch.R
import com.kalawatch.link.Jam
import com.kalawatch.link.Setelan
import com.kalawatch.nav.NavRepository
import com.kalawatch.nav.Rekam
import com.kalawatch.nav.formatKm
import com.kalawatch.sehat.Gudang
import java.time.LocalDate

/** Membuka layar tertentu dari pintasan, petak cepat, atau widget. Hanya membuka, tidak menjalankan apa-apa. */
object Pintasan {
    const val BUKA = "com.kalawatch.BUKA"
    const val LAYAR = "layar"

    fun intent(c: Context, layar: String): Intent =
        Intent(c, MainActivity::class.java).setAction(BUKA).putExtra(LAYAR, layar).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun tunda(c: Context, layar: String, kode: Int): PendingIntent =
        PendingIntent.getActivity(c, kode, intent(c, layar), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Petak di pengaturan cepat: keadaan jam sekilas, dan jalan pintas ke rekaman atau navigasi yang sedang berjalan. */
class PetakCepat : TileService() {
    override fun onStartListening() {
        val t = qsTile ?: return
        val rekam = Rekam.kini.value; val nav = NavRepository.sesi.value; val jam = Jam.keadaan.value
        val (judul, ket) = when {
            nav != null -> "Navigasi" to nav.namaTujuan
            rekam != null -> rekam.jenis.label to "${formatKm(rekam.jarakM)} km"
            else -> "Kala Watch" to if (Jam.siap) jam.baterai?.let { "Baterai jam $it%" } ?: "Tersambung" else "Jam terputus"
        }
        t.state = if (nav != null || rekam != null || Jam.siap) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = judul
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = ket
        t.updateTile()
    }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val layar = if (NavRepository.sesi.value != null) "arah" else "olahraga"
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Pintasan.tunda(this, layar, 40)) else startActivityAndCollapse(Pintasan.intent(this, layar))
    }
}

/** Widget layar utama: langkah, detak, tidur, dan baterai jam. Diperbarui tiap selesai sinkron. */
class WidgetHari : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val tunggu = goAsync()
        Thread { try { gambar(c.applicationContext, m, ids) } finally { tunggu.finish() } }.start()
    }

    companion object {
        /** Panggil di luar thread utama. */
        fun perbarui(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val ids = m.getAppWidgetIds(ComponentName(c, WidgetHari::class.java))
            if (ids.isNotEmpty()) runCatching { gambar(c, m, ids) }.onFailure { Jam.log("Widget gagal: ${it.javaClass.simpleName}") }
        }

        private fun gambar(c: Context, m: AppWidgetManager, ids: IntArray) = m.updateAppWidget(ids, tampilan(c))

        internal fun tampilan(c: Context): RemoteViews {
            val hari = LocalDate.now(); val a = awalHari(hari); val b = awalHari(hari.plusDays(1))
            val g = Gudang.ambil(c); val r = g.ringkas(a, b)
            val tidur = g.tidurSelesaiAntara(a, b).sumOf { it.total }
            val target = Setelan(c).targetLangkah
            val v = RemoteViews(c.packageName, R.layout.widget_hari)
            v.setTextViewText(R.id.w_langkah, ribuan(r.langkah))
            v.setTextViewText(R.id.w_target, "dari ${ribuan(target)} langkah")
            v.setProgressBar(R.id.w_maju, target, r.langkah.coerceAtMost(target), false)
            v.setTextViewText(R.id.w_detak, r.detakTerakhir?.let { "$it bpm" } ?: "Belum ada")
            v.setTextViewText(R.id.w_tidur, if (tidur > 0) jamDanMenit(tidur) else "Belum ada")
            val baterai = Jam.keadaan.value.baterai
            v.setTextViewText(R.id.w_jam, if (baterai != null) "Jam $baterai%" else "")
            v.setViewVisibility(R.id.w_jam, if (baterai != null) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(R.id.w_akar, Pintasan.tunda(c, "hari_ini", 41))
            v.setOnClickPendingIntent(R.id.w_mulai, Pintasan.tunda(c, "olahraga", 42))
            return v
        }
    }
}

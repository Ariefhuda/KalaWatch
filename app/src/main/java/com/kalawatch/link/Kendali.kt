package com.kalawatch.link

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow

/** [hari] bit 0 = Senin ... bit 6 = Minggu; 0 = sekali; 127 = tiap hari. [cerdas] = bangunkan saat tidur ringan. */
data class AlarmJam(val id: Int, val jam: Int, val menit: Int, val nyala: Boolean, val hari: Int, val cerdas: Boolean = false)

/** Alarm di jam (Schedule = field 19, type 17). */
object Alarm {
    const val TYPE = 17
    val daftar = MutableStateFlow<List<AlarmJam>?>(null)
    val maks = MutableStateFlow(10)

    /** true = alarm disimpan di HP karena jam menolaknya. */
    val diHp = MutableStateFlow(false)

    fun muat() {
        diHp.value = Setelan(Jam.konteks).alarmDiHp
        if (diHp.value) pakaiHp()
        // Tetap ditanyakan tiap kali tersambung: firmware baru bisa saja sudah mendukung.
        Jam.kirim(Cmd.polos(TYPE, 0))
    }

    private fun pakaiHp() { maks.value = AlarmHp.MAKS; daftar.value = AlarmHp.daftar(Jam.konteks) }

    fun rincian(a: AlarmJam): PbW {
        val w = PbW().msg(2, PbW().uint(1, a.jam).uint(2, a.menit))
        when (a.hari) { 0 -> w.uint(3, 0); 127 -> w.uint(3, 1); else -> w.uint(3, 5).uint(4, a.hari) }
        return w.bool(5, a.nyala).uint(7, if (a.cerdas) 1 else 2)
    }

    fun simpan(a: AlarmJam) {
        if (diHp.value) return AlarmHp.simpan(Jam.konteks, a)
        val s = if (a.id == 0) PbW().msg(2, rincian(a)) else PbW().msg(3, PbW().uint(1, a.id).msg(2, rincian(a)))
        Jam.kirim(PbW().uint(1, TYPE).uint(2, if (a.id == 0) 1 else 2).msg(19, s).toBytes())
        muatNanti()
    }

    fun hapus(id: Int) {
        if (diHp.value) return AlarmHp.hapus(Jam.konteks, id)
        Jam.kirim(PbW().uint(1, TYPE).uint(2, 4).msg(19, PbW().msg(5, PbW().uint(1, id))).toBytes())
        muatNanti()
    }

    private fun muatNanti() { Handler(Looper.getMainLooper()).postDelayed({ muat() }, 700) }

    fun terima(sub: Int, status: Int?, s: PbR?) {
        if (sub != 0) return
        val a = s?.msg(1)
        val ditolak = a == null && (status ?: 0) != 0
        Setelan(Jam.konteks).alarmDiHp = ditolak; diHp.value = ditolak
        if (ditolak) { pakaiHp(); Jam.log("Jam tidak menerima alarm dari HP (status $status), alarm disimpan di HP"); return }
        a?.int(2)?.let { maks.value = it }
        daftar.value = a?.msgs(1).orEmpty().mapNotNull { x -> baca(x) }.sortedBy { it.jam * 60 + it.menit }
        Jam.log("Alarm di jam: ${daftar.value?.size}")
    }

    fun baca(x: PbR): AlarmJam? {
        val d = x.msg(2) ?: return null
        val t = d.msg(2) ?: return null
        val hari = when (d.int(3) ?: 0) { 1 -> 127; 5 -> d.int(4) ?: 0; else -> 0 }
        return AlarmJam(x.int(1) ?: return null, t.int(1) ?: 0, t.int(2) ?: 0, (d.int(5) ?: 0) != 0, hari, d.int(7) == 1)
    }
}

/** Kontrol musik dari jam (Music = field 20, type 18). Memakai izin baca notifikasi untuk melihat pemutar aktif. */
object Musik {
    const val TYPE = 18
    private var kendali: MediaController? = null
    private val utama = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var terkirim = ""

    private val dengar = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = kirimNanti()
        override fun onMetadataChanged(metadata: MediaMetadata?) = kirimNanti()
        override fun onSessionDestroyed() { cari(); kirimNanti() }
    }
    private val sesiBerubah = MediaSessionManager.OnActiveSessionsChangedListener { cari(); kirimNanti() }
    private val tugas = Runnable { kirim(false) }
    private fun kirimNanti() { utama.removeCallbacks(tugas); utama.postDelayed(tugas, 400) }

    /** Dipanggil saat layanan pembaca notifikasi tersambung. */
    fun mulai(c: Context) {
        ctx = c.applicationContext
        runCatching {
            c.getSystemService(MediaSessionManager::class.java).let {
                it.removeOnActiveSessionsChangedListener(sesiBerubah)
                it.addOnActiveSessionsChangedListener(sesiBerubah, ComponentName(c, PenerusNotif::class.java), utama)
            }
        }
        cari()
    }

    private fun cari() {
        val c = ctx ?: return
        val semua = runCatching { c.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(c, PenerusNotif::class.java)) }.getOrDefault(emptyList())
        val pilih = semua.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: semua.firstOrNull()
        if (pilih?.sessionToken == kendali?.sessionToken) return
        kendali?.unregisterCallback(dengar)
        kendali = pilih?.also { it.registerCallback(dengar, utama) }
    }

    fun terima(sub: Int, m: PbR?) = utama.post {
        when (sub) {
            0 -> { cari(); kirim(true) }
            2 -> {
                cari()
                val t = kendali?.transportControls
                val k = m?.msg(2)
                when (k?.int(1)) {
                    0 -> t?.play(); 1 -> t?.pause(); 3 -> t?.skipToPrevious(); 4 -> t?.skipToNext()
                    5 -> aturVolume(k.int(2) ?: 50)
                }
            }
        }
    }.let { }

    private fun persenVolume(a: AudioManager) =
        a.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private fun aturVolume(minta: Int) {
        val a = ctx?.getSystemService(AudioManager::class.java) ?: return
        a.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (minta > persenVolume(a)) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
        kirimNanti()
    }

    private fun kirim(paksa: Boolean) {
        val c = ctx ?: return
        if (!Jam.siap) return
        val a = c.getSystemService(AudioManager::class.java)
        val k = kendali; val md = k?.metadata; val st = k?.playbackState
        val info = PbW()
        if (k == null || st == null) info.uint(1, 0).uint(2, persenVolume(a))
        else info.uint(1, if (st.state == PlaybackState.STATE_PLAYING) 1 else 2).uint(2, persenVolume(a))
            .str(4, md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty().take(80))
            .str(5, md?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty().take(80))
            .uint(6, (st.position / 1000).coerceAtLeast(0)).uint(7, ((md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0) / 1000).coerceAtLeast(0))
        val tanda = "${st?.state}|${md?.getString(MediaMetadata.METADATA_KEY_TITLE)}|${persenVolume(a)}"
        if (!paksa && tanda == terkirim) return
        terkirim = tanda
        Jam.kirim(PbW().uint(1, TYPE).uint(2, 1).msg(20, PbW().msg(1, info)).toBytes())
    }
}

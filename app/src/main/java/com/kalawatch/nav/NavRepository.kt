package com.kalawatch.nav

import android.content.Context
import com.kalawatch.data.Moda
import com.kalawatch.data.Rute
import com.kalawatch.geo.LatLon
import kotlinx.coroutines.flow.MutableStateFlow

/** Satu posisi GPS. [arah] null kalau HP diam (arah GPS tidak bisa dipercaya). */
data class Posisi(val titik: LatLon, val akurasi: Float, val arah: Float?, val kecepatan: Float)

/** Perjalanan yang sedang berjalan. */
data class Sesi(val tujuan: LatLon, val namaTujuan: String, val moda: Moda, val rute: Rute)

/** Keadaan bersama antara layar dan NavService (keduanya di proses yang sama). */
object NavRepository {
    val posisi = MutableStateFlow<Posisi?>(null)
    val sesi = MutableStateFlow<Sesi?>(null)
    val kemajuan = MutableStateFlow<Kemajuan?>(null)
    val menghitungUlang = MutableStateFlow(false)
}

/** Pengaturan kecil, disimpan di SharedPreferences. */
class Pengaturan(context: Context) {
    private val sp = context.getSharedPreferences("jamnav", Context.MODE_PRIVATE)

    var kirimKeJam: Boolean
        get() = sp.getBoolean("kirim", true)
        set(v) = sp.edit().putBoolean("kirim", v).apply()

    var hanyaDekat: Boolean
        get() = sp.getBoolean("dekat", false)
        set(v) = sp.edit().putBoolean("dekat", v).apply()

    /** true = tanpa emoji, kalau layar jam menampilkan emoji sebagai kotak. */
    var teksSaja: Boolean
        get() = sp.getBoolean("teks", false)
        set(v) = sp.edit().putBoolean("teks", v).apply()

    /** Selama navigasi, watchface jam diganti peta rute (dikembalikan setelah selesai). */
    var petaWatchface: Boolean
        get() = sp.getBoolean("peta_wf", true)
        set(v) = sp.edit().putBoolean("peta_wf", v).apply()

    var moda: Moda
        get() = runCatching { Moda.valueOf(sp.getString("moda", null) ?: "") }.getOrDefault(Moda.KENDARAAN)
        set(v) = sp.edit().putString("moda", v.name).apply()
}

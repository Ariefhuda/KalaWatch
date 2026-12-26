package com.kalawatch.nav

import android.content.Context
import com.kalawatch.data.Moda
import com.kalawatch.data.Rute
import com.kalawatch.data.Tempat
import com.kalawatch.geo.LatLon
import kotlinx.coroutines.flow.MutableStateFlow

/** Satu posisi GPS. [arah] null kalau HP diam (arah GPS tidak bisa dipercaya). */
data class Posisi(
    val titik: LatLon, val akurasi: Float, val arah: Float?, val kecepatan: Float,
    /** Saat GPS mencatat posisi ini (jam elapsedRealtime, ms); 0 = tidak diketahui. */
    val waktu: Long = 0,
)

/** Perjalanan yang sedang berjalan. */
data class Sesi(val tujuan: LatLon, val namaTujuan: String, val moda: Moda, val rute: Rute)

/** Keadaan bersama antara layar dan NavService (keduanya di proses yang sama). */
object NavRepository {
    val posisi = MutableStateFlow<Posisi?>(null)
    val sesi = MutableStateFlow<Sesi?>(null)
    val kemajuan = MutableStateFlow<Kemajuan?>(null)
    val menghitungUlang = MutableStateFlow(false)
    /** Kemacetan di rute yang sedang dilihat atau dijalani; null = tidak dicek. */
    val macet = MutableStateFlow<com.kalawatch.data.KabarMacet?>(null)
}

/** Pengaturan kecil, disimpan di SharedPreferences. */
class Pengaturan(context: Context) {
    private val sp = context.getSharedPreferences("jamnav", Context.MODE_PRIVATE)

    var kirimKeJam: Boolean
        get() = sp.getBoolean("kirim", true)
        set(v) = sp.edit().putBoolean("kirim", v).apply()

    /** Peta kecil yang mengambang saat aplikasi ditinggalkan di tengah navigasi atau rekaman. */
    var petaMengambang: Boolean
        get() = sp.getBoolean("mengambang", true)
        set(v) = sp.edit().putBoolean("mengambang", v).apply()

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

    /** Dibulatkan (sekitar 100 m). Dipakai mengurutkan pencarian sebelum GPS dapat posisi. */
    var lokasiTerakhir: LatLon?
        get() = sp.getString("lokasi", null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { LatLon(it[0], it[1]) }
        set(v) = sp.edit().putString("lokasi", v?.let { String.format(java.util.Locale.US, "%.3f,%.3f", it.lat, it.lon) }).apply()

    fun simpanTempat(kunci: String, daftar: List<Tempat>) = sp.edit().putString("tempat_$kunci", org.json.JSONArray().apply {
        daftar.forEach { put(org.json.JSONObject().put("n", it.nama).put("a", it.alamat).put("j", it.jenis).put("y", it.lokasi.lat).put("x", it.lokasi.lon)) }
    }.toString()).apply()

    fun bacaTempat(kunci: String): List<Tempat> = runCatching {
        val a = org.json.JSONArray(sp.getString("tempat_$kunci", null) ?: return emptyList())
        List(a.length()) { i -> a.getJSONObject(i).let { Tempat(it.getString("n"), it.getString("a"), LatLon(it.getDouble("y"), it.getDouble("x")), it.optString("j")) } }
    }.getOrDefault(emptyList())

    var petaTerang: Boolean
        get() = sp.getBoolean("peta_terang", false)
        set(v) = sp.edit().putBoolean("peta_terang", v).apply()
    var gedung3d: Boolean
        get() = sp.getBoolean("gedung", true)
        set(v) = sp.edit().putBoolean("gedung", v).apply()
    var macet: Boolean
        get() = sp.getBoolean("macet", false)
        set(v) = sp.edit().putBoolean("macet", v).apply()
    /** Kunci TomTom milik pengguna; hanya disimpan di HP dan hanya dikirim ke TomTom. */
    var kunciMacet: String
        get() = sp.getString("kunci_macet", null).orEmpty()
        set(v) = sp.edit().putString("kunci_macet", v.trim()).apply()

    /** Kunci untuk mengecek kemacetan di rute, atau null kalau dimatikan atau tidak berlaku untuk [m]. */
    fun kunciRute(m: Moda): String? = kunciMacet.takeIf { macet && it.isNotEmpty() && m == Moda.KENDARAAN }

    var moda: Moda
        get() = runCatching { Moda.valueOf(sp.getString("moda", null) ?: "") }.getOrDefault(Moda.KENDARAAN)
        set(v) = sp.edit().putString("moda", v.name).apply()
}

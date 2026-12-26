package com.kalawatch.link

import android.content.Context

/** Setelan koneksi jam. Disimpan lokal di HP, tidak dikirim ke mana pun. */
class Setelan(ctx: Context) {
    private val sp = ctx.getSharedPreferences("jam", Context.MODE_PRIVATE)

    var alamat: String
        get() = sp.getString("alamat", "") ?: ""
        set(v) = sp.edit().putString("alamat", v).apply()

    var namaJam: String
        get() = sp.getString("nama", "") ?: ""
        set(v) = sp.edit().putString("nama", v).apply()

    var kunci: String
        get() = sp.getString("kunci", "") ?: ""
        set(v) = sp.edit().putString("kunci", v).apply()

    var mode: Int
        get() = sp.getInt("mode", MODE_OTOMATIS)
        set(v) = sp.edit().putInt("mode", v).apply()

    var teruskanNotif: Boolean
        get() = sp.getBoolean("notif", true)
        set(v) = sp.edit().putBoolean("notif", v).apply()

    /** Paket yang notifikasinya tidak diteruskan. */
    var dibisukan: Set<String>
        get() = sp.getStringSet("bisu", emptySet()).orEmpty()
        set(v) = sp.edit().putStringSet("bisu", v).apply()

    /** Petunjuk belokan dari Google Maps diteruskan ke jam. */
    var teruskanGoogleMaps: Boolean
        get() = sp.getBoolean("gmaps", true)
        set(v) = sp.edit().putBoolean("gmaps", v).apply()

    var targetLangkah: Int
        get() = sp.getInt("target", 8000)
        set(v) = sp.edit().putInt("target", v).apply()

    /** Kirim temuan kesehatan yang perlu dicek ke jam. */
    var pengingatSehat: Boolean
        get() = sp.getBoolean("pengingat_sehat", false)
        set(v) = sp.edit().putBoolean("pengingat_sehat", v).apply()

    /** 0 = belum diisi. Dipakai menghitung detak maksimal. */
    var umur: Int
        get() = sp.getInt("umur", 0)
        set(v) = sp.edit().putInt("umur", v).apply()

    /** Skor kesiapan dikirim ke jam sekali tiap pagi setelah bangun. */
    var kabarPagi: Boolean
        get() = sp.getBoolean("kabar_pagi", true)
        set(v) = sp.edit().putBoolean("kabar_pagi", v).apply()

    /** Kiri dan kanan dibedakan lewat pola getar; saat peta tampil tidak ada notifikasi yang menutupinya. */
    var getarArah: Boolean
        get() = sp.getBoolean("getar_arah", false)
        set(v) = sp.edit().putBoolean("getar_arah", v).apply()

    var modePelatih: com.kalawatch.sehat.ModePelatih
        get() = runCatching { com.kalawatch.sehat.ModePelatih.valueOf(sp.getString("pelatih", null) ?: "") }.getOrDefault(com.kalawatch.sehat.ModePelatih.MATI)
        set(v) = sp.edit().putString("pelatih", v.name).apply()
    var pelatihDetak: Int
        get() = sp.getInt("pelatih_detak", 160)
        set(v) = sp.edit().putInt("pelatih_detak", v).apply()
    /** Detik per kilometer. */
    var pelatihPace: Int
        get() = sp.getInt("pelatih_pace", 420)
        set(v) = sp.edit().putInt("pelatih_pace", v).apply()

    /** Jam menolak alarm dari HP, jadi alarm disimpan di HP. */
    var alarmDiHp: Boolean
        get() = sp.getBoolean("alarm_hp", false)
        set(v) = sp.edit().putBoolean("alarm_hp", v).apply()

    var sambungOtomatis: Boolean
        get() = sp.getBoolean("otomatis", true)
        set(v) = sp.edit().putBoolean("otomatis", v).apply()

    /** Mode otomatis: jalur yang terakhir berhasil, dicoba duluan. */
    var klasikBerhasil: Boolean
        get() = sp.getBoolean("klasik_ok", false)
        set(v) = sp.edit().putBoolean("klasik_ok", v).apply()

    val lengkap get() = alamat.isNotBlank() && Sesi.parseKunci(kunci) != null

    companion object {
        const val MODE_OTOMATIS = 0
        const val MODE_BLE = 1
        const val MODE_KLASIK = 2
    }
}

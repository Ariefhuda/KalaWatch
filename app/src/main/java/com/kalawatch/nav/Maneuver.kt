package com.kalawatch.nav

import com.kalawatch.data.Langkah

/** Bentuk panah yang digambar di HP dan dikirim ke jam. */
enum class Panah(val emoji: String, val teks: String) {
    LURUS("⬆️", "LURUS"),
    AGAK_KIRI("↖️", "AGAK KIRI"),
    KIRI("⬅️", "KIRI"),
    TAJAM_KIRI("↙️", "TAJAM KIRI"),
    AGAK_KANAN("↗️", "AGAK KANAN"),
    KANAN("➡️", "KANAN"),
    TAJAM_KANAN("↘️", "TAJAM KANAN"),
    PUTAR_BALIK("↩️", "PUTAR BALIK"),
    BUNDARAN("🔄", "BUNDARAN"),
    TIBA("🏁", "TIBA"),
}

fun panahDari(l: Langkah): Panah = when (l.tipe) {
    "arrive" -> Panah.TIBA
    "roundabout", "rotary" -> Panah.BUNDARAN
    else -> when (l.modifier) {
        "uturn" -> Panah.PUTAR_BALIK
        "sharp left" -> Panah.TAJAM_KIRI
        "left" -> Panah.KIRI
        "slight left" -> Panah.AGAK_KIRI
        "sharp right" -> Panah.TAJAM_KANAN
        "right" -> Panah.KANAN
        "slight right" -> Panah.AGAK_KANAN
        else -> Panah.LURUS
    }
}

private fun sisi(modifier: String?): String? = when {
    modifier == null -> null
    "left" in modifier -> "kiri"
    "right" in modifier -> "kanan"
    else -> null
}

private fun belok(modifier: String?): String = when (modifier) {
    "uturn" -> "Putar balik"
    "sharp left" -> "Belok tajam ke kiri"
    "left" -> "Belok kiri"
    "slight left" -> "Agak ke kiri"
    "sharp right" -> "Belok tajam ke kanan"
    "right" -> "Belok kanan"
    "slight right" -> "Agak ke kanan"
    else -> "Lurus terus"
}

/** Kalimat petunjuk dalam Bahasa Indonesia, tanpa nama jalan. */
fun kalimat(l: Langkah): String {
    val s = sisi(l.modifier)
    return when (l.tipe) {
        "depart" -> "Mulai jalan"
        "arrive" -> when (s) {
            null -> "Tiba di tujuan"
            else -> "Tiba di tujuan, di sebelah $s"
        }
        "roundabout", "rotary" -> if (l.keluarKe != null) "Masuk bundaran, keluar ke-${l.keluarKe}" else "Masuk bundaran"
        "exit roundabout", "exit rotary" -> "Keluar dari bundaran"
        "fork" -> if (s != null) "Ambil cabang $s" else "Ikuti cabang jalan"
        "end of road" -> if (s != null) "Di ujung jalan, belok $s" else "Di ujung jalan, ${belok(l.modifier).lowercase()}"
        "on ramp" -> if (s != null) "Ambil jalur masuk di $s" else "Ambil jalur masuk"
        "off ramp" -> if (s != null) "Ambil jalur keluar di $s" else "Ambil jalur keluar"
        "merge" -> if (s != null) "Bergabung ke jalur $s" else "Bergabung ke jalan"
        else -> belok(l.modifier)
    }
}

/** "Belok kiri · Jl. Sudirman". */
fun kalimatLengkap(l: Langkah): String =
    if (l.nama.isBlank() || l.tipe == "arrive") kalimat(l) else "${kalimat(l)} · ${l.nama}"

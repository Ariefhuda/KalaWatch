package com.kalawatch.data

import com.kalawatch.geo.LatLon

/** Cara bepergian. [profil] = nama profil di server OSRM FOSSGIS. */
enum class Moda(val label: String, val ikon: String, val profil: String) {
    KENDARAAN("Kendaraan", "🏍️", "car"),
    SEPEDA("Sepeda", "🚲", "bike"),
    JALAN("Jalan", "🚶", "foot");

    /** Jarak (m) saat jam diberi tahu lagi menjelang belokan, dari jauh ke dekat. */
    val ambang: List<Int>
        get() = when (this) {
            KENDARAAN -> listOf(500, 200, 50)
            SEPEDA, JALAN -> listOf(100, 30)
        }
}

/** Satu manuver dari OSRM: dilakukan di [lokasi], lalu menyusuri jalan [nama] sejauh [jarak] m. */
data class Langkah(
    val tipe: String,
    val modifier: String?,
    val keluarKe: Int?,
    val nama: String,
    val lokasi: LatLon,
    val jarak: Double,
    val durasi: Double,
)

data class Rute(
    val titik: List<LatLon>,
    val jarak: Double,
    val durasi: Double,
    val langkah: List<Langkah>,
)

/** Hasil pencarian tempat. */
data class Tempat(val nama: String, val alamat: String, val lokasi: LatLon)

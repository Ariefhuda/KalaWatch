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

/** Hasil pencarian tempat. [kelompok] = kode [Kelompok] (kosong kalau tidak diketahui), [jenis] = sebutannya. */
data class Tempat(
    val nama: String,
    val alamat: String,
    val lokasi: LatLon,
    val jenis: String = "",
    val kelompok: Char = 'l',
    /** Seberapa yakin sumbernya tempat ini benar ada, 0..1. */
    val yakin: Float = 0.8f,
)

/** Tombol cepat "di sekitar sini". [kode] sama dengan di data luring, [tag] tag OpenStreetMap. */
enum class Kelompok(val label: String, val kode: Char, val tag: List<String>) {
    MAKAN("Makan", 'm', listOf("amenity:restaurant", "amenity:fast_food")),
    KOPI("Kopi", 'k', listOf("amenity:cafe")),
    SPBU("SPBU", 'f', listOf("amenity:fuel")),
    ATM("ATM & bank", 'a', listOf("amenity:atm", "amenity:bank")),
    MASJID("Masjid", 'j', listOf("amenity:place_of_worship")),
    GEREJA("Gereja", 'g', listOf("amenity:place_of_worship")),
    MINIMARKET("Minimarket", 'i', listOf("shop:convenience")),
    BENGKEL("Bengkel", 'c', listOf("shop:car_repair", "shop:motorcycle_repair")),
    SAKIT("Rumah sakit", 's', listOf("amenity:hospital", "amenity:clinic")),
    APOTEK("Apotek", 'o', listOf("amenity:pharmacy")),
    HOTEL("Penginapan", 'h', listOf("tourism:hotel", "tourism:guest_house")),
}

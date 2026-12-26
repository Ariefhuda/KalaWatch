# Kala Watch

Aplikasi pendamping Redmi Watch 3 untuk Android. Kala Watch terhubung langsung ke jam lewat Bluetooth, tanpa akun, dan menampilkan peta 3D di layar jam saat navigasi atau olahraga. Mi Fitness hanya dibutuhkan sekali, untuk mengambil kunci jam.

[Unduh APK terbaru](https://github.com/Ariefhuda/KalaWatch/releases/latest) · [Cara memasang](#memasang) · [Batasan](#batasan) · [Privasi](#privasi)

<img src="docs/peta-di-jam.png" width="260" alt="Peta 3D dengan petunjuk belok kanan di layar jam">

Aplikasi ini tidak resmi dan tidak berafiliasi dengan Xiaomi.

## Kompatibilitas

| | Kebutuhan | Yang sudah diuji |
|---|---|---|
| Jam | Redmi Watch 3 | Satu jam, model M2216W1, firmware 1.1.40 |
| HP | Android 8 atau lebih baru | Satu HP, Android 11 |

Model dan firmware lain belum pernah dicoba.

## Fitur

### Navigasi

Peta muncul di jam saat tab Arah terbuka, selama navigasi, dan selama olahraga direkam. Setelah selesai, tampilan jam yang lama dikembalikan.

Tujuan bisa dicari berdasarkan nama, dipilih di peta, ditempel sebagai link lokasi, atau dibagikan dari Google Maps dan WhatsApp. Petunjuk belokan dikirim ke jam, termasuk yang berasal dari navigasi Google Maps. Peta di HP punya mode siang dan malam, gedung 3D, dan lapisan kemacetan.

Untuk kendaraan, sisa rute dicek tiap dua menit. Macet, perbaikan, dan penutupan jalan ditandai merah di HP dan jam, lalu jam bergetar sekali saat lokasinya sudah dekat. Waktu tiba ikut dihitung ulang. Fitur ini memerlukan kunci TomTom gratis milikmu sendiri.

Kalau kamu pindah ke aplikasi lain saat navigasi atau merekam, peta mengecil dan tetap mengambang di layar. Peta juga ada di notifikasi. Tersedia petak pengaturan cepat, pintasan ikon, dan widget layar utama.

### Olahraga

Kala Watch merekam lari, jalan, dan sepeda dengan GPS HP. Olahraga yang direkam jam ikut masuk beserta jalur GPS-nya. Hasilnya bisa diekspor ke GPX, termasuk detak jantungnya.

Analisisnya berisi grafik detak per detik, waktu di tiap zona, beban latihan, dan seberapa cepat detak turun setelah puncak. Saat merekam dari HP, jam bisa memberi tahu kalau detak melewati batas atau pace meleset dari target.

### Kesehatan

Langkah, detak jantung, tidur, oksigen darah, dan stres diambil dari jam dan ditampilkan dalam grafik harian dan mingguan. Skor kesiapan pagi dihitung dari tidur, detak istirahat, dan beban latihan. Setelah ada 14 hari data, aplikasi mulai mencari pola antar kebiasaan. Ada juga laporan mingguan dan ekspor CSV untuk Excel.

Asisten kesehatan membandingkan angka hari ini dengan kebiasaanmu dan menjawab pertanyaan sederhana tanpa internet. Asisten ini memakai aturan, bukan model bahasa. Ringkasan 14 hari bisa kamu bagikan sendiri ke aplikasi AI pilihanmu.

### Pengaturan jam

Dari HP kamu bisa mengatur alarm, notifikasi per aplikasi, cuaca, kontrol musik, tampilan jam, dan jadwal pengukuran sensor. Fitur cari jam dan cari HP juga tersedia.

## Memasang

1. Pasangkan jam dengan Mi Fitness sekali saja, supaya jam punya kunci.
2. Ambil kunci jam (32 karakter) dengan mengikuti [panduan Gadgetbridge](https://gadgetbridge.org/basics/pairing/huami-xiaomi-server/). Kala Watch juga bisa membacanya dari file log Mi Fitness.
3. Paksa berhenti atau nonaktifkan Mi Fitness. **Jangan putuskan jam dari Mi Fitness**, karena kuncinya akan berubah.
4. Unduh APK dari [halaman rilis](https://github.com/Ariefhuda/KalaWatch/releases/latest) dan pasang di HP.
5. Buka **Jam > Sambungan**, pilih jam, lalu isi kuncinya.

> [!WARNING]
> Kunci itu memberi akses penuh ke jam. Jangan dibagikan atau ditempel di laporan masalah.

## Batasan

### Peta dan navigasi

- Peta di jam diperbarui sekitar tiap 2 sampai 3 detik selama bergerak, karena setiap pembaruan mengirim satu tampilan jam baru. Di antaranya, panah posisi bergerak sesuai kecepatanmu (5 gambar per detik).
- Peta tidak bisa digeser dari jam, karena jam menolak pemasangan aplikasi.
- Notifikasi yang masuk menutupi peta dan menunda pembaruannya sekitar 10 detik.
- Peringatan macet mengikuti kejadian yang dilaporkan TomTom. Jalan yang sekadar padat bisa berwarna merah di peta tanpa peringatan, dan rute tidak dialihkan otomatis.
- Lokasi langsung (live location) dari Google Maps dan WhatsApp tidak bisa dibaca. Pakai pin biasa.

### Firmware jam

- Firmware 1.1.40 menolak alarm dari HP. Alarm Kala Watch disimpan di HP dan menggetarkan jam. Kalau jam terputus, HP yang berbunyi.
- Firmware 1.1.40 tidak punya getaran khusus, jadi belok kiri dan kanan tidak bisa dibedakan dari getarnya.
- Oksigen darah harus diukur dari jam. Hasilnya ikut tersinkron.
- Kala Watch tidak memperbarui firmware. Pakai Mi Fitness kalau perlu.

### Data kesehatan

Angka kesehatan berasal dari sensor jam dan bukan untuk keperluan medis. Asisten tidak mendiagnosis. Skor kesiapan dan beban latihan memakai rumus sederhana, buatan sendiri atau yang umum dipakai, dan belum divalidasi secara klinis. Rumusnya ada di `Kesiapan.kt` dan `Latihan.kt`.

## Privasi

Data kesehatan, rute, dan kunci jam hanya disimpan di HP dan tidak ikut cadangan. Yang dikirim lewat internet:

| Untuk | Yang dikirim | Ke |
|---|---|---|
| Peta | Area yang dilihat | OpenFreeMap |
| Rute | Titik awal dan tujuan | OSRM (FOSSGIS) |
| Cari tempat | Kata pencarian dan perkiraan wilayah (sekitar 1 km) | Photon (komoot), dan Nominatim saat tombol cari ditekan |
| Pilih titik di peta | Koordinat titik itu (sekitar 10 m), untuk mencari namanya | Photon (komoot) |
| Kemacetan, kalau dinyalakan | Wilayah peta yang dilihat, rute kendaraanmu, dan kunci TomTom milikmu | TomTom |
| Tempat di sekitar | Perkiraan lokasi (sekitar 100 m) dan jenis tempat | Photon (komoot) |
| Cuaca | Lokasi yang dibulatkan ke sekitar 1 km | Open-Meteo |
| Tautan pendek Google Maps | Tautannya | Google |

Ringkasan kesehatan hanya keluar dari HP kalau kamu sendiri yang menekan **Bahas dengan aplikasi AI**, **Bagikan laporan**, atau **Ekspor data**.

## Membangun dari kode

Butuh Android Studio dengan JDK 17 atau lebih baru.

```
./gradlew testDebugUnitTest assembleDebug
```

Aset di `app/src/main/assets` dibuat dengan skrip di folder `alat`:

| Aset | Skrip |
|---|---|
| `watchface`, cetakan tampilan jam | `buat_cetakan_watchface.py`, dengan [Mi Create](https://github.com/ooflet/Mi-Create) |
| `tempat`, data tempat luring | `buat_data_tempat.py` |
| `pembuka`, peta kota di layar pembuka | `buat_peta_pembuka.py` |

## Lisensi dan sumber

Kala Watch berlisensi [AGPL-3.0](LICENSE). Protokol jam diport dari [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0).

- Peta: © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), disajikan OpenFreeMap. Potongan peta di layar pembuka juga dari OpenStreetMap (ODbL).
- Rute: OSRM/FOSSGIS.
- Data tempat luring Medan dan sekitarnya: [Overture Maps Foundation](https://overturemaps.org/) (Meta, Microsoft: CDLA-Permissive-2.0; Foursquare: Apache-2.0; AllThePlaces: CC0).
- Cuaca: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0).
- Font: Bricolage Grotesque dan Instrument Sans (SIL OFL 1.1).

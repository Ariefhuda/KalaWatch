# Kala Watch

Aplikasi Android untuk Redmi Watch 3 yang bicara langsung ke jam lewat Bluetooth, tanpa Mi Fitness dan tanpa akun. Fitur utamanya: peta 3D di layar jam saat navigasi dan lari.

![Peta 3D di layar jam](docs/peta-di-jam.png)

**Status: beta.** Baru diuji pada satu jam (Redmi Watch 3, model M2216W1, firmware 1.1.40) dan satu HP (Android 11). Aplikasi ini tidak resmi dan tidak berafiliasi dengan Xiaomi.

## Yang bisa dilakukan

- **Peta di jam.** Saat navigasi atau rekam olahraga, tampilan jam berganti menjadi peta 3D, lalu dikembalikan setelah selesai.
- **Arah.** Cari tempat, atau bagikan lokasi dari Google Maps atau WhatsApp ke Kala Watch. Petunjuk belokan dikirim ke jam. Petunjuk dari navigasi Google Maps juga bisa diteruskan.
- **Olahraga.** Rekam lari, jalan, dan sepeda dengan GPS HP. Olahraga yang direkam jam ikut masuk, lengkap dengan jalur GPS. Bisa diekspor ke GPX.
- **Kesehatan.** Langkah, detak jantung, tidur, oksigen darah, dan stres dari jam, dengan grafik harian dan mingguan.
- **Asisten kesehatan.** Membandingkan angka hari ini dengan kebiasaanmu sendiri dan menjawab pertanyaan sederhana, langsung di HP tanpa internet. Isinya aturan, bukan model bahasa. Kalau mau membahas lebih jauh, ringkasan 14 hari bisa dibagikan ke aplikasi AI pilihanmu.
- **Jam.** Alarm, notifikasi per aplikasi, cuaca, kontrol musik, cari jam, cari HP, ganti tampilan jam, dan jadwal pengukuran sensor.

## Batasnya

- Peta di jam diperbarui sekitar tiap 15 detik, karena setiap pembaruan mengirim satu tampilan jam baru. Hanya denyut penanda posisi yang bergerak tiap detik.
- Firmware 1.1.40 menolak alarm dari HP. Alarm Kala Watch disimpan di HP dan menggetarkan jam. Kalau jam terputus, HP yang berbunyi.
- Oksigen darah tidak bisa diukur otomatis di jam ini. Ukur dari jamnya, hasilnya ikut tersinkron.
- Lokasi langsung (live location) Google Maps dan WhatsApp tidak bisa dibaca. Minta pin biasa.
- Aplikasi ini tidak memperbarui firmware jam. Pakai Mi Fitness kalau perlu.
- Angka kesehatan berasal dari sensor jam dan bukan untuk keperluan medis. Asisten tidak mendiagnosis.

## Memasang

1. Pasangkan jam dengan Mi Fitness sekali saja, supaya jam punya kunci.
2. Ambil kunci jam (32 karakter). Caranya ada di [panduan Gadgetbridge](https://gadgetbridge.org/basics/pairing/huami-xiaomi-server/). Kala Watch juga bisa membacanya dari file log Mi Fitness.
3. Paksa berhenti atau nonaktifkan Mi Fitness. **Jangan** putuskan jam dari sana, karena kuncinya akan berubah.
4. Pasang Kala Watch, buka **Jam > Sambungan**, pilih jam, lalu isi kuncinya.

Kunci itu memberi akses penuh ke jam. Jangan dibagikan atau ditempel di laporan masalah.

## Privasi

Data kesehatan, rute, dan kunci jam hanya disimpan di HP dan tidak ikut cadangan. Yang dikirim lewat internet:

| Untuk | Yang dikirim | Ke |
|---|---|---|
| Peta | Area yang dilihat | OpenFreeMap |
| Rute | Titik awal dan tujuan | OSRM (FOSSGIS) |
| Cari tempat | Kata pencarian dan perkiraan wilayah | Nominatim |
| Cuaca | Lokasi yang dibulatkan ke sekitar 1 km | Open-Meteo |
| Tautan pendek Google Maps | Tautannya | Google |

Ringkasan kesehatan hanya keluar dari HP kalau kamu sendiri yang menekan **Bahas dengan aplikasi AI**.

## Membangun dari kode

Butuh Android Studio dengan JDK 17 atau lebih baru.

```
./gradlew testDebugUnitTest assembleDebug
```

Cetakan tampilan jam di `app/src/main/assets/watchface` dibuat dengan [Mi Create](https://github.com/ooflet/Mi-Create) lewat `alat/buat_cetakan_watchface.py`.

## Lisensi dan sumber

Kala Watch berlisensi [AGPL-3.0](LICENSE). Protokol jam diport dari [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0).

Peta © OpenStreetMap contributors, disajikan OpenFreeMap. Rute oleh OSRM/FOSSGIS. Cuaca oleh [Open-Meteo](https://open-meteo.com/) (CC BY 4.0). Font Bricolage Grotesque dan Instrument Sans (SIL OFL 1.1).

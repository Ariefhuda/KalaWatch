package com.kalawatch.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kalawatch.data.Kelompok
import com.kalawatch.data.Moda
import com.kalawatch.data.RoutingClient
import com.kalawatch.data.Rute
import com.kalawatch.data.Tempat
import com.kalawatch.geo.LatLon
import com.kalawatch.nav.NavRepository
import com.kalawatch.nav.NavService
import com.kalawatch.nav.Pengaturan
import com.kalawatch.nav.Sesi
import com.kalawatch.watch.WatchNotifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val pengaturan = Pengaturan(app)
    private val jam = WatchNotifier(app)

    var kataCari by mutableStateOf("")
        private set
    var hasilCari by mutableStateOf<List<Tempat>>(emptyList())
        private set
    var mencari by mutableStateOf(false)
        private set
    var tujuan by mutableStateOf<Tempat?>(null)
        private set
    var moda by mutableStateOf(pengaturan.moda)
        private set
    var pratinjau by mutableStateOf<Rute?>(null)
        private set
    var memuatRute by mutableStateOf(false)
        private set
    var pesan by mutableStateOf<String?>(null)

    private var tugasCari: Job? = null
    private var tugasRute: Job? = null

    private val pencari = com.kalawatch.data.Pencari(app)
    /** Kelompok yang sedang ditampilkan (tombol cepat), null kalau sedang mencari biasa. */
    var kelompok by mutableStateOf<Kelompok?>(null)
        private set
    /** Keterangan di daftar hasil: kosong, gagal, atau null kalau tidak ada yang perlu dikatakan. */
    var kabarCari by mutableStateOf<String?>(null)
        private set
    /** true = tombol "Cari lebih lengkap" masih berguna. */
    var bisaLengkap by mutableStateOf(false)
        private set
    var riwayat by mutableStateOf(pengaturan.bacaTempat("riwayat"))
        private set
    var rumah by mutableStateOf(pengaturan.bacaTempat("rumah").firstOrNull())
        private set
    var kerja by mutableStateOf(pengaturan.bacaTempat("kerja").firstOrNull())
        private set

    init { viewModelScope.launch { pencari.siapkan() } }

    /** Posisi sekarang, atau yang terakhir diketahui, supaya hasil tetap dari kota sendiri sebelum GPS siap. */
    val dekat: LatLon? get() = NavRepository.posisi.value?.titik ?: pengaturan.lokasiTerakhir

    /** Lokasi atau tautan peta yang baru disalin, ditawarkan saat kotak cari dibuka. */
    var salinan by mutableStateOf<String?>(null)
        private set

    fun periksaSalinan() {
        val c = getApplication<Application>().getSystemService(android.content.ClipboardManager::class.java)
        val teks = runCatching { c.primaryClip?.getItemAt(0)?.text?.toString()?.take(4_000) }.getOrNull()
        salinan = teks?.takeIf { com.kalawatch.data.TautanLokasi.baca(it) != null }
    }

    fun ubahKata(k: String) {
        // Tautan atau koordinat yang ditempel langsung dibuka, tidak dicari sebagai kata.
        if (k.length - kataCari.length > 5 && com.kalawatch.data.TautanLokasi.baca(k) != null) { bukaTautan(k); return }
        kataCari = k
        kelompok = null
        kabarCari = null
        tugasCari?.cancel()
        val kata = k.trim()
        bisaLengkap = kata.length >= 2
        if (kata.length < 2) { hasilCari = emptyList(); mencari = false; return }
        tugasCari = viewModelScope.launch {
            mencari = true
            // Data di HP dulu (seketika), lalu dilengkapi dari internet setelah berhenti mengetik.
            hasilCari = pencari.luring(kata, dekat)
            delay(350)
            muat { pencari.cari(kata, dekat) }
        }
    }

    /** Tombol cari di papan ketik: mesin cari kedua ikut ditanya. */
    fun cariLengkap() {
        val kata = kataCari.trim()
        if (kata.length < 2 || kelompok != null) return
        if (com.kalawatch.data.TautanLokasi.baca(kata) != null) { bukaTautan(kata); return }
        tugasCari?.cancel()
        tugasCari = viewModelScope.launch {
            mencari = true
            muat { pencari.cari(kata, dekat, lengkap = true) }
            bisaLengkap = false
        }
    }

    fun cariKelompok(k: Kelompok) {
        val titik = dekat
        if (titik == null) { pesan = "Menunggu lokasi GPS"; return }
        batal()
        kelompok = k; kataCari = k.label; bisaLengkap = false
        tugasCari = viewModelScope.launch { mencari = true; muat { pencari.sekitar(k, titik) } }
    }

    private suspend fun muat(ambil: suspend () -> List<Tempat>) {
        try {
            hasilCari = ambil()
            kabarCari = if (hasilCari.isEmpty()) "Tidak ketemu. Coba nama lain, atau tekan lama di peta." else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            kabarCari = "Gagal mencari. Periksa internetmu."
        }
        mencari = false
    }

    fun pilih(t: Tempat) {
        tugasCari?.cancel()
        mencari = false; kabarCari = null; kelompok = null; bisaLengkap = false
        tujuan = t
        hasilCari = emptyList()
        kataCari = t.nama
        riwayat = (listOf(t) + riwayat.filter { it.nama != t.nama || it.lokasi != t.lokasi }).take(8)
        pengaturan.simpanTempat("riwayat", riwayat)
        hitungRute()
    }

    /** true = peta sedang digeser untuk memilih titik di tengah layar. */
    var memilihTitik by mutableStateOf(false)
    suspend fun tempatDalam(s: Double, b: Double, u: Double, t: Double) = pencari.dalam(s, b, u, t)

    fun hapusRiwayat() { riwayat = emptyList(); pengaturan.simpanTempat("riwayat", riwayat) }

    fun simpanRumah() { tujuan?.let { rumah = it; pengaturan.simpanTempat("rumah", listOf(it)); pesan = "Disimpan sebagai Rumah" } }
    fun simpanKerja() { tujuan?.let { kerja = it; pengaturan.simpanTempat("kerja", listOf(it)); pesan = "Disimpan sebagai Kampus/Kerja" } }

    fun pilihTitik(p: LatLon) {
        memilihTitik = false
        batal()
        memuatRute = true
        tugasCari = viewModelScope.launch {
            val nama = kotlinx.coroutines.withTimeoutOrNull(2_500) { pencari.namaTitik(p) }
            memuatRute = false
            pilih(Tempat(nama ?: String.format(Locale.US, "Titik %.5f, %.5f", p.lat, p.lon), "Dipilih dari peta", p))
        }
    }

    /** Lokasi yang dibagikan dari Google Maps, WhatsApp, atau aplikasi lain. */
    fun bukaTautan(teks: String) {
        // Lokasi baru yang sengaja dibuka menggantikan navigasi yang sedang jalan.
        if (NavRepository.sesi.value != null) NavService.stop(getApplication())
        batal(); salinan = null
        memuatRute = true
        tugasCari = viewModelScope.launch {
            runCatching { com.kalawatch.data.TautanLokasi.selesaikan(teks, dekat) { k, d -> pencari.cari(k, d, lengkap = true) } }
                .onSuccess { memuatRute = false; pilih(it) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; memuatRute = false; pesan = it.message?.takeIf { _ -> it is java.io.IOException && it !is java.net.UnknownHostException } ?: "Tautan gagal dibuka: periksa internet" }
        }
    }

    fun ubahModa(m: Moda) {
        moda = m
        pengaturan.moda = m
        hitungRute()
    }

    fun batal() {
        tugasRute?.cancel()
        tugasCari?.cancel()
        mencari = false; memuatRute = false; kabarCari = null; kelompok = null; bisaLengkap = false
        tujuan = null
        pratinjau = null
        if (NavRepository.sesi.value == null) NavRepository.macet.value = null
        kataCari = ""
        hasilCari = emptyList()
    }

    private fun hitungRute() {
        val t = tujuan ?: return
        val dari = NavRepository.posisi.value?.titik
        if (dari == null) {
            pesan = "Menunggu lokasi GPS…"
            return
        }
        tugasRute?.cancel()
        tugasRute = viewModelScope.launch {
            memuatRute = true
            pratinjau = null
            runCatching { RoutingClient.rute(dari, t.lokasi, moda) }
                .onSuccess { pratinjau = it }
                .onFailure { pesan = it.message ?: "Gagal menghitung rute" }
            memuatRute = false
            // Rutenya sudah bisa dipakai; kabar macet menyusul.
            val r = pratinjau; val kunci = pengaturan.kunciRute(moda)
            if (r != null && kunci != null) runCatching { com.kalawatch.data.MacetRute.ambil(kunci, com.kalawatch.data.GarisRute(r)) }
                .onSuccess { if (pratinjau === r) NavRepository.macet.value = it }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; com.kalawatch.link.Jam.log("Cek macet gagal: ${it.message}") }
        }
    }

    fun ulangiRuteKalauPerlu() {
        if (tujuan != null && pratinjau == null && !memuatRute) hitungRute()
    }

    fun mulai() {
        val t = tujuan ?: return
        val r = pratinjau ?: return
        NavRepository.sesi.value = Sesi(t.lokasi, t.nama, moda, r)
        NavService.mulai(getApplication())
        if (!(pengaturan.petaWatchface && com.kalawatch.link.Jam.siap)) jam.kirim("🧭 Navigasi mulai", "Menuju ${t.nama}")
    }

    fun stop() {
        NavService.stop(getApplication())
        batal()
    }

    fun tesJam() {
        com.kalawatch.link.Jam.log("Tes petunjuk ditekan (kirim ke jam: ${pengaturan.kirimKeJam})")
        if (!pengaturan.kirimKeJam) {
            pesan = "Aktifkan dulu \"Kirim ke jam\" di pengaturan"
            return
        }
        if (com.kalawatch.link.Jam.siap) {
            jam.kirimTesPeta(com.kalawatch.nav.NavRepository.posisi.value?.titik)
            pesan = "Petunjuk tes dengan peta mini dikirim. Cek jammu."
            return
        }
        val panah = if (pengaturan.teksSaja) "KIRI" else "⬅️"
        jam.kirim("$panah 200 m", "Tes Kala Watch · kalau ini muncul di jam, berhasil!")
        pesan = "Notifikasi tes dikirim. Cek jammu."
    }
}

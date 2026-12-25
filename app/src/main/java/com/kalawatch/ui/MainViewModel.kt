package com.kalawatch.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kalawatch.data.GeocodeClient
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

    fun ubahKata(k: String) {
        kataCari = k
        tugasCari?.cancel()
        if (k.trim().length < 3) {
            hasilCari = emptyList()
            mencari = false
            return
        }
        // Tunggu pengguna berhenti mengetik dulu (aturan pakai Nominatim: jangan banjiri server).
        tugasCari = viewModelScope.launch {
            delay(700)
            mencari = true
            runCatching { GeocodeClient.cari(k.trim(), NavRepository.posisi.value?.titik) }
                .onSuccess { hasilCari = it; if (it.isEmpty()) pesan = "Tempat tidak ditemukan" }
                .onFailure { pesan = "Gagal mencari: periksa internet" }
            mencari = false
        }
    }

    fun pilih(t: Tempat) {
        tujuan = t
        hasilCari = emptyList()
        kataCari = t.nama
        hitungRute()
    }

    fun pilihTitik(p: LatLon) {
        pilih(Tempat(String.format(Locale.US, "Titik %.5f, %.5f", p.lat, p.lon), "Dipilih dari peta", p))
    }

    /** Lokasi yang dibagikan dari Google Maps, WhatsApp, atau aplikasi lain. */
    fun bukaTautan(teks: String) {
        batal()
        memuatRute = true
        viewModelScope.launch {
            runCatching { com.kalawatch.data.TautanLokasi.selesaikan(teks, NavRepository.posisi.value?.titik) }
                .onSuccess { memuatRute = false; pilih(it) }
                .onFailure { memuatRute = false; pesan = it.message?.takeIf { _ -> it is java.io.IOException && it !is java.net.UnknownHostException } ?: "Tautan gagal dibuka: periksa internet" }
        }
    }

    fun ubahModa(m: Moda) {
        moda = m
        pengaturan.moda = m
        hitungRute()
    }

    fun batal() {
        tugasRute?.cancel()
        tujuan = null
        pratinjau = null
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
        jam.kirim("🧭 Navigasi mulai", "Menuju ${t.nama}")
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

package com.kalawatch.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.kalawatch.link.Jam
import com.kalawatch.link.LayananJam
import com.kalawatch.link.Setelan
import com.kalawatch.nav.LocationTracker
import com.kalawatch.nav.NavRepository
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private lateinit var gps: LocationTracker
    private var lokasiDisimpan = 0L
    private var tabDiminta by mutableStateOf<Tab?>(null)

    private val mintaIzin = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (bolehLokasi()) gps.mulai()
        val set = Setelan(this)
        if (bolehBluetooth() && set.lengkap && set.sambungOtomatis && Jam.keadaan.value.tahap == com.kalawatch.link.Tahap.MATI) {
            LayananJam.mulai(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Jam.init(this)
        gps = LocationTracker(this, 2_000) { p ->
            if (NavRepository.sesi.value == null) NavRepository.posisi.value = p
            if (p.waktu - lokasiDisimpan > 60_000 || lokasiDisimpan == 0L) { lokasiDisimpan = p.waktu; com.kalawatch.nav.Pengaturan(this).lokasiTerakhir = p.titik }
        }
        mintaSemuaIzin()
        tanganiIntent(intent)

        setContent {
            KalaTheme {
                var pembuka by rememberSaveable { mutableStateOf(savedInstanceState == null && tabDiminta == null) }
                var tab by rememberSaveable { mutableStateOf(Tab.HARI_INI) }
                var hari by rememberSaveable { mutableStateOf(java.time.LocalDate.now()) }
                var metrik by rememberSaveable { mutableStateOf<Metrik?>(null) }
                var asisten by rememberSaveable { mutableStateOf(false) }
                var lari by rememberSaveable { mutableStateOf<Long?>(null) }
                tabDiminta?.let { tab = it; tabDiminta = null }
                Box(Modifier.fillMaxSize().background(Malam)) {
                    if (pembuka) {
                        Pembuka { pembuka = false }
                    } else {
                        BackHandler(enabled = tab != Tab.HARI_INI) { tab = Tab.HARI_INI }
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                AnimatedContent(tab, transitionSpec = {
                                    val arah = if (targetState > initialState) 1 else -1
                                    (slideInHorizontally(tween(240)) { arah * it / 10 } + fadeIn(tween(240))) togetherWith fadeOut(tween(120))
                                }, label = "tab") { t ->
                                    when (t) {
                                        Tab.HARI_INI -> Crossfade(metrik to asisten, animationSpec = tween(200), label = "metrik") { (m, a) ->
                                            if (a) LayarAsisten { asisten = false }
                                            else if (m != null) DetailMetrik(m, hari) { metrik = null }
                                            else Beranda(hari, { hari = it }, { metrik = it }, { lari = it; tab = Tab.OLAHRAGA }, { asisten = true }, { tab = Tab.JAM })
                                        }
                                        Tab.OLAHRAGA -> Olahraga(lari, { lari = it }) { bolehLokasi().also { if (!it) mintaSemuaIzin() } }
                                        Tab.ARAH -> MapScreen(vm)
                                        Tab.JAM -> LayarJam(mintaIzinBluetooth = { mintaSemuaIzin() })
                                    }
                                }
                            }
                            NavBawah(tab) { if (it == tab) { metrik = null; lari = null; asisten = false }; tab = it }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        tanganiIntent(intent)
    }

    /** Untuk uji dari laptop: adb shell am start -n com.kalawatch/.ui.MainActivity --ez tes_peta true */
    private fun tanganiIntent(i: android.content.Intent?) {
        val teks = when (i?.action) {
            android.content.Intent.ACTION_SEND -> i.getStringExtra(android.content.Intent.EXTRA_TEXT)
            android.content.Intent.ACTION_VIEW -> i.dataString
            else -> null
        }
        if (teks != null) { tabDiminta = Tab.ARAH; vm.bukaTautan(teks.take(4000)); i?.action = null }
        // Perintah uji lewat adb hanya ada di versi debug: activity ini bisa dipanggil aplikasi lain.
        if (!com.kalawatch.BuildConfig.DEBUG) return
        i?.getStringExtra("tab")?.let { n -> tabDiminta = Tab.entries.firstOrNull { it.name == n } }
        if (i?.getBooleanExtra("tes_peta", false) == true) vm.tesJam()
        // adb push file.face /sdcard/Android/data/com.kalawatch/files/ lalu --es pasang_wf file.face
        i?.getStringExtra("pasang_wf")?.let { nama ->
            val f = java.io.File(getExternalFilesDir(null), nama)
            val galat = if (f.isFile) Jam.pasangWatchface(f.readBytes()) else "File $nama tidak ada"
            galat?.let { Jam.log(it) }
        }
        if (i?.getBooleanExtra("uji_jam", false) == true) com.kalawatch.link.UjiJam.mulai(lifecycleScope)
        if (i?.getBooleanExtra("jajaki", false) == true) com.kalawatch.link.UjiJam.jajaki(lifecycleScope)
        if (i?.getBooleanExtra("uji_alarm", false) == true) com.kalawatch.link.UjiJam.alarmBunyi(lifecycleScope)
        if (i?.getBooleanExtra("daftar_wf", false) == true) Jam.mintaDaftarWatchface()
        // Hanya watchface buatan Kala (ID 1672100xx) yang boleh dihapus lewat perintah ini.
        i?.getStringExtra("hapus_wf")?.takeIf { it.matches(Regex("1672100\\d{2}")) }?.let { Jam.hapusWatchface(it) }
        if (i?.getBooleanExtra("tes_wf_peta", false) == true) tesWatchfacePeta()
        if (i?.getBooleanExtra("lembar_pembuka", false) == true)
            java.io.File(getExternalFilesDir(null), "pembuka.png").outputStream().use { lembarPembuka().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        if (i?.getBooleanExtra("pratinjau_wf", false) == true) tesWatchfacePeta(kirim = false)
        if (i?.getBooleanExtra("pratinjau_lari", false) == true) lifecycleScope.launch {
            val l = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.kalawatch.sehat.Gudang.ambil(this@MainActivity).daftarLari().first { it.titik.size > 100 } }
            val r = l.rute.take(l.titik.size * 2 / 3)
            val b = com.kalawatch.nav.PetaJam.gambar(this@MainActivity, com.kalawatch.nav.PetaJam.Isi(r, r.last(), com.kalawatch.geo.arah(r[r.size - 8], r.last()), null, "", "2,03 km", "13:36   6:42/km   173 bpm", jejak = true))
            java.io.File(getExternalFilesDir(null), "lari.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            Jam.log("Pratinjau lari tersimpan")
        }
        if (i?.getBooleanExtra("wf_selesai", false) == true) com.kalawatch.link.WatchfaceNav.selesai()
    }

    private var simulasi: kotlinx.coroutines.Job? = null

    /** Simulasi jalan satu menit di pusat Medan (12 m/detik). [kirim] false = hanya simpan gambar pertamanya di HP. */
    fun tesWatchfacePeta(kirim: Boolean = true) {
        if (kirim) { simulasi?.cancel(); com.kalawatch.link.WatchfaceNav.tes = true }
        val job = lifecycleScope.launch {
            val dari = com.kalawatch.geo.LatLon(3.5897, 98.6738); val ke = com.kalawatch.geo.LatLon(3.5835, 98.6805)
            val rute = runCatching { com.kalawatch.data.RoutingClient.rute(dari, ke, com.kalawatch.data.Moda.KENDARAAN) }
                .onFailure { Jam.log("Rute contoh gagal: ${it.message}") }.getOrNull() ?: return@launch
            val mesin = com.kalawatch.nav.NavEngine(rute)
            if (!kirim) {
                val b = com.kalawatch.nav.PetaJam.gambar(this@MainActivity, com.kalawatch.nav.isiPetaJam(rute, mesin.perbarui(rute.titik.first()), false, 0.0, 0))
                java.io.File(getExternalFilesDir(null), "pratinjau.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                Jam.log("Pratinjau peta tersimpan")
                return@launch
            }
            for (detik in 0..60) {
                // Navigasi atau rekaman sungguhan selalu didahulukan.
                if (com.kalawatch.nav.NavRepository.sesi.value != null || com.kalawatch.nav.Rekam.aktif || !com.kalawatch.link.WatchfaceNav.tes) return@launch
                val k = mesin.perbarui(titikPadaJarak(rute.titik, detik * 12.0))
                com.kalawatch.link.WatchfaceNav.perbarui(this@MainActivity, com.kalawatch.nav.isiPetaJam(rute, k, false, 12.0, android.os.SystemClock.elapsedRealtime()), paksa = detik == 0)
                if (k.tiba) break
                kotlinx.coroutines.delay(1_000)
            }
            Jam.log("Simulasi peta selesai")
        }
        if (kirim) simulasi = job
    }

    private fun titikPadaJarak(t: List<com.kalawatch.geo.LatLon>, meter: Double): com.kalawatch.geo.LatLon {
        var sisa = meter
        for (i in 1 until t.size) {
            val d = com.kalawatch.geo.jarak(t[i - 1], t[i])
            if (sisa <= d) return com.kalawatch.geo.geser(t[i - 1], com.kalawatch.geo.arah(t[i - 1], t[i]), sisa)
            sisa -= d
        }
        return t.last()
    }

    private fun mintaSemuaIzin() {
        val izin = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
        }
        val kurang = izin.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (kurang.isNotEmpty()) mintaIzin.launch(kurang.toTypedArray())
        else {
            val set = Setelan(this)
            if (set.lengkap && set.sambungOtomatis && Jam.keadaan.value.tahap == com.kalawatch.link.Tahap.MATI) LayananJam.mulai(this)
        }
    }

    override fun onStart() {
        super.onStart()
        if (bolehLokasi()) gps.mulai()
    }

    override fun onStop() {
        gps.berhenti()
        super.onStop()
    }

    private fun bolehLokasi() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun bolehBluetooth() = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}

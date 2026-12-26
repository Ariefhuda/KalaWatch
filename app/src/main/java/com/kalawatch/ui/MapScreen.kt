package com.kalawatch.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
import com.kalawatch.data.Kelompok
import com.kalawatch.data.Tempat
import com.kalawatch.geo.jarak
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.data.Moda
import com.kalawatch.geo.formatDurasi
import com.kalawatch.geo.formatJarak
import com.kalawatch.nav.NavRepository

@Composable
fun MapScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val kepadatan = LocalDensity.current.density
    val posisi by NavRepository.posisi.collectAsState()
    val sesi by NavRepository.sesi.collectAsState()
    val kemajuan by NavRepository.kemajuan.collectAsState()
    val menghitungUlang by NavRepository.menghitungUlang.collectAsState()
    val macet by NavRepository.macet.collectAsState()
    val kendali = remember { KendaliPeta() }
    var bukaLapisan by remember { mutableStateOf(false) }
    var lapisan by remember { mutableStateOf(vm.pengaturan.lapisan()) }
    var bukaPengaturan by remember { mutableStateOf(false) }
    val navigasi = sesi != null
    var fokusCari by remember { mutableStateOf(false) }
    val fokus = LocalFocusManager.current
    androidx.activity.compose.BackHandler(enabled = !navigasi && (vm.memilihTitik || vm.kataCari.isNotEmpty() || vm.tujuan != null || fokusCari)) { vm.memilihTitik = false; vm.batal(); fokus.clearFocus() }

    val kompas by remember { com.kalawatch.nav.arahKompas(context.applicationContext) }.collectAsStateWithLifecycle<Float?>(null)
    // Selama layar ini terbuka, peta yang sama hidup di jam.
    val daur = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(daur) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START) com.kalawatch.nav.PetaBebas.buka()
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) com.kalawatch.nav.PetaBebas.tutup()
        }
        daur.lifecycle.addObserver(o)
        onDispose { daur.lifecycle.removeObserver(o); com.kalawatch.nav.PetaBebas.tutup() }
    }
    val keadaanJam by com.kalawatch.link.Jam.keadaan.collectAsState()
    LaunchedEffect(posisi, vm.pratinjau, navigasi, keadaanJam.tahap, macet) {
        kotlinx.coroutines.delay(400)
        posisi?.let { com.kalawatch.nav.PetaBebas.perbarui(context, it, vm.pratinjau, vm.tujuan?.nama, kompas) }
    }
    val petaDiJam by com.kalawatch.link.WatchfaceNav.tampil.collectAsState()

    // Pesan singkat dari ViewModel.
    LaunchedEffect(vm.pesan) {
        vm.pesan?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.pesan = null }
    }
    // Lokasi baru datang setelah tujuan dipilih: hitung rute yang tertunda.
    LaunchedEffect(posisi != null) { vm.ulangiRuteKalauPerlu() }
    // Rute baru: tampilkan seluruhnya. Mulai navigasi: kembali mengikuti posisi.
    LaunchedEffect(vm.pratinjau, kendali.map) {
        if (!navigasi) vm.pratinjau?.let { kendali.lihatRute(it, (440 * kepadatan).toInt()) }
    }
    LaunchedEffect(navigasi, vm.tujuan == null) { if (navigasi || vm.tujuan == null) kendali.ikuti() }

    val arah = when {
        navigasi && kemajuan != null -> posisi?.arah ?: kemajuan!!.arahRute.toFloat()
        else -> posisi?.arah ?: kompas ?: 0f
    }

    Box(Modifier.fillMaxSize().background(Latar)) {
        NeonMap(
            kendali = kendali,
            posisi = if (navigasi) kemajuan?.titikDiRute ?: posisi?.titik else posisi?.titik,
            arah = arah,
            rute = sesi?.rute ?: vm.pratinjau,
            macet = macet?.takeIf { it.rute === (sesi?.rute ?: vm.pratinjau) }?.diDepan(if (navigasi) kemajuan?.sepanjang ?: 0.0 else 0.0)?.map { it.titik }.orEmpty(),
            tujuan = sesi?.tujuan ?: vm.tujuan?.lokasi,
            manuver = kemajuan?.manuver?.lokasi?.takeIf { navigasi },
            navigasi = navigasi,
            modifier = Modifier.fillMaxSize(),
            lapisan = lapisan, akurasi = posisi?.akurasi,
            onTekanLama = { if (!navigasi) vm.pilihTitik(it) },
            tempatDalam = vm::tempatDalam,
            onTempat = { if (!navigasi) { vm.memilihTitik = false; fokus.clearFocus(); vm.pilih(it) } },
        )

        if (navigasi) {
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp)) {
                PanelPetunjuk(kemajuan, menghitungUlang)
                val s = kemajuan?.sepanjang ?: 0.0
                macet?.takeIf { it.rute === sesi?.rute && !menghitungUlang }?.diDepan(s)?.firstOrNull { it.penting }?.let {
                    Spacer(Modifier.height(8.dp)); BilahMacet(it, s)
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                BarisPeta(kendali, lapisan, navigasi = true) { bukaLapisan = true }
                Spacer(Modifier.height(10.dp))
                val statusJam = when {
                    !vm.pengaturan.petaWatchface -> "Peta di jam dimatikan"
                    keadaanJam.tahap != com.kalawatch.link.Tahap.SIAP -> "Jam tidak tersambung"
                    petaDiJam -> "Peta tampil di jam"
                    else -> "Menyiapkan peta di jam"
                }
                BilahPerjalanan(kemajuan, sesi?.namaTujuan.orEmpty(), statusJam, petaDiJam, posisi?.kecepatan, vm::stop)
            }
        } else if (vm.memilihTitik) {
            // Ujung bawah pin tepat di tengah peta.
            Icon(Icons.Filled.Place, null, Modifier.align(Alignment.Center).padding(bottom = 48.dp).size(48.dp), tint = Magenta)
            PanelPilihTitik(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                pakai = { kendali.tengah()?.let(vm::pilihTitik) }, batal = { vm.memilihTitik = false },
            )
        } else {
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp)) {
                KotakCari(vm, { fokusCari = it; if (it) vm.periksaSalinan() }, onPengaturan = { bukaPengaturan = true })
                Spacer(Modifier.height(8.dp))
                when {
                    vm.hasilCari.isNotEmpty() || vm.kabarCari != null -> DaftarHasil(vm, lokasiLama = posisi == null)
                    vm.tujuan == null && vm.kataCari.isEmpty() -> {
                        val salinan = vm.salinan
                        if (fokusCari && salinan != null) Keping("Buka lokasi yang disalin", Icons.Filled.Place) { fokus.clearFocus(); vm.bukaTautan(salinan) }
                        else TombolCepat(vm)
                        if (fokusCari && vm.riwayat.isNotEmpty()) { Spacer(Modifier.height(8.dp)); DaftarRiwayat(vm) }
                    }
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                // Selagi mencari, layar dipakai untuk hasilnya.
                if (!fokusCari && vm.hasilCari.isEmpty()) {
                    BarisPeta(kendali, lapisan, navigasi = false) { bukaLapisan = true }
                    Spacer(Modifier.height(10.dp))
                    PanelRute(vm)
                }
            }
        }
    }

    if (bukaLapisan) LembarLapisan(vm.pengaturan, { lapisan = it }) { bukaLapisan = false }
    if (bukaPengaturan) LembarPengaturan(vm) { bukaPengaturan = false }
}

internal fun com.kalawatch.nav.Pengaturan.lapisan() = Lapisan(petaTerang, gedung3d, kunciMacet.takeIf { macet && it.isNotEmpty() })

/** Sumber peta di kiri, tombol peta di kanan. Selalu di atas panel, jadi tidak saling menutupi. */
@Composable
private fun BarisPeta(kendali: KendaliPeta, lapisan: Lapisan, navigasi: Boolean, onLapisan: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            "© OpenStreetMap" + if (lapisan.macet != null) ", macet © TomTom" else "",
            Modifier.clip(CircleShape).background(Latar.copy(alpha = .7f)).padding(horizontal = 8.dp, vertical = 2.dp), color = TeksRedup, fontSize = 11.sp,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallFloatingActionButton(onClick = onLapisan, containerColor = Panel, contentColor = Teks, shape = CircleShape) { Icon(Icons.Filled.Layers, "Tampilan peta") }
            if (!navigasi || !kendali.mengikuti) SmallFloatingActionButton(
                onClick = { if (navigasi) kendali.ikuti() else kendali.tekanPusat() },
                containerColor = if (kendali.mengikuti) Neon else Panel, contentColor = if (kendali.mengikuti) Latar else Neon, shape = CircleShape,
            ) {
                if (kendali.mengikuti && kendali.searah) Icon(Icons.Filled.Explore, "Peta mengikuti arah hadap. Tekan untuk utara di atas")
                else Icon(Icons.Filled.MyLocation, if (kendali.mengikuti) "Utara di atas. Tekan untuk mengikuti arah hadap" else "Ke posisi saya")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LembarLapisan(p: com.kalawatch.nav.Pengaturan, onUbah: (Lapisan) -> Unit, onTutup: () -> Unit) {
    val ctx = LocalContext.current
    val lingkup = rememberCoroutineScope()
    var terang by remember { mutableStateOf(p.petaTerang) }
    var gedung by remember { mutableStateOf(p.gedung3d) }
    var macet by remember { mutableStateOf(p.macet) }
    var kunci by remember { mutableStateOf(p.kunciMacet) }
    var kabar by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onTutup, containerColor = Latar) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).imePadding()) {
            Text("Tampilan peta", color = Teks, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Spacer(Modifier.height(12.dp))
            Pilihan(listOf(false to "Malam", true to "Siang"), terang) { terang = it; p.petaTerang = it; onUbah(p.lapisan()) }
            Spacer(Modifier.height(8.dp))
            Saklar("Gedung 3D", "Bentuk tapak asli dari OpenStreetMap", gedung) { gedung = it; p.gedung3d = it; onUbah(p.lapisan()) }
            Saklar("Kemacetan", "Hijau lancar, merah macet. Selama navigasi, jam bergetar kalau ada macet di rutemu. Data langsung dari TomTom", macet) { macet = it; p.macet = it; onUbah(p.lapisan()) }
            if (macet) {
                Text("Perlu kunci TomTom gratis atas namamu sendiri. Daftar, salin API key-nya, lalu tempel di sini.", color = TeksRedup, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(kunci, { kunci = it.trim(); kabar = null }, Modifier.fillMaxWidth(), label = { Text("API key TomTom") }, singleLine = true)
                kabar?.let { Text(it, Modifier.padding(top = 6.dp), color = Neon, fontSize = 13.sp) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://developer.tomtom.com/user/register"))) } }, Modifier.weight(1f)) { Text("Daftar", color = Teks) }
                    Button(onClick = {
                        kabar = "Memeriksa kunci…"
                        lingkup.launch {
                            val kode = com.kalawatch.data.RoutingClient.periksaUbin(ubinMacet(kunci, false).replace("{z}/{x}/{y}", "12/3170/2007"))
                            kabar = when (kode) {
                                200 -> { p.kunciMacet = kunci; onUbah(p.lapisan()); "Kunci diterima. Warna kemacetan sudah aktif." }
                                401, 403 -> "TomTom menolak kunci ini. Periksa lagi salinannya."
                                null -> "Tidak bisa menghubungi TomTom. Periksa internetmu."
                                else -> "TomTom menjawab $kode. Coba lagi nanti."
                            }
                        }
                    }, Modifier.weight(1f), enabled = kunci.length > 10, colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Latar)) { Text("Pakai kunci") }
                }
            }
        }
    }
}

@Composable
private fun KotakCari(vm: MainViewModel, onFokus: (Boolean) -> Unit, onPengaturan: () -> Unit) {
    val fokus = LocalFocusManager.current
    val bentuk = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = vm.kataCari,
            onValueChange = vm::ubahKata,
            modifier = Modifier.weight(1f).onFocusChanged { onFokus(it.isFocused) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { fokus.clearFocus(); vm.cariLengkap() }),
            placeholder = { Text("Cari atau tempel link", color = TeksRedup, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = {
                if (vm.mencari) CircularProgressIndicator(Modifier.size(20.dp), color = Neon, strokeWidth = 2.dp)
                else Icon(Icons.Filled.Search, null, tint = Neon)
            },
            trailingIcon = {
                if (vm.kataCari.isNotEmpty()) IconButton(onClick = vm::batal) { Icon(Icons.Filled.Close, "Hapus", tint = TeksRedup) }
            },
            singleLine = true,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Panel, unfocusedContainerColor = Panel,
                focusedIndicatorColor = Panel, unfocusedIndicatorColor = Panel,
                focusedTextColor = Teks, unfocusedTextColor = Teks, cursorColor = Neon,
            ),
        )
        IconButton(onClick = onPengaturan) { Icon(Icons.Filled.Settings, "Pengaturan", tint = TeksRedup) }
    }
}

@Composable
private fun TombolCepat(vm: MainViewModel) {
    val fokus = LocalFocusManager.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Keping("Pilih di peta", Icons.Filled.Place) { fokus.clearFocus(); vm.batal(); vm.memilihTitik = true } }
        vm.rumah?.let { t -> item { Keping("Rumah", Icons.Filled.Home) { vm.pilih(t) } } }
        vm.kerja?.let { t -> item { Keping("Kampus/kerja", Icons.Filled.Work) { vm.pilih(t) } } }
        items(Kelompok.entries) { k -> Keping(k.label, null) { vm.cariKelompok(k) } }
    }
}

@Composable
private fun Keping(label: String, ikon: ImageVector?, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 44.dp).clip(CircleShape).background(Panel).border(1.dp, PanelTerang, CircleShape).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ikon != null) { Icon(ikon, null, Modifier.size(18.dp), tint = Neon); Spacer(Modifier.width(8.dp)) }
        Text(label, color = Teks, fontSize = 14.sp)
    }
}

@Composable
private fun BarisTempat(t: Tempat, dekat: com.kalawatch.geo.LatLon?, ikon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(ikon, null, tint = Magenta)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.nama, color = Teks, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ket = listOf(t.jenis, t.alamat).filter { it.isNotBlank() && it != t.nama }.joinToString(", ")
            if (ket.isNotEmpty()) Text(ket, color = TeksRedup, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (dekat != null) Text(formatJarak(jarak(t.lokasi, dekat)), Modifier.padding(start = 10.dp), color = Neon, fontSize = 13.sp)
    }
    HorizontalDivider(color = PanelTerang)
}

@Composable
private fun DaftarHasil(vm: MainViewModel, lokasiLama: Boolean) {
    val fokus = LocalFocusManager.current
    val bentuk = RoundedCornerShape(20.dp)
    val dekat = vm.dekat
    LazyColumn(Modifier.fillMaxWidth().imePadding().heightIn(max = 460.dp).clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk)) {
        if (lokasiLama) item {
            Text(
                if (dekat == null) "Lokasimu belum diketahui, jadi hasil belum diurutkan dari yang terdekat." else "GPS belum siap. Jarak dihitung dari lokasi terakhirmu.",
                Modifier.padding(14.dp), color = TeksRedup, fontSize = 13.sp,
            )
        }
        vm.kabarCari?.let { k -> item { Text(k, Modifier.padding(14.dp), color = Teks, fontSize = 14.sp) } }
        items(vm.hasilCari) { t -> BarisTempat(t, dekat, Icons.Filled.Place) { fokus.clearFocus(); vm.pilih(t) } }
        if (vm.bisaLengkap && !vm.mencari) item {
            TextButton(onClick = { fokus.clearFocus(); vm.cariLengkap() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cari lebih lengkap") }
        }
        if (vm.kelompok == null && !vm.mencari) item {
            val ctx = LocalContext.current
            TextButton(onClick = { fokus.clearFocus(); bukaGoogleMaps(ctx, vm.kataCari) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cari di Google Maps, lalu Bagikan ke Kala", color = TeksRedup) }
        }
    }
}

/** Data Google tidak boleh dipakai di peta lain, jadi pencariannya dibuka di aplikasinya sendiri; hasilnya dibagikan balik ke Kala. */
private fun bukaGoogleMaps(ctx: android.content.Context, kata: String) {
    val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + android.net.Uri.encode(kata)))
    runCatching { ctx.startActivity(Intent(i).setPackage("com.google.android.apps.maps")) }
        .onFailure { Toast.makeText(ctx, "Google Maps tidak terpasang", Toast.LENGTH_SHORT).show() }
}

@Composable
private fun PanelPilihTitik(modifier: Modifier, pakai: () -> Unit, batal: () -> Unit) {
    val bentuk = RoundedCornerShape(26.dp)
    Column(modifier.fillMaxWidth().clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk).padding(16.dp)) {
        Text("Geser peta sampai pin tepat di tujuan", color = Teks, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text("Bisa juga ketuk nama tempatnya.", color = TeksRedup, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = batal, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Batal", color = Teks) }
            Button(
                onClick = pakai, modifier = Modifier.weight(2f).height(52.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Latar),
            ) { Text("Pakai titik ini", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun DaftarRiwayat(vm: MainViewModel) {
    val fokus = LocalFocusManager.current
    val bentuk = RoundedCornerShape(20.dp)
    LazyColumn(Modifier.fillMaxWidth().imePadding().heightIn(max = 380.dp).clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk)) {
        items(vm.riwayat) { t -> BarisTempat(t, vm.dekat, Icons.Filled.History) { fokus.clearFocus(); vm.pilih(t) } }
        item { TextButton(onClick = vm::hapusRiwayat, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Hapus riwayat", color = TeksRedup) } }
    }
}

@Composable
private fun PanelRute(vm: MainViewModel) {
    val bentuk = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth().clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk).padding(16.dp),
    ) {
        Pilihan(Moda.entries.map { it to it.label }, vm.moda) { vm.ubahModa(it) }
        Spacer(Modifier.height(10.dp))
        val t = vm.tujuan
        val r = vm.pratinjau
        when {
            t == null && !vm.memuatRute -> {
                Text("Cari tempat, tempel link Google Maps, atau tekan lama di peta.", color = TeksRedup, fontSize = 14.sp)
            }
            vm.memuatRute -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Neon, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(if (t == null) "Membuka lokasi…" else "Menghitung rute…", color = Teks)
            }
            t != null -> {
                Text(t.nama, color = Teks, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r != null) {
                    val kabar by NavRepository.macet.collectAsState()
                    val m = kabar?.takeIf { it.rute === r }
                    val tunda = m?.tunda(0.0) ?: 0.0
                    val tiba = java.text.SimpleDateFormat("HH.mm", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() + ((r.durasi + tunda) * 1000).toLong()))
                    Text("${formatDurasi(r.durasi + tunda)}, ${formatJarak(r.jarak)}", color = Limau, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(
                        "Tiba sekitar $tiba, " + when {
                            m == null -> "tanpa hitungan macet"
                            tunda >= 30 -> "termasuk macet ${formatDurasi(tunda)}"
                            else -> "lalu lintas lancar"
                        }, color = TeksRedup, fontSize = 13.sp,
                    )
                    m?.ruas?.filter { it.penting }?.maxByOrNull { if (it.jenis == com.kalawatch.data.JenisMacet.DITUTUP) Int.MAX_VALUE else it.tunda }?.let {
                        Spacer(Modifier.height(8.dp)); BilahMacet(it, 0.0)
                    }
                } else {
                    Text("Rute belum tersedia", color = TeksRedup)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = vm::mulai,
                    enabled = r != null,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Latar),
                ) {
                    Icon(Icons.Filled.Navigation, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Mulai navigasi", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = vm::simpanRumah) { Icon(Icons.Filled.Home, null, Modifier.size(18.dp)); Text("  Jadikan rumah") }
                    TextButton(onClick = vm::simpanKerja) { Icon(Icons.Filled.Work, null, Modifier.size(18.dp)); Text("  Kampus/kerja") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LembarPengaturan(vm: MainViewModel, onTutup: () -> Unit) {
    val context = LocalContext.current
    val p = vm.pengaturan
    var kirim by remember { mutableStateOf(p.kirimKeJam) }
    var peta by remember { mutableStateOf(p.petaWatchface) }
    var dekat by remember { mutableStateOf(p.hanyaDekat) }
    var teks by remember { mutableStateOf(p.teksSaja) }
    var apung by remember { mutableStateOf(p.petaMengambang) }

    ModalBottomSheet(onDismissRequest = onTutup, containerColor = Latar) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(
                "Pengaturan navigasi", fontWeight = FontWeight.Black, fontSize = 22.sp,
                style = androidx.compose.ui.text.TextStyle(brush = Brush.linearGradient(listOf(Neon, Magenta))),
            )
            Text(
                "Petunjuk belokan dikirim langsung ke jam lewat Bluetooth.",
                color = TeksRedup, fontSize = 13.sp,
            )
            Spacer(Modifier.height(14.dp))
            Saklar("Kirim petunjuk ke jam", "Jam bergetar menjelang belokan", kirim) { kirim = it; p.kirimKeJam = it }
            Saklar("Peta 3D di layar jam", "Tampilan jam jadi peta saat layar peta ini terbuka dan selama navigasi. Saat navigasi getar cukup sekali sebelum belok, supaya peta tidak tertutup", peta) { peta = it; p.petaWatchface = it }
            Saklar("Peta mengambang", "Tekan tombol beranda saat navigasi atau merekam, petanya mengecil dan tetap terlihat di atas aplikasi lain", apung) { apung = it; p.petaMengambang = it }
            Saklar("Hanya saat belokan dekat", "Jam bergetar sekali, tepat sebelum belok", dekat) { dekat = it; p.hanyaDekat = it }
            Saklar("Tanpa emoji", "Pakai kalau panah tampil sebagai kotak di jam", teks) { teks = it; p.teksSaja = it }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = vm::tesJam, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Filled.Watch, null)
                Spacer(Modifier.width(8.dp))
                Text("Tes kirim ke jam")
            }
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            ) { Text("Setelan notifikasi Kala Watch") }
            Spacer(Modifier.height(10.dp))
            Text(
                "Peta © OpenStreetMap contributors · OpenFreeMap · pencarian Photon dan Nominatim · rute OSRM (FOSSGIS). Data tempat Medan © Overture Maps Foundation (Meta, Foursquare, Microsoft, dan lainnya).",
                color = TeksRedup, fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun Saklar(judul: String, ket: String, nilai: Boolean, onUbah: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(judul, color = Teks, fontWeight = FontWeight.SemiBold)
            Text(ket, color = TeksRedup, fontSize = 12.sp)
        }
        Switch(checked = nilai, onCheckedChange = onUbah)
    }
}

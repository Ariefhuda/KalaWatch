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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    val kendali = remember { KendaliPeta() }
    var bukaPengaturan by remember { mutableStateOf(false) }
    val navigasi = sesi != null

    // Pesan singkat dari ViewModel.
    LaunchedEffect(vm.pesan) {
        vm.pesan?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.pesan = null }
    }
    // Lokasi baru datang setelah tujuan dipilih: hitung rute yang tertunda.
    LaunchedEffect(posisi != null) { vm.ulangiRuteKalauPerlu() }
    // Rute baru: tampilkan seluruhnya. Mulai navigasi: kembali mengikuti posisi.
    LaunchedEffect(vm.pratinjau, kendali.map) {
        if (!navigasi) vm.pratinjau?.let { kendali.lihatRute(it, (260 * kepadatan).toInt() + 120) }
    }
    LaunchedEffect(navigasi) { if (navigasi) kendali.ikuti() }

    val arah = when {
        navigasi && kemajuan != null -> posisi?.arah ?: kemajuan!!.arahRute.toFloat()
        else -> posisi?.arah ?: 0f
    }

    Box(Modifier.fillMaxSize().background(Latar)) {
        NeonMap(
            kendali = kendali,
            posisi = if (navigasi) kemajuan?.titikDiRute ?: posisi?.titik else posisi?.titik,
            arah = arah,
            rute = sesi?.rute ?: vm.pratinjau,
            tujuan = sesi?.tujuan ?: vm.tujuan?.lokasi,
            manuver = kemajuan?.manuver?.lokasi?.takeIf { navigasi },
            navigasi = navigasi,
            modifier = Modifier.fillMaxSize(),
            onTekanLama = { if (!navigasi) vm.pilihTitik(it) },
        )

        if (navigasi) {
            PanelPetunjuk(
                kemajuan, menghitungUlang,
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp),
            )
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (!kendali.mengikuti) TombolPusat { kendali.ikuti() }
                Spacer(Modifier.height(10.dp))
                BilahPerjalanan(kemajuan, sesi?.namaTujuan.orEmpty(), vm::tesJam, vm::stop)
            }
        } else {
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp)) {
                KotakCari(vm, onPengaturan = { bukaPengaturan = true })
                if (vm.hasilCari.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    DaftarHasil(vm)
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                TombolPusat { kendali.ikuti() }
                Spacer(Modifier.height(10.dp))
                PanelRute(vm)
            }
        }
    }

    if (bukaPengaturan) LembarPengaturan(vm) { bukaPengaturan = false }
}

@Composable
private fun TombolPusat(onClick: () -> Unit) {
    SmallFloatingActionButton(onClick = onClick, containerColor = Panel, contentColor = Neon, shape = CircleShape) {
        Icon(Icons.Filled.MyLocation, "Ke posisi saya")
    }
}

@Composable
private fun KotakCari(vm: MainViewModel, onPengaturan: () -> Unit) {
    val bentuk = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = vm.kataCari,
            onValueChange = vm::ubahKata,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Mau ke mana?", color = TeksRedup) },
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
private fun DaftarHasil(vm: MainViewModel) {
    val fokus = LocalFocusManager.current
    val bentuk = RoundedCornerShape(20.dp)
    LazyColumn(Modifier.fillMaxWidth().height(300.dp).clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk)) {
        items(vm.hasilCari) { t ->
            Row(
                Modifier.fillMaxWidth().clickable { fokus.clearFocus(); vm.pilih(t) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Place, null, tint = Magenta)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(t.nama, color = Teks, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.alamat, color = TeksRedup, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = PanelTerang)
        }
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
            t == null -> {
                Text("Cari tempat di atas, atau tekan lama di peta untuk memilih tujuan.", color = TeksRedup, fontSize = 14.sp)
            }
            vm.memuatRute -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Neon, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Menghitung rute…", color = Teks)
            }
            else -> {
                Text(t.nama, color = Teks, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r != null) {
                    Text("${formatDurasi(r.durasi)}, ${formatJarak(r.jarak)}", color = Limau, fontWeight = FontWeight.Bold, fontSize = 20.sp)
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

    ModalBottomSheet(onDismissRequest = onTutup, containerColor = Latar) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(
                "Pengaturan jam", fontWeight = FontWeight.Black, fontSize = 22.sp,
                style = androidx.compose.ui.text.TextStyle(brush = Brush.linearGradient(listOf(Neon, Magenta))),
            )
            Text(
                "Petunjuk belokan dikirim langsung ke jam lewat Bluetooth.",
                color = TeksRedup, fontSize = 13.sp,
            )
            Spacer(Modifier.height(14.dp))
            Saklar("Kirim petunjuk ke jam", "Jam bergetar menjelang belokan", kirim) { kirim = it; p.kirimKeJam = it }
            Saklar("Peta 3D di layar jam", "Watchface berganti jadi peta, lalu dikembalikan", peta) { peta = it; p.petaWatchface = it }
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
                "Peta © OpenStreetMap contributors · OpenFreeMap · rute OSRM (FOSSGIS).",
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

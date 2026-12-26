package com.kalawatch.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import com.kalawatch.BuildConfig
import com.kalawatch.link.Alarm
import com.kalawatch.link.AlarmJam
import com.kalawatch.link.Jam
import com.kalawatch.link.LayananJam
import com.kalawatch.link.Sesi
import com.kalawatch.link.Setelan
import com.kalawatch.link.Tahap
import com.kalawatch.link.WatchfaceNav
import com.kalawatch.nav.Pengaturan
import com.kalawatch.sehat.Pemantauan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class HalamanJam { UTAMA, WATCHFACE, ALARM, NOTIFIKASI, KESEHATAN, SAMBUNGAN, CATATAN, TENTANG }

@Composable
fun LayarJam(mintaIzinBluetooth: () -> Unit) {
    var hal by rememberSaveable { mutableStateOf(HalamanJam.UTAMA) }
    val utama = { hal = HalamanJam.UTAMA }
    AnimatedContent(hal, transitionSpec = {
        val arah = if (targetState == HalamanJam.UTAMA) -1 else 1
        (slideInHorizontally(tween(220)) { arah * it / 8 } + fadeIn(tween(220))) togetherWith fadeOut(tween(120))
    }, label = "jam") { h ->
        when (h) {
            HalamanJam.UTAMA -> Utama(mintaIzinBluetooth) { hal = it }
            HalamanJam.WATCHFACE -> HalWatchface(utama)
            HalamanJam.ALARM -> HalAlarm(utama)
            HalamanJam.NOTIFIKASI -> HalNotifikasi(utama)
            HalamanJam.KESEHATAN -> HalKesehatan(utama)
            HalamanJam.SAMBUNGAN -> HalSambungan(mintaIzinBluetooth, utama)
            HalamanJam.CATATAN -> HalCatatan(utama)
            HalamanJam.TENTANG -> HalTentang(utama)
        }
    }
}

@Composable
private fun Halaman(judul: String, kembali: () -> Unit, aksi: @Composable () -> Unit = {}, isi: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        KepalaKembali(judul, kembali, aksi)
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = isi)
    }
}

@Composable
private fun PerluJam(): Boolean {
    val k by Jam.keadaan.collectAsState()
    if (k.tahap != Tahap.SIAP) Kosong("Sambungkan jam dulu untuk mengubah bagian ini.")
    return k.tahap == Tahap.SIAP
}

@Composable
private fun Utama(mintaIzinBluetooth: () -> Unit, ke: (HalamanJam) -> Unit) {
    val ctx = LocalContext.current
    val set = remember { Setelan(ctx) }
    val k by Jam.keadaan.collectAsState()
    val wf by Jam.watchface.collectAsState()
    val alarm by Alarm.daftar.collectAsState()
    val pantau by Pemantauan.isi.collectAsState()
    var bergetar by remember { mutableStateOf(false) }
    LaunchedEffect(bergetar) { if (bergetar) { kotlinx.coroutines.delay(15_000); Jam.getarkan(false); bergetar = false } }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        val siap = k.tahap == Tahap.SIAP
        Kepala("Jam", if (siap) k.baterai?.let { "Baterai $it%" + if (k.mengisi) ", mengisi" else "" } ?: "" else "", Redup)
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column {
                Text(set.namaJam.ifBlank { "Belum ada jam" }.substringBeforeLast(" ").ifBlank { set.namaJam }, fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, color = Siang)
                Text(k.pesan, fontSize = 15.sp, color = when (k.tahap) { Tahap.SIAP -> Tenang; Tahap.GAGAL -> Detak; Tahap.MATI -> Redup; else -> Emas })
            }
            when {
                !set.lengkap -> Tombol("Hubungkan jam") { ke(HalamanJam.SAMBUNGAN) }
                siap -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TombolGaris(if (bergetar) "Hentikan getar" else "Cari jam", Modifier.weight(1f), if (bergetar) Emas else Siang) { bergetar = !bergetar; Jam.getarkan(bergetar) }
                    TombolGaris("Samakan waktu", Modifier.weight(1f)) { Jam.sinkronWaktu(); android.widget.Toast.makeText(ctx, "Waktu jam disamakan dengan HP", android.widget.Toast.LENGTH_SHORT).show() }
                }
                k.tahap == Tahap.MATI || k.tahap == Tahap.GAGAL -> Tombol("Sambungkan") { mintaIzinBluetooth(); LayananJam.mulai(ctx) }
                else -> TombolGaris("Batalkan") { LayananJam.stop(ctx) }
            }
            Column {
                BarisMenu(Icons.Filled.Palette, "Tampilan jam", wf.firstOrNull { it.aktif }?.nama?.ifBlank { null } ?: "Watchface dan peta 3D") { ke(HalamanJam.WATCHFACE) }
                BarisMenu(Icons.Filled.Alarm, "Alarm", alarm?.let { a -> val n = a.count { it.nyala }; if (n == 0) "Tidak ada yang aktif" else "$n aktif" }) { ke(HalamanJam.ALARM) }
                BarisMenu(Icons.Filled.Notifications, "Notifikasi", if (set.teruskanNotif) "Diteruskan ke jam" else "Mati") { ke(HalamanJam.NOTIFIKASI) }
                BarisMenu(Icons.Filled.Favorite, "Pemantauan kesehatan", pantau.jedaDetak?.let { "Detak: " + namaJeda(it).lowercase() }) { ke(HalamanJam.KESEHATAN) }
                BarisMenu(Icons.Filled.Bluetooth, "Sambungan", listOfNotNull(k.jalur, k.firmware?.let { "firmware $it" }).joinToString(", ").ifBlank { "Pilih jam dan kunci" }) { ke(HalamanJam.SAMBUNGAN) }
                BarisMenu(Icons.AutoMirrored.Filled.Article, "Catatan teknis", "Untuk melaporkan masalah") { ke(HalamanJam.CATATAN) }
                BarisMenu(Icons.Filled.Info, "Tentang", "Versi ${BuildConfig.VERSION_NAME}") { ke(HalamanJam.TENTANG) }
            }
        }
    }
}

@Composable
private fun HalWatchface(kembali: () -> Unit) {
    val ctx = LocalContext.current
    val daftar by Jam.watchface.collectAsState()
    val p = remember { Pengaturan(ctx) }
    var peta by remember { mutableStateOf(p.petaWatchface) }
    var info by remember { mutableStateOf<String?>(null) }
    var hapus by remember { mutableStateOf<com.kalawatch.link.WfInfo?>(null) }
    val pilih = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val data = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        info = if (data == null) "File tidak bisa dibaca." else
            Jam.pasangWatchface(data) { ok -> info = if (ok) "Watchface terpasang." else "Jam menolak file ini. Bisa jadi penyimpanan jam penuh; hapus salah satu lalu coba lagi." } ?: "Mengirim watchface ke jam…"
    }
    Halaman("Tampilan jam", kembali) {
        BarisSakelar("Peta 3D di jam", peta, "Saat layar Arah terbuka, navigasi, atau rekam olahraga, tampilan jam menjadi peta, lalu dikembalikan.") { peta = it; p.petaWatchface = it }
        if (!PerluJam()) return@Halaman
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TombolGaris("Coba peta", Modifier.weight(1f)) { (ctx as? MainActivity)?.tesWatchfacePeta(); info = "Simulasi jalan satu menit. Lihat jammu; peta pertama muncul dalam beberapa detik. Biarkan layar ini terbuka." }
            TombolGaris("Kembalikan", Modifier.weight(1f)) { WatchfaceNav.selesai(); info = "Mengembalikan tampilan sebelumnya." }
        }
        info?.let { Text(it, fontSize = 14.sp, color = Emas, lineHeight = 20.sp) }
        JudulBagian("Terpasang di jam", Modifier.padding(top = 8.dp))
        Column {
            daftar.forEach { w ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, enabled = !w.aktif) { Jam.pakaiWatchface(w.id) }, verticalAlignment = Alignment.CenterVertically) {
                    Text(w.nama.ifBlank { w.id }, Modifier.weight(1f), fontSize = 16.sp, color = Siang)
                    if (w.aktif) Text("Dipakai", fontSize = 14.sp, color = Emas)
                    else if (w.bisaDihapus) TextButton({ hapus = w }) { Text("Hapus", color = Redup) }
                }
                HorizontalDivider(color = Garis)
            }
        }
        TombolGaris("Pasang dari file .face") { pilih.launch(arrayOf("*/*")) }
    }
    hapus?.let { w ->
        AlertDialog({ hapus = null }, containerColor = PanelTerang, title = { Text("Hapus ${w.nama.ifBlank { w.id }}?", color = Siang) },
            text = { Text("Tampilan ini dihapus dari jam. Untuk memakainya lagi, kamu perlu file aslinya.", color = Redup) },
            confirmButton = { TextButton({ Jam.hapusWatchface(w.id); hapus = null }) { Text("Hapus", color = Detak) } },
            dismissButton = { TextButton({ hapus = null }) { Text("Batal", color = Siang) } })
    }
}

private val NAMA_HARI = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
private fun namaUlang(h: Int) = when (h) {
    0 -> "Sekali"; 127 -> "Setiap hari"; 31 -> "Hari kerja"; 96 -> "Akhir pekan"
    else -> NAMA_HARI.filterIndexed { i, _ -> h and (1 shl i) != 0 }.joinToString(", ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HalAlarm(kembali: () -> Unit) {
    val daftar by Alarm.daftar.collectAsState()
    val maks by Alarm.maks.collectAsState()
    val diHp by Alarm.diHp.collectAsState()
    var ubah by remember { mutableStateOf<AlarmJam?>(null) }
    LaunchedEffect(Unit) { Alarm.muat() }
    val x = ubah
    if (x != null) {
        val waktu = rememberTimePickerState(x.jam, x.menit, true)
        var hari by remember { mutableIntStateOf(x.hari) }
        var cerdas by remember { mutableStateOf(x.cerdas) }
        Halaman(if (x.id == 0) "Alarm baru" else "Ubah alarm", { ubah = null }) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(waktu, colors = androidx.compose.material3.TimePickerDefaults.colors(
                    clockDialColor = Permukaan, selectorColor = Emas, clockDialSelectedContentColor = Malam, clockDialUnselectedContentColor = Siang,
                    timeSelectorSelectedContainerColor = Emas, timeSelectorSelectedContentColor = Malam, timeSelectorUnselectedContainerColor = PanelTerang, timeSelectorUnselectedContentColor = Siang))
            }
            JudulBagian("Ulangi")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NAMA_HARI.forEachIndexed { i, n ->
                    val on = hari and (1 shl i) != 0
                    TextButton({ hari = hari xor (1 shl i) }, Modifier.weight(1f).border(1.dp, if (on) Emas else Garis, RoundedCornerShape(14.dp)), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text(n, fontSize = 13.sp, color = if (on) Emas else Redup)
                    }
                }
            }
            Text(namaUlang(hari), fontSize = 13.sp, color = Redup)
            if (!diHp) BarisSakelar("Alarm pintar", cerdas, "Membangunkan sedikit lebih awal saat tidurmu sedang ringan.") { cerdas = it }
            Tombol(if (diHp) "Simpan alarm" else "Simpan ke jam") { Alarm.simpan(x.copy(jam = waktu.hour, menit = waktu.minute, hari = hari, cerdas = cerdas, nyala = true)); ubah = null }
            if (x.id != 0) TombolGaris("Hapus alarm", warna = Detak) { Alarm.hapus(x.id); ubah = null }
        }
        return
    }
    Halaman("Alarm", kembali) {
        if (!diHp && !PerluJam()) return@Halaman
        val d = daftar
        if (d == null) { Kosong("Membaca alarm dari jam…"); return@Halaman }
        if (d.isEmpty()) Kosong(if (diHp) "Belum ada alarm." else "Belum ada alarm di jam.")
        if (diHp) Text("Jam ini tidak menerima alarm dari HP, jadi alarm disimpan di HP dan menggetarkan jam selama satu menit. Kalau jam terputus, HP yang berbunyi. HP harus tetap menyala. Untuk bangun pagi yang penting, pasang juga alarm langsung di jamnya.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
        Column {
            d.forEach { a ->
                Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).clickable(role = Role.Button) { ubah = a }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("%02d.%02d".format(a.jam, a.menit), fontFamily = Judul, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = if (a.nyala) Siang else Redup)
                        Text(namaUlang(a.hari) + if (a.cerdas) ", pintar" else "", fontSize = 13.sp, color = Redup)
                    }
                    Switch(a.nyala, { Alarm.simpan(a.copy(nyala = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = Emas, checkedThumbColor = Malam))
                }
                HorizontalDivider(color = Garis)
            }
        }
        if (d.size < maks) Tombol("Tambah alarm") { ubah = AlarmJam(0, 6, 0, true, 0) } else Text("Sudah penuh, maksimal $maks alarm.", fontSize = 13.sp, color = Redup)
    }
}

private class AppInfo(val paket: String, val nama: String, val ikon: androidx.compose.ui.graphics.ImageBitmap)

@Composable
private fun HalNotifikasi(kembali: () -> Unit) {
    val ctx = LocalContext.current
    val set = remember { Setelan(ctx) }
    val siklus = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val keadaan by siklus.currentStateFlow.collectAsState()
    val izin = remember(keadaan) { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) }
    var terus by remember { mutableStateOf(set.teruskanNotif) }
    var maps by remember { mutableStateOf(set.teruskanGoogleMaps) }
    var bisu by remember { mutableStateOf(set.dibisukan) }
    val app by produceState<List<AppInfo>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .distinctBy { it.activityInfo.packageName }.filter { it.activityInfo.packageName != ctx.packageName }
                .map { AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm).toBitmap(72, 72).asImageBitmap()) }.sortedBy { it.nama.lowercase() }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        KepalaKembali("Notifikasi", kembali)
        LazyColumn(Modifier.padding(horizontal = 24.dp)) {
            item {
                if (!izin) {
                    Text("Kala Watch belum diizinkan membaca notifikasi. Izin ini juga dipakai untuk kontrol musik dari jam.", fontSize = 14.sp, color = Redup, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 12.dp))
                    Tombol("Beri izin") { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                }
                BarisSakelar("Teruskan ke jam", terus, aktif = izin) { terus = it; set.teruskanNotif = it }
                BarisSakelar("Petunjuk Google Maps", maps, "Belokan dari navigasi Google Maps muncul di jam.", izin && terus) { maps = it; set.teruskanGoogleMaps = it }
                TombolGaris("Kirim notifikasi tes") { Jam.notifikasi(ctx.packageName, "Kala Watch", "Halo dari Kala Watch", "Notifikasi dari HP sudah sampai ke jam.") }
                JudulBagian("Aplikasi", Modifier.padding(top = 24.dp, bottom = 4.dp))
                if (app == null) Kosong("Memuat daftar aplikasi…")
            }
            items(app.orEmpty(), key = { it.paket }) { a ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    androidx.compose.foundation.Image(a.ikon, null, Modifier.size(32.dp))
                    BarisSakelar(a.nama, a.paket !in bisu, aktif = izin && terus) { on -> bisu = if (on) bisu - a.paket else bisu + a.paket; set.dibisukan = bisu }
                }
            }
        }
    }
}

private fun namaJeda(n: Int) = when (n) { -1 -> "Mati"; 0 -> "Pintar"; else -> "Tiap $n menit" }

@Composable
private fun HalKesehatan(kembali: () -> Unit) {
    val ctx = LocalContext.current
    val set = remember { Setelan(ctx) }
    val p by Pemantauan.isi.collectAsState()
    var target by remember { mutableIntStateOf(set.targetLangkah) }
    LaunchedEffect(Unit) { Pemantauan.muat() }
    Halaman("Pemantauan kesehatan", kembali) {
        JudulBagian("Target langkah harian")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TombolGaris("Kurangi", Modifier.weight(1f), aktif = target > 1000) { target -= 1000; set.targetLangkah = target }
            Text(ribuan(target), fontFamily = Judul, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Siang)
            TombolGaris("Tambah", Modifier.weight(1f), aktif = target < 50000) { target += 1000; set.targetLangkah = target }
        }
        Text("Dipakai di aplikasi ini. Target di jam diatur dari jamnya.", fontSize = 13.sp, color = Redup)
        if (!PerluJam()) return@Halaman
        JudulBagian("Detak jantung", Modifier.padding(top = 12.dp))
        Pilihan(listOf(-1 to "Mati", 30 to "30 mnt", 10 to "10 mnt", 1 to "1 mnt"), p.jedaDetak, bisa = p.jedaDetak != null) { Pemantauan.aturDetak(it) }
        Text("Makin sering diukur, makin cepat baterai jam habis.", fontSize = 13.sp, color = Redup)
        if (p.spo2Bisa == false) Text("Oksigen darah tidak bisa diukur otomatis di jam ini. Ukur langsung dari jamnya, hasilnya ikut tersinkron.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
        else BarisSakelar("Oksigen darah sepanjang hari", p.spo2 == 2, "Diukur otomatis saat kamu diam.", p.spo2 != null) { Pemantauan.aturSpo2(if (it) 2 else 0) }
        BarisSakelar("Stres sepanjang hari", p.stres == true, "Dihitung dari variasi detak jantung.", p.stres != null) { Pemantauan.aturStres(it) }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun HalSambungan(mintaIzinBluetooth: () -> Unit, kembali: () -> Unit) {
    val ctx = LocalContext.current
    val set = remember { Setelan(ctx) }
    val k by Jam.keadaan.collectAsState()
    var alamat by remember { mutableStateOf(set.alamat) }
    var namaJam by remember { mutableStateOf(set.namaJam) }
    var kunci by remember { mutableStateOf(set.kunci) }
    var lihat by remember { mutableStateOf(set.kunci.isBlank()) }
    var mode by remember { mutableIntStateOf(set.mode) }
    var info by remember { mutableStateOf<String?>(null) }
    var daftar by remember { mutableStateOf(Jam.perangkatTerpasang()) }
    val pilihLog = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val isi = runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
        val ketemu = isi?.let { Sesi.cariKunciDiLog(it) }
        if (ketemu != null) { kunci = ketemu; info = "Kunci ditemukan di file log." } else info = "Tidak ada kunci di file itu."
    }
    Halaman("Sambungan", kembali) {
        if (k.tahap != Tahap.MATI && k.tahap != Tahap.GAGAL) TombolGaris("Putuskan jam") { LayananJam.stop(ctx) }
        Text(
            "1. Paksa berhenti Mi Fitness (Setelan HP, Aplikasi, Mi Fitness, Paksa berhenti), supaya jam tidak direbut. " +
                "Jangan putuskan jam dari Mi Fitness, kuncinya bisa berubah.\n" +
                "2. Pilih jam dari daftar perangkat yang sudah dipasangkan.\n" +
                "3. Isi kunci jam (32 huruf/angka), atau ambil dari file log Mi Fitness.",
            fontSize = 14.sp, color = Redup, lineHeight = 20.sp,
        )

        if (daftar.isEmpty()) {
            TombolGaris("Muat daftar jam") { mintaIzinBluetooth(); daftar = Jam.perangkatTerpasang() }
        }
        daftar.forEach { d ->
            val nama = runCatching { d.name }.getOrNull() ?: d.address
            val dipilih = d.address == alamat
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .border(1.dp, if (dipilih) Emas else Garis, RoundedCornerShape(16.dp))
                    .clickable(role = Role.RadioButton) { alamat = d.address; namaJam = nama }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(nama, Modifier.weight(1f), fontSize = 15.sp, color = if (dipilih) Emas else Siang)
                Text(d.address, fontSize = 12.sp, color = Redup)
            }
        }

        OutlinedTextField(
            value = kunci, onValueChange = { kunci = it.trim() },
            label = { Text("Kunci jam (auth key)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Siang),
            visualTransformation = if (lihat) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
            trailingIcon = { TextButton({ lihat = !lihat }) { Text(if (lihat) "Tutup" else "Lihat", color = Redup) } },
            isError = kunci.isNotBlank() && Sesi.parseKunci(kunci) == null,
            supportingText = {
                if (kunci.isNotBlank() && Sesi.parseKunci(kunci) == null) Text("Harus 32 karakter 0-9 dan a-f")
            },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Emas, unfocusedBorderColor = Garis, cursorColor = Emas, focusedLabelColor = Emas),
            modifier = Modifier.fillMaxWidth(),
        )
        TombolGaris("Ambil kunci dari file log Mi Fitness") { pilihLog.launch(arrayOf("*/*")) }

        Text("Jalur koneksi", fontSize = 14.sp, color = Redup)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Setelan.MODE_OTOMATIS to "Otomatis", Setelan.MODE_BLE to "BLE", Setelan.MODE_KLASIK to "Klasik").forEach { (m, label) ->
                FilterChip(
                    selected = mode == m, onClick = { mode = m }, label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Emas, selectedLabelColor = Malam),
                )
            }
        }

        Tombol("Simpan dan sambungkan", aktif = alamat.isNotBlank() && Sesi.parseKunci(kunci) != null) {
            set.alamat = alamat; set.namaJam = namaJam; set.kunci = kunci; set.mode = mode
            mintaIzinBluetooth()
            Jam.putuskan()
            LayananJam.mulai(ctx)
            kembali()
        }
        info?.let { Text(it, fontSize = 14.sp, color = Emas) }
    }
}

@Composable
private fun HalCatatan(kembali: () -> Unit) {
    val ctx = LocalContext.current
    val log by Jam.log.collectAsState()
    Halaman("Catatan teknis", kembali) {
        Text("Catatan ini tidak memuat kunci jam atau isi notifikasi. Bagikan kalau ada yang tidak berjalan.", fontSize = 14.sp, color = Redup, lineHeight = 20.sp)
        TombolGaris("Bagikan catatan") {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Catatan Kala Watch").putExtra(Intent.EXTRA_TEXT, log.joinToString("\n")), "Bagikan catatan"))
        }
        Text(log.takeLast(120).reversed().joinToString("\n").ifEmpty { "Belum ada catatan." }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Redup, lineHeight = 15.sp)
    }
}

@Composable
private fun HalTentang(kembali: () -> Unit) = Halaman("Tentang", kembali) {
    LogoKala(56.dp)
    Text("Kala Watch ${BuildConfig.VERSION_NAME}", fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = Siang)
    listOf(
        "Aplikasi pendamping tidak resmi untuk Redmi Watch 3. Tidak berafiliasi dengan Xiaomi.",
        "Data kesehatan, rute, dan kunci jam hanya disimpan di HP ini. Yang keluar lewat internet: kata pencarian tempat, titik awal dan tujuan rute, area peta yang dilihat, dan lokasi yang dibulatkan untuk cuaca.",
        "Protokol jam berasal dari proyek Gadgetbridge. Kala Watch berlisensi AGPL-3.0, jadi kodenya terbuka.",
        "Peta © OpenStreetMap contributors, disajikan OpenFreeMap. Rute: OSRM oleh FOSSGIS. Pencarian: Nominatim. Cuaca: Open-Meteo.com (CC BY 4.0).",
    ).forEach { Text(it, fontSize = 15.sp, color = Redup, lineHeight = 22.sp) }
}

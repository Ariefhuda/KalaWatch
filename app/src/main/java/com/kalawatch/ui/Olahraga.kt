package com.kalawatch.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.kalawatch.data.Rute
import com.kalawatch.link.Jam
import com.kalawatch.link.Tahap
import com.kalawatch.nav.JenisOlahraga
import com.kalawatch.nav.NavRepository
import com.kalawatch.nav.Rekam
import com.kalawatch.nav.RekamService
import com.kalawatch.nav.Rekaman
import com.kalawatch.nav.belahKm
import com.kalawatch.nav.formatKm
import com.kalawatch.nav.formatPace
import com.kalawatch.nav.formatWaktu
import com.kalawatch.nav.gpx
import com.kalawatch.sehat.Gudang
import com.kalawatch.sehat.Lari
import com.kalawatch.sehat.TitikGps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.cos

/** Bisa diisi dulu oleh pintasan sebelum layarnya dibuka. */
internal val jenisDipilih = mutableStateOf(JenisOlahraga.LARI)

@Composable
fun Olahraga(dibuka: Long?, buka: (Long?) -> Unit, bolehLokasi: () -> Boolean) {
    val ctx = LocalContext.current
    val rekaman by Rekam.kini.collectAsState()
    val selesai by Rekam.baruSelesai.collectAsState()
    val versi by Gudang.versi.collectAsState()
    val daftar by produceState<List<Lari>?>(null, versi) { value = withContext(Dispatchers.IO) { Gudang.ambil(ctx).daftarLari() } }
    LaunchedEffect(selesai) { selesai?.let { buka(it); Rekam.baruSelesai.value = null } }
    val r = rekaman
    if (r != null) { LayarRekam(r); return }
    val l = daftar?.firstOrNull { it.mulai == dibuka }
    Crossfade(l, label = "olahraga") { x -> if (x != null) DetailLari(x) { buka(null) } else DaftarLari(daftar, buka, bolehLokasi) }
}

@Composable
private fun DaftarLari(daftar: List<Lari>?, buka: (Long?) -> Unit, bolehLokasi: () -> Boolean) {
    val ctx = LocalContext.current
    val jam by Jam.keadaan.collectAsState()
    var jenis by jenisDipilih
    var aturPelatih by remember { mutableStateOf(false) }
    if (aturPelatih) { AturPelatih { aturPelatih = false }; return }
    val set = remember { com.kalawatch.link.Setelan(ctx) }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Kepala("Olahraga", daftar?.let { "${it.size} tercatat" } ?: "")
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Pilihan(JenisOlahraga.entries.map { it to it.label }, jenis) { jenis = it }
                Tombol("Mulai ${jenis.label.lowercase()}") { if (bolehLokasi()) RekamService.mulai(ctx, jenis) }
                Text(
                    if (jam.tahap == Tahap.SIAP) "Jejakmu tampil sebagai peta di layar jam, diperbarui tiap beberapa detik."
                    else "Jam belum tersambung. Olahraga tetap direkam di HP, tapi tanpa peta di jam dan tanpa detak.",
                    fontSize = 13.sp, color = Redup, lineHeight = 19.sp,
                )
                BarisMenu(Icons.Filled.Sports, "Pelatih", ketPelatih(set)) { aturPelatih = true }
                JudulBagian("Riwayat", Modifier.padding(top = 12.dp))
                if (daftar?.isEmpty() == true) Kosong("Belum ada olahraga. Mulai dari sini, atau rekam di jam lalu sinkron.")
            }
        }
        items(daftar.orEmpty(), key = { it.id }) { l ->
            Column(Modifier.clickable(role = Role.Button) { buka(l.mulai) }.padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 88.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(l.jenis, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Siang)
                        Text(SimpleDateFormat("EEE d MMM, HH.mm", ID_LOKAL).format(Date(l.mulai * 1000)), fontSize = 13.sp, color = Redup)
                        Text(listOfNotNull(if (l.jarakM > 0) "${formatKm(l.jarakM)} km" else null, formatWaktu(l.durasi), if (l.detakRata > 0) "${l.detakRata} bpm" else null).joinToString("   "), fontSize = 15.sp, color = Siang, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (l.titik.size >= 2) JejakMini(l.titik, Modifier.size(64.dp))
                }
                HorizontalDivider(color = Garis)
            }
        }
    }
}

/** Bentuk rute tanpa peta, digambar dari titik GPS yang ditipiskan. */
@Composable
private fun JejakMini(titik: List<TitikGps>, modifier: Modifier) {
    val t = remember(titik) { titik.filterIndexed { i, _ -> i % (titik.size / 120 + 1) == 0 } }
    Canvas(modifier) {
        val k = cos(Math.toRadians(t[0].lat))
        val x0 = t.minOf { it.lon * k }; val x1 = t.maxOf { it.lon * k }; val y0 = t.minOf { it.lat }; val y1 = t.maxOf { it.lat }
        val s = (size.minDimension - 8.dp.toPx()) / maxOf(x1 - x0, y1 - y0, 1e-5)
        fun xy(p: TitikGps) = Offset((size.width / 2 + (p.lon * k - (x0 + x1) / 2) * s).toFloat(), (size.height / 2 - (p.lat - (y0 + y1) / 2) * s).toFloat())
        val p = Path().apply { t.forEachIndexed { i, q -> val o = xy(q); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(p, Emas, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Siang, 3.dp.toPx(), xy(t.first()))
    }
}

private fun ruteDari(l: List<com.kalawatch.geo.LatLon>, m: Double) = Rute(l, m, 0.0, emptyList())

@Composable
private fun LayarRekam(r: Rekaman) {
    val ctx = LocalContext.current
    val posisi by NavRepository.posisi.collectAsState()
    val kendali = remember { KendaliPeta() }
    var tanya by remember { mutableStateOf(false) }
    val rute = remember(r.titik.size) { if (r.titik.size >= 2) ruteDari(r.rute, r.jarakM) else null }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            NeonMap(kendali, posisi?.titik, posisi?.arah ?: 0f, rute, null, null, false, Modifier.fillMaxSize()) {}
            val a = r.akurasi
            if (a == null || a > 30f) Text("Mencari sinyal GPS. Coba di tempat terbuka.", Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp)
                .clip(RoundedCornerShape(16.dp)).background(Panel).padding(horizontal = 16.dp, vertical = 10.dp), fontSize = 14.sp, color = Siang)
        }
        Column(Modifier.fillMaxWidth().background(Malam).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AngkaBesar(formatKm(r.jarakM), "km", r.jenis.label + if (r.jeda) ", dijeda" else "")
            r.aba?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Emas).padding(horizontal = 16.dp, vertical = 10.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Malam) }
            Row {
                Angka("Waktu", formatWaktu(r.durasiMs / 1000), Modifier.weight(1f))
                Angka("Pace", formatPace(r.pace), Modifier.weight(1f), satuan = "/km")
                Angka("Detak", r.detak?.toString() ?: "–", Modifier.weight(1f), satuan = "bpm")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (r.jeda) {
                    TombolGaris("Selesai", Modifier.weight(1f)) { tanya = true }
                    Tombol("Lanjut", Modifier.weight(1f)) { RekamService.jeda(ctx) }
                } else Tombol("Jeda") { RekamService.jeda(ctx) }
            }
        }
    }
    if (tanya) AlertDialog(
        onDismissRequest = { tanya = false }, containerColor = PanelTerang,
        title = { Text("Simpan ${r.jenis.label.lowercase()} ini?", color = Siang) },
        text = { Text(if (r.titik.size < 2) "Belum ada jarak yang terekam, jadi tidak ada yang disimpan." else "${formatKm(r.jarakM)} km dalam ${formatWaktu(r.durasiMs / 1000)}", color = Redup) },
        confirmButton = { TextButton({ tanya = false; RekamService.simpan(ctx) }) { Text(if (r.titik.size < 2) "Akhiri" else "Simpan", color = Emas) } },
        dismissButton = { TextButton({ tanya = false; RekamService.buang(ctx) }) { Text("Buang", color = Detak) } },
    )
}

@Composable
private fun DetailLari(l: Lari, kembali: () -> Unit) {
    val ctx = LocalContext.current
    val lingkup = rememberCoroutineScope()
    val kendali = remember { KendaliPeta() }
    var hapus by remember { mutableStateOf(false) }
    val padat = LocalDensity.current.density
    val rute = remember(l) { ruteDari(l.rute, l.jarakM) }
    LaunchedEffect(kendali.map) { if (l.titik.size >= 2) kendali.lihatRute(rute, (28 * padat).toInt(), (28 * padat).toInt(), (28 * padat).toInt()) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        KepalaKembali(l.jenis, kembali) {
            if (l.titik.size >= 2) IconButton({ lingkup.launch { bagikanGpx(ctx, l) } }) { Icon(Icons.Filled.Share, "Bagikan GPX", tint = Siang) }
            IconButton({ hapus = true }) { Icon(Icons.Filled.Delete, "Hapus", tint = Siang) }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (l.titik.size >= 2) NeonMap(kendali, null, 0f, rute, l.rute.last(), l.rute.first(), false, Modifier.fillMaxWidth().height(300.dp)) {}
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                val kapan = SimpleDateFormat("EEEE d MMMM, HH.mm", ID_LOKAL).format(Date(l.mulai * 1000)) + if (l.sumber == "jam") ", direkam jam" else ", direkam HP"
                if (l.jarakM > 0) AngkaBesar(formatKm(l.jarakM), "km", kapan) else AngkaBesar(formatWaktu(l.durasi), "", kapan)
                val angka = buildList {
                    if (l.jarakM > 0) {
                        add(Triple("Waktu", formatWaktu(l.durasi), ""))
                        if (l.jenis == "Sepeda") add(Triple("Kecepatan", "%.1f".format(ID_LOKAL, l.jarakM / l.durasi.coerceAtLeast(1) * 3.6), "km/j"))
                        else add(Triple("Pace", formatPace(l.durasi / (l.jarakM / 1000)), "/km"))
                    }
                    if (l.detakRata > 0) { add(Triple("Detak rata-rata", "${l.detakRata}", "bpm")); add(Triple("Detak tertinggi", "${l.detakMaks}", "bpm")) }
                    if (l.kalori > 0) add(Triple("Kalori", ribuan(l.kalori), "kkal"))
                    if (l.langkah > 0) add(Triple("Langkah", ribuan(l.langkah), ""))
                }
                angka.chunked(2).forEach { b -> Row { b.forEach { Angka(it.first, it.second, Modifier.weight(1f), satuan = it.third) }; if (b.size == 1) Box(Modifier.weight(1f)) } }
                val km = remember(l) { if (l.jenis == "Sepeda") emptyList() else belahKm(l.titik) }
                if (km.isNotEmpty()) {
                    JudulBagian("Pace tiap kilometer")
                    val cepat = km.minOf { it.pace }; val lambat = km.maxOf { it.pace }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        km.forEach { b ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(if (b.meter >= 1000) "${b.ke}" else formatKm(b.meter), Modifier.size(width = 36.dp, height = 20.dp), fontSize = 14.sp, color = Redup)
                                Box(Modifier.weight(1f).height(18.dp)) {
                                    Box(Modifier.fillMaxWidth((cepat / b.pace).toFloat().coerceIn(0.05f, 1f)).fillMaxHeight().clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(if (b.pace == cepat && lambat > cepat) Emas else Color(0xFF8A7238)))
                                }
                                Text("${formatPace(b.pace)}/km", fontSize = 14.sp, color = Siang)
                            }
                        }
                    }
                }
                AnalisisDetak(l)
                if (l.titik.size >= 2) TombolGaris("Bagikan GPX (Strava, Garmin, dll.)") { lingkup.launch { bagikanGpx(ctx, l) } }
                else if (l.jarakM > 0) Text("Jam tidak mengirim jalur GPS untuk olahraga ini.", fontSize = 13.sp, color = Redup)
            }
        }
    }
    if (hapus) AlertDialog(
        onDismissRequest = { hapus = false }, containerColor = PanelTerang,
        title = { Text("Hapus olahraga ini?", color = Siang) }, text = { Text("Data ini dihapus dari HP dan tidak bisa dikembalikan.", color = Redup) },
        confirmButton = { TextButton({
            hapus = false; kembali()
            lingkup.launch(Dispatchers.IO) { Gudang.ambil(ctx).hapusLari(l.id); Gudang.berubah() }
        }) { Text("Hapus", color = Detak) } },
        dismissButton = { TextButton({ hapus = false }) { Text("Batal", color = Siang) } },
    )
}

private suspend fun bagikanGpx(ctx: Context, l: Lari) {
    val f = File(ctx.cacheDir, "gpx").apply { mkdirs() }.resolve("kala-${SimpleDateFormat("yyyyMMdd-HHmm", ID_LOKAL).format(Date(l.mulai * 1000))}.gpx")
    withContext(Dispatchers.IO) { f.writeText(gpx(l, Gudang.ambil(ctx).detikOlahraga(l))) }
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.berkas", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Bagikan GPX"))
}

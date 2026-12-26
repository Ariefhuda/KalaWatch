package com.kalawatch.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.kalawatch.link.Setelan
import com.kalawatch.nav.formatPace
import com.kalawatch.nav.formatWaktu
import com.kalawatch.sehat.Asisten
import com.kalawatch.sehat.Bagian
import com.kalawatch.sehat.Gudang
import com.kalawatch.sehat.HariSehat
import com.kalawatch.sehat.HasilLatihan
import com.kalawatch.sehat.Kesiapan
import com.kalawatch.sehat.Laporan
import com.kalawatch.sehat.Lari
import com.kalawatch.sehat.Latihan
import com.kalawatch.sehat.ModePelatih
import com.kalawatch.sehat.PencariPola
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

private class IsiDetak(val titik: List<TitikGrafik>, val hasil: HasilLatihan?, val maks: Int)

/** Grafik detak, zona, beban, dan pemulihan satu olahraga. Tidak tampil kalau detaknya tidak terekam. */
@Composable
fun AnalisisDetak(l: Lari) {
    val ctx = LocalContext.current
    val isi by produceState<IsiDetak?>(null, l) {
        value = withContext(Dispatchers.IO) {
            val g = Gudang.ambil(ctx)
            val maks = Latihan.detakMaks(Setelan(ctx).umur, g.daftarLari().maxOfOrNull { it.detakMaks } ?: 0)
            val d = g.detikOlahraga(l)
            IsiDetak(Latihan.ringkasDetak(d, (d.size / 300).coerceAtLeast(5)).map { TitikGrafik(it.first, it.second) }, Latihan.hasil(g, l, maks), maks)
        }
    }
    val x = isi ?: return
    if (x.titik.size < 2) return
    val dari = x.titik.first().waktu; val sampai = x.titik.last().waktu.coerceAtLeast(dari + 60)
    JudulBagian("Detak selama olahraga")
    GrafikGaris(x.titik, dari, sampai, Detak, "bpm", "Detak dari ${x.titik.minOf { it.nilai }} sampai ${x.titik.maxOf { it.nilai }} bpm", putus = 60, tinggi = 180.dp,
        labelX = listOf(dari to jamMenit(dari), sampai to jamMenit(sampai)))
    val h = x.hasil ?: return
    JudulBagian("Zona detak")
    val terlama = h.menitZona.max().coerceAtLeast(0.1)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (z in 5 downTo 1) {
            val m = h.menitZona[z - 1]
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.width(104.dp)) {
                    Text("$z ${Latihan.NAMA_ZONA[z - 1]}", fontSize = 14.sp, color = Siang, maxLines = 1)
                    Text(if (z == 5) "mulai ${Latihan.batasBawah(5, x.maks)}" else "${Latihan.batasBawah(z, x.maks)} sampai ${Latihan.batasBawah(z + 1, x.maks) - 1}", fontSize = 12.sp, color = Redup, maxLines = 1)
                }
                Box(Modifier.weight(1f).height(18.dp)) {
                    if (m > 0) Box(Modifier.fillMaxWidth((m / terlama).toFloat().coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(Detak.copy(alpha = 0.35f + z * 0.13f)))
                }
                Text(formatWaktu((m * 60).roundToInt().toLong()), fontSize = 14.sp, color = Siang)
            }
        }
    }
    Row {
        Angka("Beban latihan", "${h.beban}", Modifier.weight(1f))
        if (h.pulih != null) Angka("Turun dalam 1 menit", "${h.pulih}", Modifier.weight(1f), satuan = "bpm") else Box(Modifier.weight(1f))
    }
    Text(
        "Zona dihitung dari detak maksimal ${x.maks} bpm" + (if (Setelan(ctx).umur == 0) ". Isi umurmu di Asisten kesehatan supaya lebih pas." else ".") +
            " Beban adalah menit di tiap zona dikali nomor zonanya." + if (h.pulih != null) " Makin cepat detak turun setelah puncak, biasanya makin bugar." else "",
        fontSize = 13.sp, color = Redup, lineHeight = 19.sp,
    )
}

fun ketPelatih(s: Setelan) = when (s.modePelatih) {
    ModePelatih.MATI -> "Mati"
    ModePelatih.DETAK -> "Getar kalau detak di atas ${s.pelatihDetak}"
    ModePelatih.PACE -> "Jaga pace ${formatPace(s.pelatihPace.toDouble())}/km"
}

@Composable
fun AturPelatih(kembali: () -> Unit) {
    val ctx = LocalContext.current
    val set = remember { Setelan(ctx) }
    var mode by remember { mutableStateOf(set.modePelatih) }
    var detak by remember { mutableIntStateOf(set.pelatihDetak) }
    var pace by remember { mutableIntStateOf(set.pelatihPace) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        KepalaKembali("Pelatih", kembali)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Saat kamu merekam olahraga dari HP, jam bergetar kalau kamu keluar dari batas. Paling sering sekali semenit.", fontSize = 14.sp, color = Redup, lineHeight = 20.sp)
            Pilihan(listOf(ModePelatih.MATI to "Mati", ModePelatih.DETAK to "Detak", ModePelatih.PACE to "Pace"), mode) { mode = it; set.modePelatih = it }
            when (mode) {
                ModePelatih.MATI -> {}
                ModePelatih.DETAK -> {
                    Pengatur("Batas atas detak", "$detak", { detak = (detak - 5).coerceAtLeast(90); set.pelatihDetak = detak }, { detak = (detak + 5).coerceAtMost(210); set.pelatihDetak = detak })
                    val m = Latihan.detakMaks(set.umur)
                    Text("Untuk lari santai, orang biasanya bertahan di zona 2, sekitar ${Latihan.batasBawah(2, m)} sampai ${Latihan.batasBawah(3, m) - 1} bpm untukmu.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
                }
                ModePelatih.PACE -> {
                    Pengatur("Target pace per kilometer", formatPace(pace.toDouble()), { pace = (pace - 10).coerceAtLeast(150); set.pelatihPace = pace }, { pace = (pace + 10).coerceAtMost(1200); set.pelatihPace = pace })
                    Text("Jam bergetar kalau kamu lebih lambat 20 detik atau lebih cepat 25 detik dari target. Berhenti di lampu merah tidak dihitung lambat.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
                }
            }
            if (mode != ModePelatih.MATI) Text("Di jam muncul tulisan Pelan dulu atau Percepat, menutupi peta beberapa detik.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun Pengatur(judul: String, nilai: String, kurang: () -> Unit, tambah: () -> Unit) {
    JudulBagian(judul)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TombolGaris("Kurangi", Modifier.weight(1f), onClick = kurang)
        Text(nilai, fontFamily = Judul, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = Siang)
        TombolGaris("Tambah", Modifier.weight(1f), onClick = tambah)
    }
}

@Composable
fun BagianKesiapan(hari: List<HariSehat>) {
    val k = remember(hari) { Kesiapan.hitung(hari) }
    JudulBagian("Kesiapan hari ini")
    if (k == null) {
        Text("Belum bisa dihitung. Pakai jamnya waktu tidur, lalu sinkron setelah bangun. Detak istirahat ikut dihitung setelah ada 5 hari data.", fontSize = 14.sp, color = Redup, lineHeight = 20.sp)
        return
    }
    AngkaBesar("${k.skor}", "dari 100", k.judul)
    Text(k.saran, fontSize = 15.sp, color = Siang, lineHeight = 22.sp)
    k.bagian.forEach { b -> Batang(b) }
    if (k.kurang.isNotEmpty()) Text("Belum ikut dihitung: ${k.kurang.joinToString(", ")}.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
    Text(Kesiapan.PENJELASAN, fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
}

@Composable
private fun Batang(b: Bagian) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row { Text(b.nama, Modifier.weight(1f), fontSize = 14.sp, color = Siang); Text(b.ket, fontSize = 13.sp, color = Redup) }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF2A2822))) {
            Box(Modifier.fillMaxWidth(b.nilai / 100f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Emas))
        }
    }
}

@Composable
fun BagianPola(hari: List<HariSehat>) {
    val pola = remember(hari) { PencariPola.cari(hari) }
    JudulBagian("Pola dari datamu")
    if (pola.isEmpty()) {
        val n = PencariPola.hariTerkumpul(hari)
        Text(if (n < PencariPola.MIN_HARI) "Pola dicari setelah ada ${PencariPola.MIN_HARI} hari data tidur dan detak. Sekarang baru $n." else "Belum ada hubungan yang cukup jelas dari ${hari.count { it.terisi }} hari datamu.", fontSize = 14.sp, color = Redup, lineHeight = 20.sp)
        return
    }
    Column {
        pola.forEach { p ->
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(p.judul, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Siang, lineHeight = 22.sp)
                Text(p.isi, fontSize = 14.sp, color = Redup, lineHeight = 20.sp)
            }
            HorizontalDivider(color = Garis)
        }
    }
    Text("Terjadi bersamaan belum tentu yang satu menyebabkan yang lain.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
}

@Composable
fun BagianLaporan(hari: List<HariSehat>) {
    val ctx = LocalContext.current
    val lingkup = rememberCoroutineScope()
    val l = remember(hari) { Laporan.susun(hari) }
    JudulBagian("Laporan mingguan")
    if (l == null || l.hariTerisi == 0) Text("Belum ada data tujuh hari terakhir.", fontSize = 14.sp, color = Redup)
    else {
        Text("${l.rentang}, ${l.hariTerisi} dari 7 hari ada datanya", fontSize = 13.sp, color = Redup)
        Column {
            l.baris.forEach { b ->
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.nama, fontSize = 15.sp, color = Siang)
                        b.ket?.let { Text(it, fontSize = 13.sp, color = Redup) }
                    }
                    Text(b.kini ?: "Belum ada", fontSize = if (b.kini == null) 14.sp else 18.sp, fontWeight = FontWeight.SemiBold, color = if (b.kini == null) Redup else Siang)
                }
                HorizontalDivider(color = Garis)
            }
        }
        TombolGaris("Bagikan laporan") { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Laporan.teks(l)), "Bagikan laporan")) }
    }
    TombolGaris("Ekspor data ke Excel (CSV)") { lingkup.launch { eksporCsv(ctx) } }
    Text("Tiga file: harian, olahraga, dan per menit. Lokasi dan rute tidak ikut.", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
}

internal suspend fun eksporCsv(ctx: Context) {
    val file = withContext(Dispatchers.IO) {
        val g = Gudang.ambil(ctx); val umur = Setelan(ctx).umur
        val d = File(ctx.cacheDir, "csv").apply { deleteRecursively(); mkdirs() }
        val lari = g.daftarLari(); val maks = Latihan.detakMaks(umur, lari.maxOfOrNull { it.detakMaks } ?: 0)
        val kini = LocalDate.now()
        val tiga = listOf(
            "harian" to Laporan.csvHarian(Asisten.muat(g, umur, jumlah = 366)),
            "olahraga" to Laporan.csvOlahraga(lari) { Latihan.hasil(g, it, maks) },
            "per-menit" to Laporan.csvMenit(g.menit(awalHari(kini.minusDays(60)), awalHari(kini.plusDays(1)))),
        )
        tiga.map { (n, isi) -> d.resolve("kala-$n-$kini.csv").apply { writeText(isi) } }
    }
    val uri = ArrayList(file.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.berkas", it) })
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/csv").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Simpan atau bagikan data"))
}

package com.kalawatch.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.data.Cuaca
import com.kalawatch.link.Jam
import com.kalawatch.link.Setelan
import com.kalawatch.link.Tahap
import com.kalawatch.nav.formatKm
import com.kalawatch.nav.formatWaktu
import com.kalawatch.sehat.Gudang
import com.kalawatch.sehat.Lari
import com.kalawatch.sehat.Menit
import com.kalawatch.sehat.Pemantauan
import com.kalawatch.sehat.RingkasHari
import com.kalawatch.sehat.Sinkron
import com.kalawatch.sehat.Tidur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

enum class Metrik(val label: String) { LANGKAH("Langkah"), DETAK("Detak jantung"), TIDUR("Tidur"), SPO2("Oksigen darah"), STRES("Stres") }

val ID_LOKAL: Locale = Locale.forLanguageTag("id")
fun awalHari(d: LocalDate): Long = d.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()

private data class IsiHari(val ringkas: RingkasHari, val menit: List<Menit>, val tidur: List<Tidur>, val lari: List<Lari>)

@Composable
fun Beranda(hari: LocalDate, ubahHari: (LocalDate) -> Unit, buka: (Metrik) -> Unit, bukaLari: (Long) -> Unit, bukaAsisten: () -> Unit, keJam: () -> Unit) {
    val ctx = LocalContext.current
    val k by Jam.keadaan.collectAsState()
    val sinkron by Sinkron.status.collectAsState()
    val versi by Gudang.versi.collectAsState()
    val cuaca by Cuaca.kini.collectAsState()
    val pantau by Pemantauan.isi.collectAsState()
    val hariIni = LocalDate.now()
    val target = remember { Setelan(ctx).targetLangkah }
    var sekarang by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { sekarang = System.currentTimeMillis() / 1000; delay(20_000) } }
    val isi by produceState<IsiHari?>(null, hari, versi) {
        value = withContext(Dispatchers.IO) {
            val g = Gudang.ambil(ctx); val a = awalHari(hari); val z = awalHari(hari.plusDays(1))
            IsiHari(g.ringkas(a, z), g.menit(a, z), g.tidurSelesaiAntara(a, z), g.daftarLari().filter { it.mulai in a until z })
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        val (ket, warna) = when (k.tahap) {
            Tahap.SIAP -> if (sinkron.berjalan) (if (sinkron.sisa > 0) "Mengambil ${sinkron.sisa} data" else "Sinkron…") to Emas
                else (k.baterai?.let { "Baterai $it%" } ?: "Tersambung") to Tenang
            Tahap.MENYAMBUNG, Tahap.AUTENTIKASI -> "Menyambung…" to Emas
            else -> "Jam terputus" to Redup
        }
        Kepala("Kala Watch", ket, warna) {
            if (sinkron.berjalan) CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), color = Emas, strokeWidth = 2.dp)
            else IconButton(onClick = { if (k.tahap == Tahap.SIAP) Sinkron.mulai() else keJam() }) { Icon(Icons.Filled.Refresh, "Sinkron sekarang", tint = Redup) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ubahHari(hari.minusDays(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Hari sebelumnya", tint = Siang) }
            Text(namaHari(hari), Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Siang, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { ubahHari(hari.plusDays(1)) }, enabled = hari < hariIni) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Hari berikutnya", tint = if (hari < hariIni) Siang else Garis)
            }
        }

        val d = isi
        val langkah = d?.ringkas?.langkah ?: 0
        val hitung = remember { Animatable(0f) }
        LaunchedEffect(langkah) { hitung.animateTo(langkah.toFloat(), tween(700, easing = FastOutSlowInEasing)) }
        Box(Modifier.fillMaxWidth().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
            Matahari(d?.menit.orEmpty(), d?.tidur.orEmpty(), awalHari(hari), if (hari == hariIni) sekarang else null,
                Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).clickable(role = Role.Button, onClickLabel = "Lihat langkah") { buka(Metrik.LANGKAH) }
                    .semantics { contentDescription = "$langkah langkah dari target $target" })
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(ribuan(hitung.value.toInt()), fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 50.sp, color = Siang)
                Text("dari ${ribuan(target)} langkah", fontSize = 14.sp, color = Redup)
                if (d != null && d.ringkas.jarakM > 0) Text("${formatKm(d.ringkas.jarakM.toDouble())} km, ${ribuan(d.ringkas.kalori)} kkal", fontSize = 13.sp, color = Redup, modifier = Modifier.padding(top = 4.dp))
            }
        }

        Column(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 24.dp)) {
            if (k.tahap == Tahap.GAGAL || k.tahap == Tahap.MATI) BarisMetrik("Jam", if (k.tahap == Tahap.GAGAL) "Perlu diatur" else "Sambungkan", Emas, onClick = keJam)
            sinkron.galat?.let { Text(it, fontSize = 13.sp, color = Detak, modifier = Modifier.padding(vertical = 8.dp)) }
            if (hari == hariIni) ingatHariSehat()?.let { h ->
                val utama = com.kalawatch.sehat.Asisten.nilai(h, target, java.time.LocalTime.now().hour).firstOrNull()
                BarisMenu(Icons.Filled.AutoAwesome, "Asisten kesehatan", com.kalawatch.sehat.Kesiapan.hitung(h)?.let { "Kesiapan ${it.skor} dari 100, ${it.judul.lowercase()}" } ?: utama?.judul) { bukaAsisten() }
            }
            val r = d?.ringkas
            Baris("Detak jantung", r?.detakTerakhir?.toString(), "bpm", r?.detakMin?.let { "$it sampai ${r.detakMaks}" } ?: if (pantau.jedaDetak == -1) "Pemantauan mati di jam" else null, { buka(Metrik.DETAK) }) {
                val n = d?.menit?.mapNotNull { it.detak }.orEmpty()
                if (n.size >= 2) GarisMini(n.takeLast(60), Detak, Modifier.size(72.dp, 28.dp))
            }
            val t = d?.tidur.orEmpty()
            Baris("Tidur", if (t.isEmpty()) null else jamDanMenit(t.sumOf { it.total }), "", t.firstOrNull()?.let { "${jamMenit(it.mulai)} sampai ${jamMenit(t.last().selesai)}" }, { buka(Metrik.TIDUR) })
            Baris("Oksigen darah", r?.spo2?.toString(), "%", null, { buka(Metrik.SPO2) })
            Baris("Stres", r?.stres?.toString(), "", r?.stres?.let { tingkatStres(it) }, { buka(Metrik.STRES) })
            d?.lari.orEmpty().forEach { l -> Baris(l.jenis, if (l.jarakM > 0) formatKm(l.jarakM) else formatWaktu(l.durasi), if (l.jarakM > 0) "km" else "", "${jamMenit(l.mulai)}, ${formatWaktu(l.durasi)}", { bukaLari(l.mulai) }) }
            if (hari == hariIni) cuaca?.let { c ->
                Baris("Cuaca", "${c.suhu}°", "", "${Cuaca.nama(c.kode)}, ${c.hari.firstOrNull()?.let { "${it.min}° sampai ${it.maks}°" } ?: ""}", null)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (d != null && d.menit.isEmpty() && d.tidur.isEmpty()) "Belum ada data untuk hari ini dari jam. Pakai jamnya, lalu tekan tombol sinkron di atas."
                else if (sinkron.terakhir > 0) "Terakhir sinkron ${jamMenit(sinkron.terakhir / 1000)}. Data hanya disimpan di HP ini." else "Data hanya disimpan di HP ini.",
                fontSize = 13.sp, color = Redup, lineHeight = 19.sp,
            )
        }
    }
}

fun tingkatStres(n: Int) = when { n < 26 -> "Santai"; n < 51 -> "Ringan"; n < 76 -> "Sedang"; else -> "Tinggi" }

fun namaHari(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Hari ini"
    LocalDate.now().minusDays(1) -> "Kemarin"
    else -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", ID_LOKAL))
}

@Composable
private fun Baris(label: String, nilai: String?, satuan: String, ket: String?, onClick: (() -> Unit)?, hias: @Composable () -> Unit = {}) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 16.sp, color = Siang)
                if (ket != null) Text(ket, fontSize = 13.sp, color = Redup)
            }
            hias()
            if (nilai == null) Text("Belum ada", fontSize = 14.sp, color = Redup)
            else Row(verticalAlignment = Alignment.Bottom) {
                Text(nilai, fontFamily = Judul, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Siang)
                if (satuan.isNotEmpty()) Text(" $satuan", fontSize = 13.sp, color = Redup, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        HorizontalDivider(color = Garis)
    }
}

/**
 * Jam matahari 24 jam: 00.00 di bawah, 12.00 di atas. Sinar emas = langkah tiap 15 menit,
 * busur nila = tidur, titik terang = sekarang.
 */
@Composable
private fun Matahari(menit: List<Menit>, tidur: List<Tidur>, awal: Long, kini: Long?, modifier: Modifier) {
    val slot = remember(menit, awal) { IntArray(96).also { a -> menit.forEach { m -> val i = ((m.waktu - awal) / 900).toInt(); if (i in 0..95) a[i] += m.langkah } } }
    val masuk = remember { Animatable(0f) }
    LaunchedEffect(menit, tidur) { masuk.snapTo(0f); masuk.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val c = center; val r = size.minDimension / 2 - 34.dp.toPx()
        fun sudut(detik: Long) = (detik / 86_400f * 360f + 90f)
        fun titik(der: Float, j: Float) = (der * Math.PI / 180).let { Offset(c.x + j * cos(it).toFloat(), c.y + j * sin(it).toFloat()) }
        drawCircle(Color(0xFF1A1A1A), r - 9.dp.toPx(), c, style = Stroke(6.dp.toPx()))
        tidur.forEach { t ->
            val a = (t.mulai - awal).coerceAtLeast(0); val b = (t.selesai - awal).coerceAtMost(86_400)
            val rr = r - 9.dp.toPx()
            drawArc(Nila, sudut(a), (b - a) / 86_400f * 360f * masuk.value, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
        }
        val maks = slot.max().coerceAtLeast(200)
        slot.forEachIndexed { i, n ->
            val s = sudut(i * 900L + 450)
            if (n > 0) drawLine(Emas, titik(s, r), titik(s, r + 4.dp.toPx() + 28.dp.toPx() * n / maks * masuk.value), 3.dp.toPx(), StrokeCap.Round)
            else drawCircle(if (i % 24 == 0) Redup else Color(0xFF34322E), (if (i % 24 == 0) 2f else 1f).dp.toPx(), titik(s, r + 2.dp.toPx()))
        }
        kini?.let { val s = sudut(it - awal); drawCircle(Malam, 9.dp.toPx(), titik(s, r - 9.dp.toPx())); drawCircle(Siang, 6.dp.toPx(), titik(s, r - 9.dp.toPx())) }
    }
}

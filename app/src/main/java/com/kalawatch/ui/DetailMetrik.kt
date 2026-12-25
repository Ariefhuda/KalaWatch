package com.kalawatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.link.Setelan
import com.kalawatch.sehat.Gudang
import com.kalawatch.sehat.Sinkron
import com.kalawatch.sehat.Tidur
import com.kalawatch.sehat.Ukur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private class IsiDetail(val jam: List<Double>, val titik: List<TitikGrafik>, val tidur: List<Tidur>, val minggu: List<Pair<LocalDate, Double>>)

@Composable
fun DetailMetrik(m: Metrik, hari: LocalDate, kembali: () -> Unit) {
    val ctx = LocalContext.current
    val versi by Gudang.versi.collectAsState()
    val target = remember { Setelan(ctx).targetLangkah }
    var angka by rememberSaveable { mutableStateOf(false) }
    val warna = when (m) { Metrik.LANGKAH -> Emas; Metrik.DETAK -> Detak; Metrik.TIDUR -> Nila; Metrik.SPO2 -> Tenang; Metrik.STRES -> Emas }
    val satuan = when (m) { Metrik.LANGKAH -> "langkah"; Metrik.DETAK -> "bpm"; Metrik.SPO2 -> "%"; else -> "" }
    val a = awalHari(hari); val z = awalHari(hari.plusDays(1))
    val isi by produceState<IsiDetail?>(null, m, hari, versi) {
        value = withContext(Dispatchers.IO) {
            val g = Gudang.ambil(ctx)
            fun titik(dari: Long, sampai: Long): List<TitikGrafik> {
                val (dariMenit, jenis) = when (m) {
                    Metrik.DETAK -> g.menit(dari, sampai).mapNotNull { x -> x.detak?.let { TitikGrafik(x.waktu, it) } } to Ukur.DETAK
                    Metrik.SPO2 -> g.menit(dari, sampai).mapNotNull { x -> x.spo2?.let { TitikGrafik(x.waktu, it) } } to Ukur.SPO2
                    Metrik.STRES -> g.menit(dari, sampai).mapNotNull { x -> x.stres?.let { TitikGrafik(x.waktu, it) } } to Ukur.STRES
                    else -> return emptyList()
                }
                return (dariMenit + g.ukur(jenis, dari, sampai).map { TitikGrafik(it.waktu, it.nilai) }).sortedBy { it.waktu }
            }
            val jam = DoubleArray(24)
            if (m == Metrik.LANGKAH) g.menit(a, z).forEach { x -> ((x.waktu - a) / 3600).toInt().takeIf { it in 0..23 }?.let { jam[it] += x.langkah.toDouble() } }
            val minggu = (6L downTo 0L).map { n ->
                val d = hari.minusDays(n); val da = awalHari(d); val dz = awalHari(d.plusDays(1))
                d to when (m) {
                    Metrik.LANGKAH -> g.menit(da, dz).sumOf { it.langkah }.toDouble()
                    Metrik.TIDUR -> g.tidurSelesaiAntara(da, dz).sumOf { it.total } / 60.0
                    else -> titik(da, dz).let { if (it.isEmpty()) 0.0 else it.map { p -> p.nilai }.average() }
                }
            }
            IsiDetail(jam.toList(), titik(a, z), if (m == Metrik.TIDUR) g.tidurSelesaiAntara(a, z) else emptyList(), minggu)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        KepalaKembali(m.label, kembali)
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(namaHari(hari), fontSize = 15.sp, color = Redup)
            val d = isi ?: return@Column
            if (m == Metrik.DETAK && hari == LocalDate.now()) DetakLangsung()
            when (m) {
                Metrik.LANGKAH -> {
                    val total = d.jam.sum().toInt()
                    AngkaBesar(ribuan(total), "langkah", if (total >= target) "Target ${ribuan(target)} tercapai" else "Kurang ${ribuan(target - total)} lagi dari target")
                    if (total > 0) GrafikBatang(d.jam, (0..23).map { if (it % 6 == 0) "%02d".format(it) else "" },
                        { "Pukul %02d.00: %s langkah".format(it, ribuan(d.jam[it].toInt())) }, "Langkah per jam, total $total")
                    else Kosong("Belum ada langkah tercatat pada hari ini.")
                }
                Metrik.TIDUR -> {
                    if (d.tidur.isEmpty()) Kosong("Belum ada data tidur. Pakai jam saat tidur, lalu sinkron setelah bangun.")
                    d.tidur.forEach { t ->
                        AngkaBesar(jamDanMenit(t.total), "", "${jamMenit(t.mulai)} sampai ${jamMenit(t.selesai)}")
                        if (t.tahap.any { it.jenis >= 2 }) Hipnogram(t)
                        val nilai = mapOf("Bangun" to t.bangun, "REM" to t.rem, "Ringan" to t.ringan, "Lelap" to t.lelap)
                        if (nilai.values.sum() > 0) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TAHAP.reversed().forEach { (_, n, w) -> AngkaKecil(n, jamDanMenit(nilai[n] ?: 0), w, Modifier.weight(1f)) }
                        }
                    }
                }
                else -> {
                    if (d.titik.isEmpty()) Kosong(when (m) {
                        Metrik.DETAK -> "Belum ada data detak. Nyalakan pemantauan di tab Jam, Pemantauan kesehatan."
                        Metrik.SPO2 -> "Belum ada data oksigen darah. Ukur dari jam, atau nyalakan pemantauan di tab Jam."
                        else -> "Belum ada data stres. Nyalakan pemantauan di tab Jam, Pemantauan kesehatan."
                    }) else {
                        val n = d.titik.map { it.nilai }
                        AngkaBesar("${n.last()}", satuan, "Terakhir diukur ${jamMenit(d.titik.last().waktu)}" + if (m == Metrik.STRES) ", ${tingkatStres(n.last()).lowercase()}" else "")
                        GrafikGaris(d.titik, a, z, warna, satuan, "${m.label}: terendah ${n.min()}, tertinggi ${n.max()}",
                            labelX = listOf(0, 6, 12, 18).map { a + it * 3600L to "%02d".format(it) })
                        Row { Angka("Terendah", "${n.min()}", Modifier.weight(1f)); Angka("Rata-rata", "${n.average().toInt()}", Modifier.weight(1f)); Angka("Tertinggi", "${n.max()}", Modifier.weight(1f)) }
                    }
                }
            }
            if (d.minggu.any { it.second > 0 }) {
                val f = DateTimeFormatter.ofPattern("EEE", ID_LOKAL)
                fun teks(v: Double) = when (m) { Metrik.LANGKAH -> "${ribuan(v.toInt())} langkah"; Metrik.TIDUR -> jamDanMenit((v * 60).toInt()); else -> "rata-rata ${v.toInt()} $satuan".trim() }
                JudulBagian(if (m == Metrik.TIDUR) "7 hari terakhir (jam)" else "7 hari terakhir")
                GrafikBatang(d.minggu.map { it.second }, d.minggu.map { it.first.format(f) }, { "${namaHari(d.minggu[it].first)}: ${if (d.minggu[it].second > 0) teks(d.minggu[it].second) else "tidak ada data"}" },
                    "${m.label} 7 hari terakhir", warna = warna, target = target.toDouble().takeIf { m == Metrik.LANGKAH }, tinggi = 170.dp)
                TombolGaris(if (angka) "Sembunyikan angka" else "Tampilkan sebagai angka") { angka = !angka }
                if (angka) d.minggu.reversed().forEach { (h, v) ->
                    Column {
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(namaHari(h), Modifier.weight(1f), fontSize = 14.sp, color = Redup)
                            Text(if (v > 0) teks(v) else "–", fontSize = 15.sp, color = Siang)
                        }
                        HorizontalDivider(color = Garis)
                    }
                }
            }
            if (m != Metrik.LANGKAH) Text("Angka dari sensor jam, bukan alat medis.", fontSize = 13.sp, color = Redup)
        }
    }
}

@Composable
private fun AngkaKecil(label: String, nilai: String, warna: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            androidx.compose.foundation.Canvas(Modifier.heightIn(min = 8.dp).then(Modifier.padding(end = 8.dp))) { drawCircle(warna, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(4.dp.toPx(), size.height / 2)) }
            Text(label, fontSize = 12.sp, color = Redup)
        }
        Text(nilai, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Siang)
    }
}

/** Detak dari sensor saat ini. Dipantau hanya selama layar ini terbuka supaya hemat baterai jam. */
@Composable
private fun DetakLangsung() {
    val bpm by Sinkron.detakLangsung.collectAsState()
    var nyala by remember { mutableStateOf(false) }
    DisposableEffect(nyala) { if (nyala) Sinkron.pantauDetak(true); onDispose { if (nyala && !com.kalawatch.nav.Rekam.aktif) Sinkron.pantauDetak(false) } }
    TombolGaris(if (!nyala) "Ukur detak sekarang" else bpm?.let { "$it bpm sekarang, ketuk untuk berhenti" } ?: "Mengukur… pakai jam dengan pas") { nyala = !nyala }
}

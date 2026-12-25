package com.kalawatch.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.sehat.TahapTidur
import com.kalawatch.sehat.Tidur
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

private val gayaSumbu = TextStyle(fontFamily = Badan, fontSize = 11.sp, color = Redup)

/** Batas atas sumbu yang bulat: 1, 2, 5, 10 dikali pangkat sepuluh. */
fun batasBulat(maks: Double): Double {
    if (maks <= 0) return 1.0
    val p = 10.0.pow(ceil(log10(maks)) - 1)
    return listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0).map { it * p }.first { it >= maks }
}

@Composable
private fun kemajuanMasuk(kunci: Any?): Float {
    val a = remember { Animatable(0f) }
    LaunchedEffect(kunci) { a.snapTo(0f); a.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
    return a.value
}

/** Sentuh atau geser mendatar untuk memilih (0..1 sepanjang bidang grafik); gulir tegak tetap milik halaman. */
private fun Modifier.pilihMendatar(kunci: Any?, pilih: (Float) -> Unit) = pointerInput(kunci) {
    val lebar = size.width.toFloat(); val kiri = 40.dp.toPx()
    awaitEachGesture {
        val d = awaitFirstDown(requireUnconsumed = false)
        pilih(((d.position.x - kiri) / (lebar - kiri)).coerceIn(0f, 1f))
        horizontalDrag(d.id) { it.consume(); pilih(((it.position.x - kiri) / (lebar - kiri)).coerceIn(0f, 1f)) }
    }
}

private fun DrawScope.garisSumbu(m: TextMeasurer, nilai: List<Double>, atas: Double, bawah: Double, kiri: Float, tinggi: Float) {
    nilai.forEach { v ->
        val y = tinggi * (1 - ((v - bawah) / (atas - bawah)).toFloat())
        drawLine(Garis, Offset(kiri, y), Offset(size.width, y), 1.dp.toPx())
        val t = m.measure(ribuan(v.toInt()), gayaSumbu)
        drawText(t, topLeft = Offset(0f, (y - t.size.height / 2).coerceAtLeast(0f)))
    }
}

/** Grafik batang satu seri. [label] sumbu X; yang kosong tidak digambar. */
@Composable
fun GrafikBatang(
    nilai: List<Double>, label: List<String>, keterangan: (Int) -> String, deskripsi: String,
    warna: Color = Emas, target: Double? = null, tinggi: Dp = 200.dp, modifier: Modifier = Modifier,
) {
    val m = rememberTextMeasurer()
    val masuk = kemajuanMasuk(nilai)
    var dipilih by remember(nilai) { mutableStateOf<Int?>(null) }
    Column(modifier.fillMaxWidth()) {
        Text(dipilih?.let(keterangan) ?: "Sentuh grafik untuk melihat angkanya", fontSize = 13.sp, color = if (dipilih == null) Redup else Siang, modifier = Modifier.padding(bottom = 10.dp))
        Canvas(
            Modifier.fillMaxWidth().height(tinggi).semantics { contentDescription = deskripsi }
                .pilihMendatar(nilai) { x -> dipilih = (x * nilai.size).toInt().coerceIn(0, nilai.lastIndex) },
        ) {
            val kiri = 40.dp.toPx(); val t = size.height - 22.dp.toPx()
            val atas = batasBulat(maxOf(nilai.maxOrNull() ?: 0.0, target ?: 0.0))
            garisSumbu(m, listOf(0.0, atas / 2, atas), atas, 0.0, kiri, t)
            val lebarSlot = (size.width - kiri) / nilai.size
            val lebar = minOf(24.dp.toPx(), lebarSlot - 2.dp.toPx()).coerceAtLeast(1.5f)
            nilai.forEachIndexed { i, v ->
                val x = kiri + lebarSlot * i + (lebarSlot - lebar) / 2
                if (v > 0) {
                    val h = (t * (v / atas).toFloat() * masuk).coerceAtLeast(2f)
                    val r = CornerRadius(minOf(4.dp.toPx(), lebar / 2))
                    drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, t - h, x + lebar, t), topLeft = r, topRight = r)) },
                        if (dipilih == null || dipilih == i) warna else warna.copy(alpha = 0.4f))
                }
                if (label[i].isNotEmpty()) {
                    val l = m.measure(label[i], gayaSumbu)
                    drawText(l, topLeft = Offset((x + lebar / 2 - l.size.width / 2).coerceIn(kiri, size.width - l.size.width), t + 6.dp.toPx()))
                }
            }
            target?.let {
                val y = t * (1 - (it / atas).toFloat())
                drawLine(Redup, Offset(kiri, y), Offset(size.width, y), 1.5.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                val l = m.measure("Target ${ribuan(it.toInt())}", gayaSumbu)
                drawText(l, topLeft = Offset(size.width - l.size.width, y - l.size.height - 2.dp.toPx()))
            }
        }
    }
}

data class TitikGrafik(val waktu: Long, val nilai: Int)

/** Garis sepanjang waktu. Garis diputus kalau jeda antar titik lebih dari [putus] detik, supaya tidak mengarang data. */
@Composable
fun GrafikGaris(
    titik: List<TitikGrafik>, dari: Long, sampai: Long, warna: Color, satuan: String, deskripsi: String,
    putus: Long = 45 * 60, tinggi: Dp = 200.dp, labelX: List<Pair<Long, String>>, modifier: Modifier = Modifier,
) {
    val m = rememberTextMeasurer()
    val masuk = kemajuanMasuk(titik)
    var dipilih by remember(titik) { mutableStateOf<TitikGrafik?>(null) }
    val bawah = ((titik.minOf { it.nilai } - 5) / 10 * 10).coerceAtLeast(0).toDouble()
    val atas = (((titik.maxOf { it.nilai } + 9) / 10 * 10).toDouble()).coerceAtLeast(bawah + 20)
    Column(modifier.fillMaxWidth()) {
        Text(dipilih?.let { "${jamMenit(it.waktu)}  ${it.nilai} $satuan" } ?: "Sentuh grafik untuk melihat angkanya",
            fontSize = 13.sp, color = if (dipilih == null) Redup else Siang, modifier = Modifier.padding(bottom = 10.dp))
        Canvas(
            Modifier.fillMaxWidth().height(tinggi).semantics { contentDescription = deskripsi }
                .pilihMendatar(titik) { x ->
                    val w = dari + (x * (sampai - dari)).toLong()
                    dipilih = titik.minByOrNull { abs(it.waktu - w) }
                },
        ) {
            val kiri = 40.dp.toPx(); val t = size.height - 22.dp.toPx()
            garisSumbu(m, listOf(bawah, (bawah + atas) / 2, atas), atas, bawah, kiri, t)
            fun xy(p: TitikGrafik) = Offset(kiri + (size.width - kiri) * ((p.waktu - dari).toFloat() / (sampai - dari)), t * (1 - ((p.nilai - bawah) / (atas - bawah)).toFloat()))
            labelX.forEach { (w, s) ->
                val l = m.measure(s, gayaSumbu)
                drawText(l, topLeft = Offset((kiri + (size.width - kiri) * ((w - dari).toFloat() / (sampai - dari)) - l.size.width / 2).coerceIn(kiri, size.width - l.size.width), t + 6.dp.toPx()))
            }
            val batas = dari + ((sampai - dari) * masuk).toLong()
            val garis = Path(); var lama: TitikGrafik? = null
            val sendiri = ArrayList<Offset>()
            titik.forEachIndexed { i, p ->
                if (p.waktu > batas) return@forEachIndexed
                val o = xy(p)
                val nyambung = lama?.let { p.waktu - it.waktu <= putus } == true
                if (nyambung) garis.lineTo(o.x, o.y) else {
                    garis.moveTo(o.x, o.y)
                    if (titik.getOrNull(i + 1)?.let { it.waktu - p.waktu <= putus } != true) sendiri += o
                }
                lama = p
            }
            drawPath(garis, warna, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            sendiri.forEach { drawCircle(warna, 4.dp.toPx(), it) }
            dipilih?.let { val o = xy(it)
                drawLine(Redup, Offset(o.x, 0f), Offset(o.x, t), 1.dp.toPx())
                drawCircle(Malam, 7.dp.toPx(), o); drawCircle(warna, 5.dp.toPx(), o)
            }
        }
    }
}

/** Warna tahap tidur, diuji untuk buta warna di latar hitam; tiap tahap juga punya baris dan nama sendiri. */
val TAHAP = listOf(
    Triple(TahapTidur.BANGUN, "Bangun", Color(0xFFE0596A)), Triple(TahapTidur.REM, "REM", Color(0xFFC98A1E)),
    Triple(TahapTidur.RINGAN, "Ringan", Color(0xFF1E9E8A)), Triple(TahapTidur.LELAP, "Lelap", Color(0xFF5563E8)),
)

@Composable
fun Hipnogram(t: Tidur, modifier: Modifier = Modifier) {
    val m = rememberTextMeasurer()
    val masuk = kemajuanMasuk(t.mulai)
    Canvas(modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = "Tahap tidur dari ${jamMenit(t.mulai)} sampai ${jamMenit(t.selesai)}" }) {
        val kiri = 60.dp.toPx(); val bawah = size.height - 22.dp.toPx(); val baris = bawah / TAHAP.size
        val rentang = (t.selesai - t.mulai).toFloat()
        TAHAP.forEachIndexed { i, (_, nama, _) ->
            val l = m.measure(nama, gayaSumbu)
            drawText(l, topLeft = Offset(0f, baris * i + (baris - l.size.height) / 2))
            drawLine(Garis, Offset(kiri, baris * (i + 1)), Offset(size.width, baris * (i + 1)), 1.dp.toPx())
        }
        t.tahap.forEachIndexed { i, s ->
            val b = TAHAP.indexOfFirst { it.first == s.jenis }
            if (b < 0) return@forEachIndexed
            val akhir = t.tahap.getOrNull(i + 1)?.waktu ?: t.selesai
            val x1 = kiri + (size.width - kiri) * ((s.waktu - t.mulai) / rentang).coerceIn(0f, 1f) * masuk
            val x2 = kiri + (size.width - kiri) * ((akhir - t.mulai) / rentang).coerceIn(0f, 1f) * masuk
            drawRoundRect(TAHAP[b].third, Offset(x1, baris * b + baris * 0.2f), Size((x2 - x1 - 1.dp.toPx()).coerceAtLeast(1.5f), baris * 0.6f), CornerRadius(3.dp.toPx()))
        }
        val a = m.measure(jamMenit(t.mulai), gayaSumbu); val z = m.measure(jamMenit(t.selesai), gayaSumbu)
        drawText(a, topLeft = Offset(kiri, bawah + 6.dp.toPx())); drawText(z, topLeft = Offset(size.width - z.size.width, bawah + 6.dp.toPx()))
    }
}

/** Garis kecil tanpa sumbu untuk baris ringkasan. */
@Composable
fun GarisMini(nilai: List<Int>, warna: Color, modifier: Modifier = Modifier) {
    if (nilai.size < 2) return
    Canvas(modifier) {
        val a = nilai.min(); val b = nilai.max().coerceAtLeast(a + 1)
        val p = Path()
        nilai.forEachIndexed { i, v ->
            val x = size.width * i / nilai.lastIndex; val y = 2.dp.toPx() + (size.height - 4.dp.toPx()) * (1 - (v - a).toFloat() / (b - a))
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, warna, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun Angka(label: String, nilai: String, modifier: Modifier = Modifier, warna: Color? = null, satuan: String = "") {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (warna != null) Box(Modifier.size(8.dp)) { Canvas(Modifier.size(8.dp)) { drawCircle(warna) } }
            Text(label, fontSize = 13.sp, color = Redup)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(nilai, fontFamily = Judul, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Siang)
            if (satuan.isNotEmpty()) Text(" $satuan", fontSize = 13.sp, color = Redup, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

fun ribuan(n: Int): String = String.format(java.util.Locale.GERMANY, "%,d", n)
fun jamMenit(detik: Long): String = java.text.SimpleDateFormat("HH.mm", java.util.Locale.ROOT).format(java.util.Date(detik * 1000))
fun jamDanMenit(menit: Int): String = if (menit < 60) "$menit mnt" else "${menit / 60} j ${menit % 60} mnt"

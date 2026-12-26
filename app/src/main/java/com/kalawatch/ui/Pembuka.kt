package com.kalawatch.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

private const val LAMA = 3_000
private const val TARIK = 320
private const val SELIP = 760
private const val TARIK_LAGI = 930
private const val LURUS = 1_430
private const val LEPAS = 1_960

private val START = Offset(17.9f, 46.1f)
private val TENGAH = Offset(32f, 32f)

/** Kemajuan 0..1 dari satu babak di garis waktu [t] (ms). */
private fun babak(t: Float, dari: Int, sampai: Int) = ((t - dari) / (sampai - dari)).coerceIn(0f, 1f)
private fun keluar(x: Float) = 1f - (1f - x).pow(3)
private fun halus(x: Float) = if (x < .5f) 4 * x * x * x else 1f - (-2 * x + 2).pow(3) / 2
private fun campur(a: Float, b: Float, x: Float) = a + (b - a) * x

/**
 * Pembuka: logo Kala ditarik ujungnya ke kanan, sempat melawan, ditarik lagi sampai lurus dan tegang,
 * lalu tidak kuat dan melengkung kembali menjadi logo. Ketuk untuk melewati.
 * Kalau "hapus animasi" aktif di HP, logo langsung tampil utuh.
 */
@Composable
fun Pembuka(selesai: () -> Unit) {
    val ctx = LocalContext.current
    val getar = LocalHapticFeedback.current
    val diam = remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val waktu = remember { Animatable(if (diam) LAMA.toFloat() else 0f) }
    var sudah by remember { mutableStateOf(false) }
    fun tutup() { if (!sudah) { sudah = true; selesai() } }

    LaunchedEffect(Unit) {
        if (diam) delay(400) else {
            launch { for (jeda in listOf(TARIK, TARIK_LAGI - TARIK, LURUS - TARIK_LAGI + 120, 220)) { delay(jeda.toLong()); getar.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
            launch { delay(LEPAS.toLong()); getar.performHapticFeedback(HapticFeedbackType.LongPress) }
            waktu.animateTo(LAMA.toFloat(), tween(LAMA, easing = LinearEasing))
            delay(120)
        }
        tutup()
    }

    Box(
        Modifier.fillMaxSize().background(Malam).clickable(remember { MutableInteractionSource() }, indication = null) { tutup() },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Canvas(Modifier.size(240.dp)) {
                val s = size.minDimension / 100f
                scale(s, s, pivot = Offset.Zero) { translate(18f, 18f) { adegan(waktu.value) } }
            }
            Row {
                "Kala".forEachIndexed { i, c -> Huruf(c, i, Siang, FontWeight.ExtraBold) { waktu.value } }
                " Watch".forEachIndexed { i, c -> Huruf(c, i + 4, Redup, FontWeight.Medium) { waktu.value } }
            }
        }
    }
}

/** Tiap huruf berlari masuk dari kanan, condong ke depan, lalu tegak. */
@Composable
private fun Huruf(c: Char, i: Int, warna: Color, tebal: FontWeight, waktu: () -> Float) {
    Text(
        c.toString(),
        Modifier.graphicsLayer {
            val x = keluar(babak(waktu(), LEPAS + 260 + i * 26, LEPAS + 640 + i * 26))
            alpha = (x * 1.6f).coerceAtMost(1f)
            translationX = (1f - x) * 36.dp.toPx()
            scaleX = 1f + (1f - x) * 0.12f
        },
        fontFamily = Judul, fontWeight = tebal, fontSize = 44.sp, color = warna,
    )
}

/** Pegas teredam dari 0 ke 1, [s] detik sejak dilepas. Berangkat dari diam, kelewatan sedikit, lalu tenang. */
private fun pegas(s: Float) = if (s <= 0f) 0f else 1f - exp(-7f * s) * (cos(8f * s) + .875f * sin(8f * s))

/** Seberapa lurus garisnya di waktu [t] sebelum dilepas: ditarik, selip balik sedikit, lalu ditarik lagi sampai lurus. */
private fun tarikan(t: Float) = when {
    t < SELIP -> .6f * keluar(babak(t, TARIK, SELIP))
    t < TARIK_LAGI -> campur(.6f, .47f, halus(babak(t, SELIP, TARIK_LAGI)))
    else -> campur(.47f, 1f, halus(babak(t, TARIK_LAGI, LURUS)))
}

/**
 * Titik-titik garis. Yang diubah adalah arah tiap ruasnya, jadi garisnya membuka dan menggulung, bukan meleleh.
 * Ujung yang dipegang bergerak lebih dulu dan pangkalnya menyusul.
 */
private fun senar(t: Float, panjang: Float, seret: Float, getar: Float): List<Offset> {
    val n = 96
    val busur = 20f * PI.toFloat() * 225 / 180; val total = busur + 10f * PI.toFloat()
    val ds = panjang / n
    val sejak = (t - LEPAS) / 1000f
    val titik = ArrayList<Offset>(n + 1)
    var p = Offset.Zero; titik.add(p)
    for (i in 0 until n) {
        val u = (i + .5f) / n
        val d = total * u
        // Arah logo: busur besar 225 ke 450 derajat, lalu busur kecil sampai 630.
        val logo = if (d < busur) 225f + 225f * d / busur else 450f + 180f * (d - busur) / (total - busur)
        val lengkung = if (sejak > 0f) pegas(sejak - .17f * (1f - u)) else 1f - tarikan(t - 90f * (1f - u))
        val a = (logo - 360f) * lengkung * PI / 180
        p += Offset(cos(a).toFloat(), sin(a).toFloat()) * ds
        titik.add(p)
    }
    // Pangkalnya bergeser ke kiri selagi ditarik supaya garisnya tetap di tengah, lalu kembali ke garis start logo.
    val kiri = Offset(TENGAH.x - 59f + seret, TENGAH.y)
    val geser = START + (kiri - START) * if (sejak > 0f) 1f - halus((sejak / .6f).coerceIn(0f, 1f)) else tarikan(t - 90f)
    return titik.mapIndexed { i, q -> q + geser + Offset(0f, getar * sin(PI * 2 * i / n).toFloat()) }
}

private fun DrawScope.gores(titik: List<Offset>, warna: Color, tebal: Float) {
    val jalur = Path().apply { titik.forEachIndexed { i, q -> if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) } }
    drawPath(jalur, warna, style = Stroke(tebal, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.adegan(t: Float) {
    // Logonya sudah utuh sejak awal, hanya membesar sedikit saat muncul.
    val muncul = keluar(babak(t, 0, TARIK - 60))
    val sejak = ((t - LEPAS) / 1000f).coerceAtLeast(0f)
    val pulih = keluar(babak(t, LEPAS, LEPAS + 420))
    val ditahan = if (sejak > 0f) 0f else 1f
    val tarik = tarikan(t)
    // Setelah lurus, dipaksa mulur pelan-pelan sampai tidak kuat lagi.
    val mulur = babak(t, LURUS - 80, LEPAS).let { 1f - (1f - it).pow(2) }
    val tegang = babak(t, LURUS, LEPAS)

    val penuh = 20f * PI.toFloat() * 225 / 180 + 10f * PI.toFloat()
    val panjang = campur(campur(penuh, 110f, tarik) + 11f * mulur, penuh, pulih)
    // Makin mulur makin tipis, lalu kembali ke tebal logo.
    val tebal = campur(8.5f - 1.6f * tarik - 3.9f * mulur, 8.5f, pulih)
    // Getarannya membesar menjelang lepas.
    val getar = ditahan * 1.5f * tegang * tegang * sin(t * .13f)
    val garis = senar(t, panjang, 5f * mulur * (1f - pulih), getar)
    // Titik garis start: lonjong selagi ditarik, membal saat lepas.
    val membal = if (sejak > 0f) exp(-9f * sejak) * cos(26f * sejak) else .5f * tarik + .5f * mulur
    val lebar = 8f * (1f + .3f * membal); val tinggi = 8f * (1f - .2f * membal)
    scale(.86f + .14f * muncul, .86f + .14f * muncul, pivot = TENGAH) {
        gores(garis, Siang, tebal)
        garis.first().let { drawOval(Emas, Offset(it.x - lebar, it.y - tinggi), Size(lebar * 2, tinggi * 2)) }
    }
}

/** Semua babak dalam satu gambar, untuk memeriksa animasinya dari laptop (hanya dipanggil versi debug). */
internal fun lembarPembuka(): android.graphics.Bitmap {
    val kolom = 6; val baris = 4; val u = 220
    val gambar = androidx.compose.ui.graphics.ImageBitmap(kolom * u, baris * u)
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
        androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr,
        androidx.compose.ui.graphics.Canvas(gambar), Size(kolom * u.toFloat(), baris * u.toFloat()),
    ) {
        drawRect(Malam)
        val s = u / 130f
        for (i in 0 until kolom * baris) translate((i % kolom) * u.toFloat(), (i / kolom) * u.toFloat()) {
            scale(s, s, pivot = Offset.Zero) { translate(33f, 33f) { adegan(40f + i * 122f) } }
        }
    }
    return gambar.asAndroidBitmap()
}

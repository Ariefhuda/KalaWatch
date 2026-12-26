package com.kalawatch.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

private const val LAMA = 3_000
/** Saat ujung rute mulai melingkar, dan saat logonya utuh (ms). */
private const val LINGKAR = 1_500
private const val JADI = 2_250
/** Letak tengah logo, sebagai bagian dari tinggi layar. */
private const val LETAK = .42f
/** Satu satuan gambar logo = sekian meter di peta. */
private const val M = 2f

/** Kemajuan 0..1 dari satu babak di garis waktu [t] (ms). */
private fun babak(t: Float, dari: Int, sampai: Int) = ((t - dari) / (sampai - dari)).coerceIn(0f, 1f)
private fun keluar(x: Float) = 1f - (1f - x).pow(3)
private fun halus(x: Float) = if (x < .5f) 4 * x * x * x else 1f - (-2 * x + 2).pow(3) / 2
private fun campur(a: Float, b: Float, x: Float) = a + (b - a) * x

/**
 * Pembuka: rute kuning melaju di peta kota, lalu ujungnya keluar dari jalan dan melingkar menjadi logo Kala.
 * Ketuk untuk melewati. Kalau "hapus animasi" aktif di HP, logo langsung tampil utuh.
 */
@Composable
fun Pembuka(selesai: () -> Unit) {
    val ctx = LocalContext.current
    val getar = LocalHapticFeedback.current
    val diam = remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val waktu = remember { Animatable(if (diam) LAMA.toFloat() else 0f) }
    var adegan by remember { mutableStateOf<AdeganPembuka?>(null) }
    var sudah by remember { mutableStateOf(false) }
    fun tutup() { if (!sudah) { sudah = true; selesai() } }

    LaunchedEffect(Unit) {
        adegan = withContext(Dispatchers.IO) { runCatching { AdeganPembuka(KotaPembuka.buka(ctx)) }.getOrNull() }
        if (adegan == null) return@LaunchedEffect tutup()
        if (diam) delay(400) else {
            launch { delay(LINGKAR.toLong()); getar.performHapticFeedback(HapticFeedbackType.TextHandleMove); delay((JADI - LINGKAR).toLong()); getar.performHapticFeedback(HapticFeedbackType.LongPress) }
            waktu.animateTo(LAMA.toFloat(), tween(LAMA, easing = LinearEasing))
            delay(120)
        }
        tutup()
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Malam)
            .drawBehind { adegan?.let { a -> drawIntoCanvas { a.gambar(it.nativeCanvas, size.width, size.height, waktu.value) } } }
            .clickable(remember { MutableInteractionSource() }, indication = null) { tutup() },
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(Modifier.offset(y = maxHeight * LETAK + maxWidth * .22f)) {
            "Kala".forEachIndexed { i, c -> Huruf(c, i, Siang, FontWeight.ExtraBold) { waktu.value } }
            " Watch".forEachIndexed { i, c -> Huruf(c, i + 4, Redup, FontWeight.Medium) { waktu.value } }
        }
    }
}

/** Tiap huruf berlari masuk dari kanan, condong ke depan, lalu tegak. */
@Composable
private fun Huruf(c: Char, i: Int, warna: Color, tebal: FontWeight, waktu: () -> Float) {
    Text(
        c.toString(),
        Modifier.graphicsLayer {
            val x = keluar(babak(waktu(), JADI - 40 + i * 24, JADI + 340 + i * 24))
            alpha = (x * 1.6f).coerceAtMost(1f)
            translationX = (1f - x) * 36.dp.toPx()
            scaleX = 1f + (1f - x) * 0.12f
        },
        fontFamily = Judul, fontWeight = tebal, fontSize = 44.sp, color = warna,
    )
}

/** Rute dan logo adalah satu garis di peta yang sama; yang bergerak adalah ujung depan, ujung belakang, dan kameranya. */
internal class AdeganPembuka(private val kota: KotaPembuka) {
    private val gx: FloatArray; private val gy: FloatArray
    /** Jarak dari awal garis sampai tiap titik. */
    private val jarak: FloatArray
    private val awalLogo: Float; private val penuh: Float
    private val atas: Float
    private val pusatX: Float; private val pusatY: Float
    private val kuas = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val kabut = Paint()
    private val jalur = Path()
    private var px = 0f; private var py = 0f

    init {
        val r = kota.rute; val n = r.size / 2
        val ex = r[2 * n - 2]; val ey = r[2 * n - 1]
        // Garis logo berangkat 45 derajat ke kiri atas. Dengan "atas" = arah jalan + 45 derajat, sambungannya lurus.
        atas = atan2(ex - r[2 * n - 18], ey - r[2 * n - 17]) + PI.toFloat() / 4
        val kx = cos(atas); val ky = -sin(atas); val nx = sin(atas); val ny = cos(atas)
        val x = ArrayList<Float>(); val y = ArrayList<Float>()
        fun logo(lx: Float, ly: Float): Pair<Float, Float> { val a = (lx - 17.9f) * M; val b = -(ly - 46.1f) * M; return ex + kx * a + nx * b to ey + ky * a + ny * b }
        for (i in 0 until n) { x += r[2 * i]; y += r[2 * i + 1] }
        for (i in 1..90) { val a = (135 + 225f * i / 90) * PI.toFloat() / 180; logo(32 + 20 * cos(a), 32 + 20 * sin(a)).let { x += it.first; y += it.second } }
        for (i in 1..50) { val a = PI.toFloat() * i / 50; logo(42 + 10 * cos(a), 32 + 10 * sin(a)).let { x += it.first; y += it.second } }
        gx = x.toFloatArray(); gy = y.toFloatArray()
        jarak = FloatArray(gx.size)
        for (i in 1 until gx.size) jarak[i] = jarak[i - 1] + hypot(gx[i] - gx[i - 1], gy[i] - gy[i - 1])
        awalLogo = jarak[n - 1]; penuh = jarak.last()
        logo(32f, 32f).let { pusatX = it.first; pusatY = it.second }
    }

    /** Titik garis sejauh [s] meter dari awal, ke [px] dan [py]. */
    private fun di(s: Float) {
        val q = s.coerceIn(0f, penuh)
        val i = jarak.binarySearch(q).let { if (it >= 0) it else -it - 1 }.coerceIn(1, jarak.size - 1)
        val k = ((q - jarak[i - 1]) / (jarak[i] - jarak[i - 1]).coerceAtLeast(.001f)).coerceIn(0f, 1f)
        px = campur(gx[i - 1], gx[i], k); py = campur(gy[i - 1], gy[i], k)
    }

    fun gambar(c: Canvas, w: Float, h: Float, t: Float) {
        val u = w / 1080f
        val kepala = campur(150f, penuh, laju(babak(t, 0, JADI)))
        val ekor = awalLogo * halus(babak(t, 1_060, JADI - 80))
        val turun = halus(babak(t, 780, JADI - 120))
        val terang = minOf(babak(t, 0, 200), 1f - babak(t, LINGKAR, JADI))

        val ikut = minOf(kepala, awalLogo)
        var hx = 0f; var hy = 0f
        for (q in -60..60 step 10) { val s = minOf(awalLogo, ikut + q); di(s - 5); val x0 = px; val y0 = py; di(s); hx += px - x0; hy += py - y0 }
        val arah = atan2(hx, hy).let { it + atan2(sin(atas - it), cos(atas - it)) * turun }
        di(ikut)
        val k = Kamera(
            campur(px, pusatX, turun), campur(py, pusatY, turun), arah, campur(60f, 0f, turun) * PI.toFloat() / 180,
            campur(3.5f, 5.2f / M, turun) * u, w / 2, h * campur(.6f, LETAK, turun), 2300f * u,
        )

        if (terang > 0f) {
            kota.gambar(c, k, w, h, 1f - turun)
            // Kabut di kejauhan, lalu seluruh petanya memudar.
            if (turun < 1f) {
                kabut.shader = LinearGradient(0f, 0f, 0f, h * .5f, ((242 * (1 - turun)).toInt() shl 24), 0, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h * .5f, kabut)
            }
            if (terang < 1f) c.drawColor(((255 * (1 - terang)).toInt() shl 24))
        }

        // Kuning selama jadi rute, memutih dari ujung setelah menjadi logo.
        val tebal = campur(13f, 8.5f * M, turun)
        kuas.style = Paint.Style.STROKE
        if (terang > 0f) garis(c, k, ekor, kepala, tebal + 7) { TEPI }
        val putih = campur(-.3f, 1.3f, babak(t, JADI - 440, JADI + 280))
        garis(c, k, ekor, kepala, tebal) { s ->
            val v = (s - awalLogo) / (penuh - awalLogo)
            if (v < 0f) KUNING else baur(((putih - (1 - v)) * 4).coerceIn(0f, 1f))
        }

        // Titik start logo: ujung belakang yang tiba di pangkal, membesar dengan sedikit membal.
        val m = (t - (JADI - 250)) / 1000f
        kuas.style = Paint.Style.FILL
        if (m > 0f) {
            di(ekor); k.proyeksi(px, py); kuas.color = KUNING
            c.drawCircle(k.x, k.y, k.lebar(campur(tebal / 2, 8 * M, 1f - exp(-11 * m) * cos(16 * m))), kuas)
        }
        // Panah navigasi di ujung rute, melebur saat mulai melingkar.
        val o = minOf(1f - ((kepala - awalLogo + 60) / 70).coerceIn(0f, 1f), babak(t, 0, 200))
        if (o > 0f) panah(c, k, kepala, o, u)
    }

    private inline fun garis(c: Canvas, k: Kamera, dari: Float, sampai: Float, tebal: Float, warna: (Float) -> Int) {
        var ada = false; var x0 = 0f; var y0 = 0f; var s0 = dari
        var i = jarak.indexOfFirst { it > dari }.let { if (it < 0) jarak.size else it } - 1
        val mulai = i
        while (true) {
            val s = if (i == mulai) dari else minOf(jarak[i], sampai)
            di(s); k.proyeksi(px, py)
            if (k.d < k.dekat) ada = false else {
                if (ada) { kuas.color = warna(s0); kuas.strokeWidth = k.lebar(tebal); c.drawLine(x0, y0, k.x, k.y, kuas) }
                ada = true; x0 = k.x; y0 = k.y; s0 = s
            }
            if (s >= sampai || ++i >= jarak.size) break
        }
    }

    private fun panah(c: Canvas, k: Kamera, s: Float, tampak: Float, u: Float) {
        di(s - 6); val x0 = px; val y0 = py; di(s)
        val n = hypot(px - x0, py - y0).coerceAtLeast(.001f); val fx = (px - x0) / n; val fy = (py - y0) / n
        jalur.reset()
        for (i in 0 until 4) {
            val a = PANAH[i * 2]; val b = PANAH[i * 2 + 1]
            k.proyeksi(px + fy * a + fx * b, py - fx * a + fy * b, 2f)
            if (i == 0) jalur.moveTo(k.x, k.y) else jalur.lineTo(k.x, k.y)
        }
        jalur.close()
        val alfa = (255 * tampak).toInt()
        kuas.style = Paint.Style.STROKE; kuas.strokeWidth = 16 * u; kuas.color = TEPI; kuas.alpha = alfa; c.drawPath(jalur, kuas)
        kuas.style = Paint.Style.FILL; kuas.color = -1; kuas.alpha = alfa; c.drawPath(jalur, kuas)
    }

    private companion object {
        const val KUNING = 0xFFF6C453.toInt()
        const val TEPI = 0xFF05070D.toInt()
        val PANAH = floatArrayOf(0f, 24f, 16f, -18f, 0f, -9f, -16f, -18f)
        /** Berangkat pelan, melaju, lalu melambat selagi melingkar. */
        fun laju(x: Float): Float { val a = x * x * (3 - 2 * x); return campur(a, keluar(x), x) }
        fun baur(k: Float): Int {
            fun s(a: Int, b: Int) = (a + (b - a) * k).toInt()
            return (0xFF shl 24) or (s(0xF6, 0xF2) shl 16) or (s(0xC4, 0xF0) shl 8) or s(0x53, 0xEA)
        }
    }
}

/** Semua babak dalam satu gambar, untuk memeriksa animasinya dari laptop (hanya dipanggil versi debug). */
internal fun lembarPembuka(ctx: android.content.Context): Bitmap {
    val kolom = 6; val w = 270; val h = 600
    val a = AdeganPembuka(KotaPembuka.buka(ctx))
    val hasil = Bitmap.createBitmap(kolom * w, 2 * h, Bitmap.Config.ARGB_8888); val c = Canvas(hasil).apply { drawColor(0xFF000000.toInt()) }
    for (i in 0 until kolom * 2) {
        c.save(); c.translate((i % kolom) * w.toFloat(), (i / kolom) * h.toFloat()); c.clipRect(0, 0, w, h)
        a.gambar(c, w.toFloat(), h.toFloat(), 120f + i * 200f); c.restore()
    }
    return hasil
}

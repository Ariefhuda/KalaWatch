package com.kalawatch.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import java.io.DataInputStream
import kotlin.math.cos
import kotlin.math.sin

/** Kamera 3D sederhana: melihat titik [tx],[ty] dari belakang, dengan "atas" layar searah [arah] (radian dari utara). */
internal class Kamera(
    val tx: Float, val ty: Float, arah: Float, miring: Float, skala: Float,
    private val cx: Float, private val cy: Float, private val fokus: Float,
) {
    private val rx = cos(arah); private val ry = -sin(arah)
    private val ux = sin(arah); private val uy = cos(arah)
    private val sn = sin(miring); private val cs = cos(miring)
    private val jauh = fokus / skala
    /** Yang lebih dekat dari ini tidak digambar, karena bisa berada di belakang kamera. */
    val dekat = jauh * .3f
    val kamX = tx - ux * sn * jauh; val kamY = ty - uy * sn * jauh
    var x = 0f; var y = 0f; var d = 0f

    /** Hasilnya di [x], [y] (piksel) dan [d] (jarak dari kamera). */
    fun proyeksi(px: Float, py: Float, z: Float = 0f): Kamera {
        val dx = px - tx; val dy = py - ty
        val u = dx * rx + dy * ry; val v = dx * ux + dy * uy
        d = jauh + v * sn - z * cs
        x = cx + fokus * u / d; y = cy - fokus * (v * cs + z * sn) / d
        return this
    }
    fun lebar(meter: Float) = meter * fokus / d
}

/**
 * Potongan pusat kota Medan untuk layar pembuka (dibuat alat/buat_peta_pembuka.py dari data OpenStreetMap).
 * Semua segitiganya digambar dalam satu panggilan, jadi tetap mulus di HP lama.
 */
internal class KotaPembuka private constructor(
    /** x, y bergantian, dalam meter. */
    val rute: FloatArray,
    private val tanah: List<Pair<Int, FloatArray>>,
    private val gedung: List<Gedung>,
) {
    private class Gedung(val tinggi: Float, val titik: FloatArray, val atap: ByteArray) { var jarak = 0f }

    private val isi = tanah.sumOf { it.second.size } + gedung.sumOf { it.titik.size * 6 + it.atap.size * 2 }
    private val titik = FloatArray(isi)
    private val warna = IntArray(isi / 2)
    private val urut = gedung.toTypedArray()
    private val kuas = Paint()
    private var n = 0
    private val bx = FloatArray(256); private val by = FloatArray(256); private val ax = FloatArray(256); private val ay = FloatArray(256)

    private fun tambah(x: Float, y: Float, w: Int) { titik[n * 2] = x; titik[n * 2 + 1] = y; warna[n] = w; n++ }

    /** [tegak] 1 = gedung setinggi aslinya, 0 = rata dengan tanah. */
    fun gambar(c: Canvas, k: Kamera, lebar: Float, tinggi: Float, tegak: Float) {
        n = 0
        for ((w, g) in tanah) {
            var i = 0
            while (i < g.size) {
                val awal = n; var ada = true
                for (q in 0 until 3) { k.proyeksi(g[i + q * 2], g[i + q * 2 + 1]); if (k.d < k.dekat) ada = false; tambah(k.x, k.y, w) }
                if (!ada) n = awal
                i += 6
            }
        }
        for (g in urut) g.jarak = k.proyeksi(g.titik[0], g.titik[1]).d
        urut.sortByDescending { it.jarak }
        for (g in urut) gedung(g, k, lebar, tinggi, g.tinggi * tegak)
        if (n > 0) c.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, titik, 0, null, 0, warna, 0, null, 0, 0, kuas)
    }

    private fun gedung(g: Gedung, k: Kamera, lebar: Float, tinggi: Float, z: Float) {
        val m = g.titik.size / 2
        var kiri = Float.MAX_VALUE; var kanan = -Float.MAX_VALUE; var atas = Float.MAX_VALUE; var bawah = -Float.MAX_VALUE
        for (i in 0 until m) {
            k.proyeksi(g.titik[i * 2], g.titik[i * 2 + 1], z); if (k.d < k.dekat) return
            ax[i] = k.x; ay[i] = k.y
            k.proyeksi(g.titik[i * 2], g.titik[i * 2 + 1]); bx[i] = k.x; by[i] = k.y
            kiri = minOf(kiri, k.x); kanan = maxOf(kanan, k.x); atas = minOf(atas, ay[i]); bawah = maxOf(bawah, k.y)
        }
        if (kanan < 0 || kiri > lebar || bawah < 0 || atas > tinggi) return
        if (z > .3f) for (i in 0 until m) {
            val j = (i + 1) % m
            val dx = g.titik[j * 2] - g.titik[i * 2]; val dy = g.titik[j * 2 + 1] - g.titik[i * 2 + 1]
            // Hanya dinding yang menghadap kamera.
            if (dy * (k.kamX - g.titik[i * 2]) - dx * (k.kamY - g.titik[i * 2 + 1]) <= 0) continue
            val w = if (dx * dx > dy * dy) DINDING_A else DINDING_B
            tambah(bx[i], by[i], w); tambah(bx[j], by[j], w); tambah(ax[j], ay[j], w)
            tambah(bx[i], by[i], w); tambah(ax[j], ay[j], w); tambah(ax[i], ay[i], w)
        }
        for (i in g.atap) { val q = i.toInt() and 255; tambah(ax[q], ay[q], ATAP) }
    }

    companion object {
        private const val DINDING_A = 0xFF20263A.toInt()
        private const val DINDING_B = 0xFF2A314A.toInt()
        private const val ATAP = 0xFF3C4462.toInt()
        private val TANAH = intArrayOf(0xFF12281C.toInt(), 0xFF173A66.toInt(), 0xFF3A4158.toInt(), 0xFF66708C.toInt())

        fun buka(ctx: Context): KotaPembuka = DataInputStream(ctx.assets.open("pembuka/kota.bin").use { it.readBytes() }.inputStream()).run {
            fun titik(n: Int) = FloatArray(n * 2) { readShort() / 10f }
            val rute = titik(readShort().toInt())
            val tanah = TANAH.map { it to titik(readInt()) }
            val gedung = List(readShort().toInt()) {
                val t = readShort() / 10f; val m = readUnsignedByte(); val s = readUnsignedByte()
                Gedung(t, titik(m), ByteArray(s * 3).also { b -> readFully(b) })
            }
            KotaPembuka(rute, tanah, gedung)
        }
    }
}

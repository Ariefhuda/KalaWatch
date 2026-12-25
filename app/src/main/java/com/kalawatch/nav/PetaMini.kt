package com.kalawatch.nav

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.kalawatch.geo.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Menggambar peta mini rute untuk layar jam: rute emas, jalan yang sudah dilewati redup,
 * titik belokan berikutnya, dan posisi kamu di tengah. Peta diputar searah jalan (ke atas = arah maju),
 * jadi belokan kanan selalu tampak ke kanan.
 */
object PetaMini {
    private const val EMAS = 0xFFF6C453.toInt()
    private const val REDUP = 0xFF4A4843.toInt()
    private const val SIANG = 0xFFF2F0EA.toInt()
    private const val NILA = 0xFF6C7BFF.toInt()

    /**
     * @param rute titik rute lengkap
     * @param posisi posisi kamu (sudah ditempel ke rute kalau ada)
     * @param arah arah maju dalam derajat dari utara
     * @param belokan titik manuver berikutnya (boleh null)
     * @param radiusMeter jarak dari tengah ke tepi gambar
     */
    fun gambar(
        ukuran: Int,
        rute: List<LatLon>,
        posisi: LatLon,
        arah: Double,
        belokan: LatLon?,
        radiusMeter: Double = 250.0,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(ukuran, ukuran, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val s = ukuran / 2f
        val skala = s / radiusMeter
        val rad = -arah * PI / 180
        val cosA = cos(rad); val sinA = sin(rad)
        val mPerLat = 111_320.0
        val mPerLon = 111_320.0 * cos(posisi.lat * PI / 180)

        fun xy(t: LatLon): Pair<Float, Float> {
            val dx = (t.lon - posisi.lon) * mPerLon
            val dy = (t.lat - posisi.lat) * mPerLat
            val rx = dx * cosA - dy * sinA
            val ry = dx * sinA + dy * cosA
            return (s + rx * skala).toFloat() to (s - ry * skala).toFloat()
        }

        val tebal = max(2f, ukuran / 14f)
        // Cari titik rute terdekat ke posisi untuk memisahkan "sudah lewat" dan "di depan".
        var iDekat = 0
        var dMin = Double.MAX_VALUE
        rute.forEachIndexed { i, t ->
            val d = (t.lat - posisi.lat) * (t.lat - posisi.lat) + (t.lon - posisi.lon) * (t.lon - posisi.lon)
            if (d < dMin) { dMin = d; iDekat = i }
        }
        fun garis(dari: Int, sampai: Int, warna: Int, lebar: Float) {
            if (sampai - dari < 1) return
            val p = Path()
            for (i in dari..sampai) {
                val (x, y) = xy(rute[i])
                if (i == dari) p.moveTo(x, y) else p.lineTo(x, y)
            }
            c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = warna; strokeWidth = lebar
                strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            })
        }
        if (rute.size >= 2) {
            garis(0, min(iDekat + 1, rute.lastIndex), REDUP, tebal * 0.7f)
            garis(iDekat, rute.lastIndex, EMAS, tebal)
        }
        belokan?.let {
            val (x, y) = xy(it)
            c.drawCircle(x, y, tebal * 0.9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NILA })
            c.drawCircle(x, y, tebal * 0.9f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = SIANG; strokeWidth = tebal * 0.25f
            })
        }
        // Posisi kamu: segitiga putih menghadap ke atas.
        val t = ukuran / 7f
        val panah = Path().apply {
            moveTo(s, s - t); lineTo(s + t * 0.7f, s + t * 0.75f); lineTo(s, s + t * 0.35f); lineTo(s - t * 0.7f, s + t * 0.75f); close()
        }
        c.drawPath(panah, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SIANG })
        c.drawPath(panah, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = Color.BLACK; strokeWidth = max(1f, ukuran / 60f)
        })
        return bmp
    }

    /** Rute contoh berbentuk L di sekitar sebuah titik, untuk tombol tes. */
    fun contoh(pusat: LatLon): Triple<List<LatLon>, LatLon, LatLon> {
        val dLat = 1 / 111_320.0
        val dLon = 1 / (111_320.0 * cos(pusat.lat * PI / 180))
        val rute = listOf(
            LatLon(pusat.lat - 200 * dLat, pusat.lon),
            pusat,
            LatLon(pusat.lat + 120 * dLat, pusat.lon),
            LatLon(pusat.lat + 120 * dLat, pusat.lon + 180 * dLon),
            LatLon(pusat.lat + 260 * dLat, pusat.lon + 180 * dLon),
        )
        return Triple(rute, pusat, rute[2])
    }
}

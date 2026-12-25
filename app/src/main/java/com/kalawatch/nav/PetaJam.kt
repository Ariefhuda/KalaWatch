package com.kalawatch.nav

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import com.kalawatch.geo.LatLon
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.snapshotter.MapSnapshotter
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Gambar layar penuh untuk watchface navigasi (390×450): peta jalan sungguhan diputar searah jalan,
 * rute emas, posisi kamu agak ke bawah (supaya yang di depan lebih banyak terlihat), bagian atas
 * digelapkan untuk jam digital, dan petunjuk belokan di bawah.
 */
object PetaJam {
    const val W = 390
    const val H = 450
    private const val MIRING = 55.0
    /** Saat merekam, kamera lebih jauh dan posisi di tengah supaya jejak di belakang ikut terlihat. */
    private val Isi.zoom get() = if (jejak) 15.7 else 16.5
    /** Harus sama dengan letak denyut di cetakan: 288 px untuk navigasi, 225 px untuk rekam. */
    private val Isi.posisiY get() = if (jejak) 0.5f else 0.64f

    private const val EMAS = 0xFFF6C453.toInt()
    private const val SIANG = 0xFFF2F0EA.toInt()
    private const val REDUP = 0xFFA9A59B.toInt()
    private const val NILA = 0xFF6C7BFF.toInt()

    data class Isi(
        val rute: List<LatLon>,
        val posisi: LatLon,
        val arah: Double,
        val belokan: LatLon?,
        val panah: String,
        val jarak: String,
        val keterangan: String,
        /** true = [rute] adalah jejak yang sudah ditempuh (rekam olahraga), bukan rute yang akan dilalui. */
        val jejak: Boolean = false,
    )

    /**
     * Gaya khusus layar jam: sedikit warna rata, jalan kontras tinggi, gedung 3D, tanpa label.
     * Rute ikut digambar MapLibre supaya perspektifnya benar dan tertutup gedung.
     * Data: OpenStreetMap lewat OpenFreeMap (skema OpenMapTiles).
     */
    private fun gaya(isi: Isi): String {
        var iDekat = 0; var dMin = Double.MAX_VALUE
        isi.rute.forEachIndexed { i, t ->
            val d = (t.lat - isi.posisi.lat).let { it * it } + (t.lon - isi.posisi.lon).let { it * it }
            if (d < dMin) { dMin = d; iDekat = i }
        }
        fun garis(l: List<LatLon>) = if (l.size < 2) """{"type":"FeatureCollection","features":[]}""" else
            """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[${l.joinToString(",") { "[${it.lon},${it.lat}]" }}]}}"""
        val lewat = garis(if (isi.jejak) emptyList() else isi.rute.take(iDekat + 1) + isi.posisi)
        val depan = garis(if (isi.jejak) isi.rute + isi.posisi else listOf(isi.posisi) + isi.rute.drop(iDekat + 1))
        fun jalan(id: String, kelas: String, warna: String, lebar: Int) =
            """{"id":"$id","type":"line","source":"o","source-layer":"transportation","filter":["in","class",$kelas],"layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"$warna","line-width":$lebar}}"""
        fun rute(id: String, sumber: String, warna: String, lebar: Int) =
            """{"id":"$id","type":"line","source":"$sumber","layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"$warna","line-width":$lebar}}"""
        val lapisan = listOf(
            """{"id":"latar","type":"background","paint":{"background-color":"#0B0D14"}}""",
            """{"id":"hijau","type":"fill","source":"o","source-layer":"landcover","paint":{"fill-color":"#10241B","fill-antialias":false}}""",
            """{"id":"taman","type":"fill","source":"o","source-layer":"park","paint":{"fill-color":"#10241B","fill-antialias":false}}""",
            """{"id":"air","type":"fill","source":"o","source-layer":"water","paint":{"fill-color":"#14305C","fill-antialias":false}}""",
            """{"id":"sungai","type":"line","source":"o","source-layer":"waterway","paint":{"line-color":"#14305C","line-width":6}}""",
            jalan("kecil", "\"path\",\"track\",\"service\"", "#343B4E", 4),
            jalan("sedang", "\"minor\",\"tertiary\"", "#6A738C", 11),
            jalan("besar", "\"secondary\",\"primary\",\"trunk\",\"motorway\"", "#98A1B8", 17),
            rute("r-lewat", "lewat", "#6B5A32", 10),
            rute("r-tepi", "depan", "#000000", 19),
            rute("r-depan", "depan", "#F6C453", 13),
            """{"id":"gedung","type":"fill-extrusion","source":"o","source-layer":"building","minzoom":13,"paint":{"fill-extrusion-color":"#262C3E","fill-extrusion-base":["coalesce",["get","render_min_height"],0],"fill-extrusion-height":["coalesce",["get","render_height"],6],"fill-extrusion-opacity":1}}""",
        )
        return """{"version":8,"sources":{"o":{"type":"vector","url":"https://tiles.openfreemap.org/planet"},"lewat":{"type":"geojson","data":$lewat},"depan":{"type":"geojson","data":$depan}},"layers":[${lapisan.joinToString(",")}]}"""
    }

    /** Mengembalikan gambar; kalau peta jalan gagal dimuat (tanpa internet), rute digambar di latar hitam. */
    suspend fun gambar(ctx: Context, isi: Isi): Bitmap {
        val dasar = withTimeoutOrNull(15_000) { peta(ctx, isi) }
        val bmp = dasar?.first?.copy(Bitmap.Config.ARGB_8888, true)
            ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLACK) }
        val keXy: (LatLon) -> PointF = dasar?.second ?: proyeksiSendiri(isi)
        hias(Canvas(bmp), isi, keXy, rutePerlu = dasar == null)
        return bmp
    }

    /** Titik pusat kamera digeser ke depan supaya posisi kamu tampil di posisiY. */
    private fun pusatKamera(isi: Isi): LatLng {
        val mPerPx = 78_271.517 * cos(isi.posisi.lat * PI / 180) / 2.0.pow(isi.zoom)
        // Perspektif MapLibre: kamera berjarak 1,5 x tinggi layar dari pusat, lalu dimiringkan.
        val y = (isi.posisiY - 0.5) * H; val k = 1.5 * H; val m = MIRING * PI / 180
        val maju = k * y / (k * cos(m) + y * sin(m)) * mPerPx
        val a = isi.arah * PI / 180
        val dLat = maju * cos(a) / 111_320.0
        val dLon = maju * sin(a) / (111_320.0 * cos(isi.posisi.lat * PI / 180))
        return LatLng(isi.posisi.lat + dLat, isi.posisi.lon + dLon)
    }

    private suspend fun peta(ctx: Context, isi: Isi): Pair<Bitmap, (LatLon) -> PointF>? =
        suspendCancellableCoroutine { lanjut ->
            Handler(Looper.getMainLooper()).post {
                try {
                    MapLibre.getInstance(ctx.applicationContext)
                    val opsi = MapSnapshotter.Options(W, H)
                        .withStyleJson(gaya(isi))
                        .withPixelRatio(1f)
                        .withLogo(false)
                        .withAttribution(false)
                        .withCameraPosition(
                            CameraPosition.Builder().target(pusatKamera(isi)).zoom(isi.zoom).bearing(isi.arah).tilt(MIRING).build()
                        )
                    val s = MapSnapshotter(ctx.applicationContext, opsi)
                    lanjut.invokeOnCancellation { Handler(Looper.getMainLooper()).post { s.cancel() } }
                    s.start({ snap ->
                        val b = snap.bitmap
                        if (lanjut.isActive) lanjut.resume(b to { t: LatLon -> snap.pixelForLatLng(LatLng(t.lat, t.lon)) })
                    }, { _ -> if (lanjut.isActive) lanjut.resume(null) })
                } catch (e: Exception) {
                    if (lanjut.isActive) lanjut.resume(null)
                }
            }
        }

    private fun proyeksiSendiri(isi: Isi): (LatLon) -> PointF {
        val mPerPx = 78_271.517 * cos(isi.posisi.lat * PI / 180) / 2.0.pow(isi.zoom)
        val rad = -isi.arah * PI / 180
        val c = cos(rad); val s = sin(rad)
        return { t ->
            val dx = (t.lon - isi.posisi.lon) * 111_320.0 * cos(isi.posisi.lat * PI / 180)
            val dy = (t.lat - isi.posisi.lat) * 111_320.0
            val rx = dx * c - dy * s
            val ry = dx * s + dy * c
            PointF((W / 2 + rx / mPerPx).toFloat(), (H * isi.posisiY - ry / mPerPx).toFloat())
        }
    }

    private fun hias(c: Canvas, isi: Isi, xy: (LatLon) -> PointF, rutePerlu: Boolean) {
        val aa = Paint.ANTI_ALIAS_FLAG
        // Rute: bagian yang sudah lewat redup, yang di depan emas dengan garis tepi hitam.
        var iDekat = 0; var dMin = Double.MAX_VALUE
        isi.rute.forEachIndexed { i, t ->
            val d = (t.lat - isi.posisi.lat).let { it * it } + (t.lon - isi.posisi.lon).let { it * it }
            if (d < dMin) { dMin = d; iDekat = i }
        }
        fun jalur(dari: Int, sampai: Int): Path = Path().apply {
            for (i in dari..sampai) { val p = xy(isi.rute[i]); if (i == dari) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        }
        fun garis(w: Float, warna: Int) = Paint(aa).apply {
            style = Paint.Style.STROKE; strokeWidth = w; color = warna; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        if (rutePerlu && isi.rute.size >= 2) {
            val depan = jalur(if (isi.jejak) 0 else iDekat, isi.rute.lastIndex)
            if (iDekat > 0 && !isi.jejak) c.drawPath(jalur(0, iDekat), garis(9f, 0xFF5A574F.toInt()))
            c.drawPath(depan, garis(17f, Color.BLACK))
            c.drawPath(depan, garis(11f, EMAS))
        }
        isi.belokan?.let {
            val p = xy(it)
            c.drawCircle(p.x, p.y, 11f, Paint(aa).apply { color = NILA })
            c.drawCircle(p.x, p.y, 11f, garis(3.5f, SIANG))
        }
        // Posisi kamu.
        xy(isi.posisi).let { if (kotlin.math.hypot(it.x - W / 2f, it.y - H * isi.posisiY) > 4f) com.kalawatch.link.Jam.log("Posisi di peta jam meleset: ${it.x.toInt()},${it.y.toInt()}") }
        val px = W / 2f; val py = H * isi.posisiY; val t = if (isi.jejak) 19f else 24f
        val panah = Path().apply {
            moveTo(px, py - t); lineTo(px + t * 0.72f, py + t * 0.8f); lineTo(px, py + t * 0.38f); lineTo(px - t * 0.72f, py + t * 0.8f); close()
        }
        c.drawPath(panah, Paint(aa).apply { color = SIANG })
        c.drawPath(panah, garis(3f, Color.BLACK))

        // Panel atas (jam digital di y 24-96) dan bawah berwarna rata: tajam di layar kecil dan hemat ukuran.
        val panel = Paint(aa).apply { color = 0xFF05060A.toInt() }
        c.drawRoundRect(95f, 14f, 295f, 106f, 30f, 30f, panel)
        c.drawRoundRect(12f, H - 116f, W - 12f, H - 12f, 34f, 34f, panel)
        val x = if (isi.panah.isEmpty()) 34f else 120f
        if (isi.panah.isNotEmpty()) {
            c.drawRoundRect(24f, H - 104f, 104f, H - 24f, 26f, 26f, Paint(aa).apply { color = EMAS })
            panahBelok(c, isi.panah, 64f, H - 64f)
        }
        val tebal = Typeface.create("sans-serif-medium", Typeface.BOLD)
        val pJarak = Paint(aa).apply { color = SIANG; textSize = 44f; typeface = tebal }
        val pKet = Paint(aa).apply { color = REDUP; textSize = 23f }
        c.drawText(isi.jarak, x, H - 62f, pJarak)
        c.drawText(potong(isi.keterangan, pKet, W - x - 34f), x, H - 32f, pKet)
    }

    private fun panahBelok(c: Canvas, panah: String, x: Float, y: Float) {
        val hitam = 0xFF14110A.toInt()
        val sudut = when (panah.replace("\uFE0F", "")) {
            "⬆", "↑" -> 0f; "↗" -> 45f; "➡", "→" -> 90f; "↘" -> 135f
            "↖" -> -45f; "⬅", "←" -> -90f; "↙" -> -135f; "↩", "↪", "⬇" -> 180f
            else -> null
        }
        if (sudut == null) {
            c.drawText(panah.take(2), x, y + 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hitam; textSize = 40f; textAlign = Paint.Align.CENTER })
            return
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hitam; style = Paint.Style.STROKE; strokeWidth = 9f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        c.save(); c.rotate(sudut, x, y)
        c.drawPath(Path().apply { moveTo(x, y + 23f); lineTo(x, y - 23f); moveTo(x - 17f, y - 6f); lineTo(x, y - 23f); lineTo(x + 17f, y - 6f) }, p)
        c.restore()
    }

    private fun potong(s: String, p: Paint, maks: Float): String {
        if (p.measureText(s) <= maks) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > maks) t = t.dropLast(1)
        return "$t…"
    }
}

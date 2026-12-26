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
    /** Saat merekam, kamera lebih jauh dan posisi di tengah supaya jejak di belakang ikut terlihat. */
    private val Isi.zoom get() = if (jejak) 15.7 else if (belokan == null) {
        // Peta dibuka tanpa navigasi: dekat saat diam atau jalan kaki, menjauh saat berkendara.
        if (kecepatan < 3) 17.2 else if (kecepatan < 9) 16.6 else 16.0
    } else when (belokan?.let { com.kalawatch.geo.jarak(posisi, it) } ?: 1e9) {
        // Mendekat menjelang belokan, menjauh di jalan lurus.
        in 0.0..120.0 -> 17.0
        in 120.0..450.0 -> 16.5
        else -> 15.9
    }
    /** Agak ke bawah untuk navigasi, di tengah untuk rekam. */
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
        /** Meter per detik; menentukan seberapa jauh panah meluncur sebelum peta berikutnya datang. */
        val kecepatan: Double = 0.0,
        /** Saat posisi dicatat GPS (elapsedRealtime, ms); 0 = tidak diketahui. */
        val waktu: Long = 0,
        val meterKeBelokan: Double? = null,
        val tujuan: LatLon? = null,
        /** Bagian rute di depan yang macet, digambar merah. */
        val macet: List<List<LatLon>> = emptyList(),
    ) {
        val bergerak get() = kecepatan > 0.7
    }

    /**
     * Gaya khusus layar jam: sedikit warna rata, jalan kontras tinggi, gedung 3D, tanpa label.
     * Rute ikut digambar MapLibre supaya perspektifnya benar dan tertutup gedung.
     * Data: OpenStreetMap lewat OpenFreeMap (skema OpenMapTiles).
     */
    private fun gaya(isi: Isi, rinci: Int): String {
        val (sudah, belum) = belah(isi)
        fun garis(l: List<LatLon>) = if (l.size < 2) """{"type":"FeatureCollection","features":[]}""" else
            """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[${l.joinToString(",") { "[${it.lon},${it.lat}]" }}]}}"""
        val lewat = garis(sudah)
        val depan = garis(belum)
        val merah = """{"type":"FeatureCollection","features":[${isi.macet.filter { it.size >= 2 }.joinToString(",") { garis(it) }}]}"""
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
            jalan("besar", "\"secondary\",\"primary\",\"trunk\",\"motorway\"", "#6A738C", 17),
            rute("r-lewat", "lewat", "#6B5A32", 10),
            rute("r-tepi", "depan", "#000000", 19),
            rute("r-depan", "depan", "#F6C453", 13),
            rute("r-macet", "macet", "#FF3B4E", 13),
            """{"id":"gedung","type":"fill-extrusion","source":"o","source-layer":"building","minzoom":13,"layout":{"visibility":"${if (rinci == RINCI_TERAKHIR) "none" else "visible"}"},"paint":{"fill-extrusion-color":"#262C3E","fill-extrusion-base":["coalesce",["get","render_min_height"],0],"fill-extrusion-height":["coalesce",["get","render_height"],6],"fill-extrusion-opacity":1}}""",
        )
        return """{"version":8,"sources":{"o":{"type":"vector","url":"https://tiles.openfreemap.org/planet"},"lewat":{"type":"geojson","data":$lewat},"depan":{"type":"geojson","data":$depan},"macet":{"type":"geojson","data":$merah}},"layers":[${lapisan.joinToString(",")}]}"""
    }

    /**
     * Tingkat kerincian: tambahan zoom dan kemiringan kamera. Kampung padat terlalu rumit untuk file sekecil itu,
     * jadi kameranya mendekat dan menunduk, bukan gedungnya yang dibuang. Tingkat terakhir tanpa gedung.
     */
    private val KAMERA = arrayOf(0.0 to 55.0, 0.3 to 52.0, 0.6 to 49.0, 0.9 to 46.0, 1.2 to 43.0, 1.5 to 40.0, 0.0 to 55.0)
    val RINCI_TERAKHIR = KAMERA.lastIndex
    private fun Isi.zoomDi(rinci: Int) = (zoom + KAMERA[rinci].first).coerceAtMost(18.4)

    /** Mengembalikan gambar; kalau peta jalan gagal dimuat (tanpa internet), rute digambar di latar hitam. */
    suspend fun gambar(ctx: Context, isi: Isi): Bitmap = gambarHidup(ctx, isi).first

    /** Gambar peta dan letak panah di tiap bingkai animasi. [luncur] true = panah tidak ikut digambar di petanya. */
    suspend fun gambarHidup(ctx: Context, isi: Isi, luncur: Boolean = false, rinci: Int = 0): Pair<Bitmap, List<Pair<Int, Int>>> {
        val dasar = withTimeoutOrNull(15_000) { peta(ctx, isi, rinci) }
        val bmp = dasar?.first?.copy(Bitmap.Config.ARGB_8888, true)
            ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLACK) }
        val keXy: (LatLon) -> PointF = dasar?.second ?: proyeksiSendiri(isi)
        hias(Canvas(bmp), isi, keXy, rutePerlu = dasar == null, panahDiam = !luncur)
        return bmp to titikLuncur(isi).map { t -> keXy(t).let { it.x.toInt() to it.y.toInt() } }
    }

    /** Potongan melebar dua kali lebih tajam untuk notifikasi HP, tanpa panel dan tulisan. Null kalau peta jalan tidak bisa dimuat. */
    suspend fun gambarLebar(ctx: Context, isi: Isi): Bitmap? {
        val skala = 2
        val (peta, xy) = withTimeoutOrNull(15_000) { peta(ctx, isi, 0, skala) } ?: return null
        val b = peta.copy(Bitmap.Config.ARGB_8888, true)
        hias(Canvas(b).apply { scale(skala.toFloat(), skala.toFloat()) }, isi, { t -> xy(t).let { PointF(it.x / skala, it.y / skala) } }, rutePerlu = false, panel = false)
        val atas = (H * isi.posisiY - W * 0.31f).toInt().coerceIn(0, H - W / 2)
        return Bitmap.createBitmap(b, 0, atas * skala, W * skala, W / 2 * skala)
    }

    /**
     * Posisi yang diperkirakan [detik] kemudian. Membuat dan mengirim peta makan waktu, jadi yang digambar adalah
     * tempat kamu saat petanya tampil, bukan saat mulai dibuat. Tidak pernah melewati belokan berikutnya.
     */
    fun majukan(isi: Isi, detik: Double): Isi {
        if (!isi.bergerak || detik <= 0) return isi
        val meter = minOf(isi.kecepatan * detik, isi.meterKeBelokan ?: Double.MAX_VALUE)
        if (isi.jejak) {
            val p = com.kalawatch.geo.geser(isi.posisi, isi.arah, meter)
            return isi.copy(rute = isi.rute + isi.posisi, posisi = p)
        }
        // Tanpa rute (peta dibuka tanpa tujuan): lurus ke arah gerak.
        if (isi.rute.size < 2) return isi.copy(posisi = com.kalawatch.geo.geser(isi.posisi, isi.arah, meter))
        val (p, arah) = susuri(isi, ruasTerdekat(isi), meter)
        val sisa = isi.meterKeBelokan?.minus(meter)
        return isi.copy(posisi = p, arah = arah ?: isi.arah, meterKeBelokan = sisa, jarak = sisa?.let { com.kalawatch.geo.formatJarak(it) } ?: isi.jarak)
    }

    /** Titik sejauh [meter] di depan sepanjang rute, dan arah ruasnya. */
    private fun susuri(isi: Isi, ruas: Int, meter: Double): Pair<LatLon, Double?> {
        var sisa = meter; var p = isi.posisi; var arah: Double? = null
        if (ruas < 0) return p to null
        for (k in ruas + 1..isi.rute.lastIndex) {
            val d = com.kalawatch.geo.jarak(p, isi.rute[k])
            if (d > 0.5) arah = com.kalawatch.geo.arah(p, isi.rute[k])
            if (sisa <= d) return com.kalawatch.geo.geser(p, arah ?: isi.arah, sisa) to arah
            sisa -= d; p = isi.rute[k]
        }
        return p to arah
    }

    /** Posisi yang diperkirakan di tiap bingkai: menyusuri rute, atau lurus ke arah gerak saat merekam. */
    fun titikLuncur(isi: Isi): List<LatLon> {
        val v = if (isi.bergerak) isi.kecepatan else 0.0
        val i = if (isi.jejak) -1 else ruasTerdekat(isi)
        return List(com.kalawatch.link.WatchfacePeta.BINGKAI) { b ->
            val maju = v * b * com.kalawatch.link.WatchfacePeta.DETIK_BINGKAI
            if (i < 0) com.kalawatch.geo.geser(isi.posisi, isi.arah, maju) else susuri(isi, i, maju).first
        }
    }

    /** Ruas rute tempat posisi berada. Titik terdekat saja tidak cukup: bisa jadi titiknya sudah lewat atau belum. */
    private fun ruasTerdekat(isi: Isi): Int =
        (0 until isi.rute.lastIndex).minByOrNull { com.kalawatch.geo.jarak(com.kalawatch.geo.proyeksi(isi.posisi, isi.rute[it], isi.rute[it + 1]).titik, isi.posisi) } ?: -1

    /** Rute yang sudah dan belum dilewati, dibelah tepat di posisimu. Dibelah di titik terdekat akan memotong sudut belokan. */
    internal fun belah(isi: Isi): Pair<List<LatLon>, List<LatLon>> {
        if (isi.jejak) return emptyList<LatLon>() to isi.rute + isi.posisi
        if (isi.rute.size < 2) return emptyList<LatLon>() to emptyList()
        val r = ruasTerdekat(isi)
        return isi.rute.take(r + 1) + isi.posisi to listOf(isi.posisi) + isi.rute.drop(r + 1)
    }

    /** Titik pusat kamera digeser ke depan supaya posisi kamu tampil di posisiY. */
    private fun pusatKamera(isi: Isi, rinci: Int): LatLng {
        val mPerPx = 78_271.517 * cos(isi.posisi.lat * PI / 180) / 2.0.pow(isi.zoomDi(rinci))
        // Perspektif MapLibre: kamera berjarak 1,5 x tinggi layar dari pusat, lalu dimiringkan.
        val y = (isi.posisiY - 0.5) * H; val k = 1.5 * H; val m = KAMERA[rinci].second * PI / 180
        val maju = k * y / (k * cos(m) + y * sin(m)) * mPerPx
        val a = isi.arah * PI / 180
        val dLat = maju * cos(a) / 111_320.0
        val dLon = maju * sin(a) / (111_320.0 * cos(isi.posisi.lat * PI / 180))
        return LatLng(isi.posisi.lat + dLat, isi.posisi.lon + dLon)
    }

    private suspend fun peta(ctx: Context, isi: Isi, rinci: Int, skala: Int = 1): Pair<Bitmap, (LatLon) -> PointF>? =
        suspendCancellableCoroutine { lanjut ->
            Handler(Looper.getMainLooper()).post {
                try {
                    MapLibre.getInstance(ctx.applicationContext)
                    val opsi = MapSnapshotter.Options(W, H)
                        .withStyleJson(gaya(isi, rinci))
                        .withPixelRatio(skala.toFloat())
                        .withLogo(false)
                        .withAttribution(false)
                        .withCameraPosition(
                            CameraPosition.Builder().target(pusatKamera(isi, rinci)).zoom(isi.zoomDi(rinci)).bearing(isi.arah).tilt(KAMERA[rinci].second).build()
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

    private fun hias(c: Canvas, isi: Isi, xy: (LatLon) -> PointF, rutePerlu: Boolean, panahDiam: Boolean = true, panel: Boolean = true) {
        val aa = Paint.ANTI_ALIAS_FLAG
        // Rute: bagian yang sudah lewat redup, yang di depan emas dengan garis tepi hitam.
        fun jalur(l: List<LatLon>): Path = Path().apply { l.forEachIndexed { i, t -> val p = xy(t); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        fun garis(w: Float, warna: Int) = Paint(aa).apply {
            style = Paint.Style.STROKE; strokeWidth = w; color = warna; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        if (rutePerlu && isi.rute.size >= 2) {
            val (sudah, belum) = belah(isi)
            val depan = jalur(belum)
            if (sudah.isNotEmpty()) c.drawPath(jalur(sudah), garis(9f, 0xFF5A574F.toInt()))
            c.drawPath(depan, garis(17f, Color.BLACK))
            c.drawPath(depan, garis(11f, EMAS))
            isi.macet.forEach { c.drawPath(jalur(it), garis(11f, 0xFFFF3B4E.toInt())) }
        }
        isi.belokan?.let {
            val p = xy(it)
            // Tanda belokan tidak boleh berada di jalur panah; di jarak dekat panel di bawah sudah cukup memberi tahu.
            val bebas = titikLuncur(isi).all { t -> xy(t).let { q -> kotlin.math.hypot(q.x - p.x, q.y - p.y) > 44f } }
            if (bebas) { c.drawCircle(p.x, p.y, 13f, Paint(aa).apply { color = Color.BLACK }); c.drawCircle(p.x, p.y, 9f, Paint(aa).apply { color = NILA }) }
        }
        isi.tujuan?.let { tandaTujuan(c, isi, it, xy(it)) }
        // Posisi kamu.
        xy(isi.posisi).let { if (kotlin.math.hypot(it.x - W / 2f, it.y - H * isi.posisiY) > 4f) com.kalawatch.link.Jam.log("Posisi di peta jam meleset: ${it.x.toInt()},${it.y.toInt()}") }
        val px = W / 2f; val py = H * isi.posisiY; val t = if (isi.jejak) 19f else 24f
        if (panahDiam) {
        val panah = Path().apply {
            moveTo(px, py - t); lineTo(px + t * 0.72f, py + t * 0.8f); lineTo(px, py + t * 0.38f); lineTo(px - t * 0.72f, py + t * 0.8f); close()
        }
        c.drawPath(panah, Paint(aa).apply { color = SIANG })
        c.drawPath(panah, garis(3f, Color.BLACK))
        }

        if (!panel) return
        // Panel atas (jam digital di y 21-77) dan bawah berwarna rata: tajam di layar kecil dan hemat ukuran.
        val latar = Paint(aa).apply { color = 0xFF05060A.toInt() }
        c.drawRoundRect(114f, 12f, 276f, 86f, 26f, 26f, latar)
        c.drawRoundRect(12f, H - 116f, W - 12f, H - 12f, 34f, 34f, latar)
        val x = if (isi.panah.isEmpty()) 34f else 120f
        if (isi.panah.isNotEmpty()) {
            c.drawRoundRect(24f, H - 104f, 104f, H - 24f, 26f, 26f, Paint(aa).apply { color = EMAS })
            panahBelok(c, isi.panah, 64f, H - 64f)
        }
        val tebal = Typeface.create("sans-serif-medium", Typeface.BOLD)
        val pJarak = Paint(aa).apply { color = SIANG; textSize = 44f; typeface = tebal }
        val pKet = Paint(aa).apply { color = REDUP; textSize = 23f }
        val lebar = W - x - 34f
        muat(isi.jarak, pJarak, lebar, 30f); muat(isi.keterangan, pKet, lebar, 19f)
        c.drawText(potong(isi.jarak, pJarak, lebar), x, H - 62f, pJarak)
        c.drawText(potong(isi.keterangan, pKet, lebar), x, H - 32f, pKet)
    }

    /** Pin di tempat tujuan. Kalau tujuannya di luar layar, penunjuk arahnya menempel di tepi peta. */
    private fun tandaTujuan(c: Canvas, isi: Isi, t: LatLon, p: PointF) {
        val nila = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NILA }
        val hitam = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val putih = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SIANG }
        val beda = Math.toRadians(com.kalawatch.geo.arah(isi.posisi, t) - isi.arah)
        val jauh = com.kalawatch.geo.jarak(isi.posisi, t)
        if ((cos(beda) > 0 || jauh < 40) && p.x in 26f..W - 26f && p.y in 134f..H - 122f) {
            fun pin(r: Float, k: Paint) {
                c.drawCircle(p.x, p.y - 27f, r, k)
                c.drawPath(Path().apply { moveTo(p.x - r * .8f, p.y - 20f); lineTo(p.x + r * .8f, p.y - 20f); lineTo(p.x, p.y + r - 15f); close() }, k)
            }
            pin(20f, hitam); pin(16f, nila); c.drawCircle(p.x, p.y - 27f, 6f, putih)
            return
        }
        // Garis dari posisimu ke arah tujuan dipotong tepi peta (di bawah jam digital, di atas panel).
        val px = W / 2f; val py = H * isi.posisiY
        val dx = sin(beda).toFloat(); val dy = -cos(beda).toFloat()
        val kx = if (dx > 0) (W - 24f - px) / dx else if (dx < 0) (24f - px) / dx else Float.MAX_VALUE
        val ky = if (dy > 0) (H - 140f - py) / dy else if (dy < 0) (108f - py) / dy else Float.MAX_VALUE
        val k = minOf(kx, ky); var x = px + dx * k; val y = py + dy * k
        // Tujuan di belakang: jangan menutupi panah posisimu.
        if (y > py - 60f && kotlin.math.abs(x - px) < 64f) x = px + if (dx >= 0) 64f else -64f
        c.save(); c.rotate(Math.toDegrees(beda).toFloat(), x, y)
        fun tetes(r: Float, u: Float, k: Paint) { c.drawCircle(x, y, r, k); c.drawPath(Path().apply { moveTo(x - r * .8f, y - r * .55f); lineTo(x, y - u); lineTo(x + r * .8f, y - r * .55f); close() }, k) }
        tetes(18f, 29f, hitam); tetes(14f, 23f, nila); c.drawCircle(x, y, 5f, putih)
        c.restore()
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

    /** Huruf dikecilkan dulu sampai [min]; dipotong hanya kalau masih tidak muat. */
    private fun muat(s: String, p: Paint, lebar: Float, min: Float) { while (p.textSize > min && p.measureText(s) > lebar) p.textSize -= 1f }

    private fun potong(s: String, p: Paint, maks: Float): String {
        if (p.measureText(s) <= maks) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > maks) t = t.dropLast(1)
        return "$t…"
    }
}

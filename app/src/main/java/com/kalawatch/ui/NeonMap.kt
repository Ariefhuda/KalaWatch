package com.kalawatch.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kalawatch.data.Rute
import com.kalawatch.geo.LatLon
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Pengendali kamera: ikuti posisi atau lihat seluruh rute. */
@Stable
class KendaliPeta {
    internal var map by mutableStateOf<MapLibreMap?>(null)
    var mengikuti by mutableStateOf(true)
        internal set

    /** Titik peta di tengah layar. */
    fun tengah(): LatLon? = map?.let { m -> m.projection.fromScreenLocation(android.graphics.PointF(m.width / 2f, m.height / 2f)).let { LatLon(it.latitude, it.longitude) } }

    /** true = peta miring dan berputar searah hadapmu, false = utara di atas. */
    var searah by mutableStateOf(false)

    fun ikuti() {
        mengikuti = true
    }

    /** Tombol posisi: pertama kembali ke posisimu, ditekan lagi berganti cara pandang. */
    fun tekanPusat() { if (mengikuti) searah = !searah else mengikuti = true }

    fun lihatRute(rute: Rute, bawahPx: Int, atasPx: Int = 420, sampingPx: Int = 140) {
        val m = map ?: return
        mengikuti = false
        if (rute.titik.size < 2) return
        val b = LatLngBounds.Builder().apply { rute.titik.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        // Dilihat tegak lurus: batas rute meleset kalau peta masih miring.
        val k = m.getCameraForLatLngBounds(b, intArrayOf(sampingPx, atasPx, sampingPx, bawahPx), 0.0, 0.0) ?: return
        m.animateCamera(CameraUpdateFactory.newCameraPosition(k), 900)
    }
}

/** Tampilan peta yang dipilih pengguna. [macet] = kunci TomTom, null kalau dimatikan. */
data class Lapisan(val terang: Boolean = false, val gedung: Boolean = true, val macet: String? = null)

/**
 * Peta gelap bergaya neon dari OpenStreetMap (ubin gratis openfreemap.org, tanpa kunci).
 * Rute digambar sebagai garis cahaya biru, posisi sebagai panah yang berputar mengikuti arah.
 */
@Composable
fun NeonMap(
    kendali: KendaliPeta,
    posisi: LatLon?,
    arah: Float,
    rute: Rute?,
    tujuan: LatLon?,
    manuver: LatLon?,
    navigasi: Boolean,
    modifier: Modifier = Modifier,
    tempatDalam: suspend (Double, Double, Double, Double) -> List<com.kalawatch.data.Tempat> = { _, _, _, _ -> emptyList() },
    onTempat: (com.kalawatch.data.Tempat) -> Unit = {},
    lapisan: Lapisan = Lapisan(),
    akurasi: Float? = null,
    zoomNavigasi: Double = 17.3,
    macet: List<List<LatLon>> = emptyList(),
    onTekanLama: (LatLon) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val kepadatan = LocalDensity.current.density
    val tekanLama by rememberUpdatedState(onTekanLama)
    var style by remember { mutableStateOf<Style?>(null) }
    val ketukTempat by rememberUpdatedState(onTempat)
    val tempat = remember { arrayOf(emptyList<com.kalawatch.data.Tempat>()) }
    var bingkai by remember { mutableStateOf<org.maplibre.android.geometry.LatLngBounds?>(null) }

    val mapView = remember {
        MapLibre.getInstance(context)
        val opsi = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .camera(CameraPosition.Builder().target(LatLng(-2.5, 118.0)).zoom(4.0).build())
            // Sumber peta ditulis sendiri di atas panel (BarisPeta).
            .attributionEnabled(false)
            .logoEnabled(false)
            .compassEnabled(false)
        MapView(context, opsi).apply { onCreate(null) }
    }

    DisposableEffect(lifecycle, mapView) {
        val pengamat = LifecycleEventObserver { _, e ->
            when (e) {
                // Saat mengambang, activity dijeda tapi petanya masih terlihat. Jadi peta baru dijeda di ON_STOP.
                Lifecycle.Event.ON_START -> { mapView.onStart(); mapView.onResume() }
                Lifecycle.Event.ON_STOP -> { mapView.onPause(); mapView.onStop() }
                else -> Unit
            }
        }
        lifecycle.addObserver(pengamat)
        onDispose {
            lifecycle.removeObserver(pengamat)
            kendali.map = null
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            map.setMinZoomPreference(3.0)
            map.setMaxZoomPreference(19.5)
            map.addOnCameraMoveStartedListener { alasan ->
                if (alasan == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) kendali.mengikuti = false
            }
            map.addOnCameraIdleListener { bingkai = if (map.cameraPosition.zoom >= 15.5) map.projection.visibleRegion.latLngBounds else null }
            map.addOnMapClickListener { t ->
                val p = map.projection.toScreenLocation(t); val r = 22 * kepadatan
                val f = map.queryRenderedFeatures(android.graphics.RectF(p.x - r, p.y - r, p.x + r, p.y + r), LAPIS_TEMPAT).firstOrNull()
                val x = f?.getNumberProperty("i")?.toInt()?.let { tempat[0].getOrNull(it) }
                if (x != null) ketukTempat(x)
                x != null
            }
            map.addOnMapLongClickListener { t ->
                tekanLama(LatLon(t.latitude, t.longitude))
                true
            }
            kendali.map = map
        }
    }

    LaunchedEffect(kendali.map, lapisan.terang) {
        val m = kendali.map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(if (lapisan.terang) GAYA_TERANG else GAYA)) { s ->
            if (!lapisan.terang) warnai(s)
            tambahLapisan(s, kepadatan, lapisan.terang)
            style = s
        }
    }

    LaunchedEffect(style, lapisan.gedung, lapisan.macet) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        s.getLayer("jn-gedung")?.setProperties(PropertyFactory.visibility(if (lapisan.gedung) Property.VISIBLE else Property.NONE))
        s.removeLayer("jn-macet"); s.removeSource("jn-macet")
        lapisan.macet?.let { kunci ->
            s.addSource(RasterSource("jn-macet", TileSet("2.2.0", ubinMacet(kunci, lapisan.terang)).apply { minZoom = 6f; maxZoom = 20f }, 256))
            s.addLayerBelow(RasterLayer("jn-macet", "jn-macet").withProperties(PropertyFactory.rasterOpacity(0.9f)), "jn-rute-cahaya")
            // Ubin disegarkan tiap dua menit selama peta terbuka.
            while (true) {
                kotlinx.coroutines.delay(120_000)
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || !s.isFullyLoaded) continue
                s.removeLayer("jn-macet"); s.removeSource("jn-macet")
                s.addSource(RasterSource("jn-macet", TileSet("2.2.0", ubinMacet(kunci, lapisan.terang) + "&t=" + System.currentTimeMillis() / 120_000).apply { minZoom = 6f; maxZoom = 20f }, 256))
                s.addLayerBelow(RasterLayer("jn-macet", "jn-macet").withProperties(PropertyFactory.rasterOpacity(0.9f)), "jn-rute-cahaya")
            }
        }
    }

    LaunchedEffect(style, rute, if (navigasi) posisi else null) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val fitur = rute?.takeIf { it.titik.size >= 2 }?.let {
            listOf(Feature.fromGeometry(LineString.fromLngLats((if (navigasi && posisi != null) sisaRute(it.titik, posisi) else it.titik).map { p -> Point.fromLngLat(p.lon, p.lat) })))
        }.orEmpty()
        s.getSourceAs<GeoJsonSource>(SUMBER_RUTE)?.setGeoJson(FeatureCollection.fromFeatures(fitur))
    }

    LaunchedEffect(style, macet) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SUMBER_MACET)?.setGeoJson(FeatureCollection.fromFeatures(macet.filter { it.size >= 2 }.map { r ->
            Feature.fromGeometry(LineString.fromLngLats(r.map { Point.fromLngLat(it.lon, it.lat) }))
        }))
    }

    // Nama tempat di sekitar layar, bisa diketuk. Disembunyikan selama navigasi supaya petanya bersih.
    LaunchedEffect(style, bingkai, navigasi) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val b = bingkai
        val daftar = if (b == null || navigasi) emptyList() else tempatDalam(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
        tempat[0] = daftar
        s.getSourceAs<GeoJsonSource>(SUMBER_TEMPAT)?.setGeoJson(FeatureCollection.fromFeatures(daftar.mapIndexed { i, t ->
            Feature.fromGeometry(Point.fromLngLat(t.lokasi.lon, t.lokasi.lat)).apply { addNumberProperty("i", i); addStringProperty("nama", t.nama) }
        }))
    }

    LaunchedEffect(style, tujuan) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SUMBER_TUJUAN)?.setGeoJson(titikKe(tujuan))
    }

    LaunchedEffect(style, manuver) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SUMBER_MANUVER)?.setGeoJson(titikKe(manuver))
    }

    var sudahTerbang by remember { mutableStateOf(false) }
    // Titik dan arah yang sedang digambar. GPS hanya datang tiap detik; di antaranya panah digerakkan halus.
    val gambar = remember { DoubleArray(3) { Double.NaN } }
    LaunchedEffect(style, posisi, arah) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val p = posisi ?: return@LaunchedEffect
        val sumber = s.getSourceAs<GeoJsonSource>(SUMBER_SAYA) ?: return@LaunchedEffect
        fun taruh(lat: Double, lon: Double, a: Double) {
            gambar[0] = lat; gambar[1] = lon; gambar[2] = a
            sumber.setGeoJson(FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply { addNumberProperty("arah", a) })))
        }
        val lat = gambar[0]; val lon = gambar[1]; val a = gambar[2]
        // Lompatan jauh (posisi pertama, GPS baru dapat sinyal) tidak dianimasikan.
        if (lat.isNaN() || com.kalawatch.geo.jarak(LatLon(lat, lon), p) > 150) { taruh(p.lat, p.lon, arah.toDouble()); return@LaunchedEffect }
        val putar = (arah - a + 540).mod(360.0) - 180
        val diam = com.kalawatch.geo.jarak(LatLon(lat, lon), p) < 0.3
        androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(if (diam) 200 else 1_000, easing = androidx.compose.animation.core.LinearEasing)) { x, _ ->
            taruh(lat + (p.lat - lat) * x, lon + (p.lon - lon) * x, a + putar * minOf(1f, x * 2.5f))
        }
    }

    LaunchedEffect(style, posisi, akurasi) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val lingkar = if (posisi == null || akurasi == null || akurasi < 12f || navigasi) emptyList() else
            listOf(Feature.fromGeometry(org.maplibre.geojson.Polygon.fromLngLats(listOf((0..40).map { com.kalawatch.geo.geser(posisi, it * 9.0, akurasi.toDouble()).let { q -> Point.fromLngLat(q.lon, q.lat) } }))))
        s.getSourceAs<GeoJsonSource>(SUMBER_AKURASI)?.setGeoJson(FeatureCollection.fromFeatures(lingkar))
    }

    val arahKamera = if (navigasi || kendali.searah) arah else 0f
    LaunchedEffect(style, posisi, arahKamera, navigasi, kendali.mengikuti, kendali.searah) {
        if (style?.isFullyLoaded != true) return@LaunchedEffect
        val p = posisi ?: return@LaunchedEffect
        val m = kendali.map ?: return@LaunchedEffect
        if (!kendali.mengikuti) return@LaunchedEffect
        val b = CameraPosition.Builder().target(LatLng(p.lat, p.lon))
        val kamera = when {
            // Mode jalan: miring 3D, peta berputar searah perjalanan, posisi agak ke bawah layar.
            navigasi -> b.zoom(zoomNavigasi).tilt(58.0).bearing(arah.toDouble()).padding(0.0, mapView.height * 0.45, 0.0, 0.0)
            kendali.searah -> b.zoom(maxOf(17.0, if (sudahTerbang) m.cameraPosition.zoom else 17.0)).tilt(60.0).bearing(arah.toDouble()).padding(0.0, mapView.height * 0.2, 0.0, 0.0)
            else -> b.zoom(if (sudahTerbang) maxOf(m.cameraPosition.zoom, 14.0) else 16.2).tilt(45.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0)
        }.build()
        // Laju tetap selama mengikuti, supaya kamera tidak tersendat tiap detik.
        if (sudahTerbang && (navigasi || kendali.searah)) m.easeCamera(CameraUpdateFactory.newCameraPosition(kamera), 1_000, false)
        else m.animateCamera(CameraUpdateFactory.newCameraPosition(kamera), if (sudahTerbang) 900 else 1_500)
        sudahTerbang = true
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
    }
}

private fun titikKe(t: LatLon?): FeatureCollection =
    FeatureCollection.fromFeatures(t?.let { listOf(Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat))) }.orEmpty())

private const val GAYA = "https://tiles.openfreemap.org/styles/dark"
private const val GAYA_TERANG = "https://tiles.openfreemap.org/styles/liberty"
private const val SUMBER_AKURASI = "jn-akurasi"

/** Warna = kecepatan dibanding jalan lengang: hijau lancar, merah macet. */
fun ubinMacet(kunci: String, terang: Boolean) =
    "https://api.tomtom.com/traffic/map/4/tile/flow/${if (terang) "relative0" else "relative0-dark"}/{z}/{x}/{y}.png?tileSize=256&key=${android.net.Uri.encode(kunci)}"

private fun sisaRute(t: List<LatLon>, p: LatLon) =
    com.kalawatch.nav.PetaJam.belah(com.kalawatch.nav.PetaJam.Isi(t, p, 0.0, null, "", "", "")).second
private const val SUMBER_TEMPAT = "jn-tempat-data"
private const val LAPIS_TEMPAT = "jn-tempat"
private const val GAMBAR_TITIK = "jn-titik"
private const val SUMBER_RUTE = "jn-rute"
private const val SUMBER_MACET = "jn-rute-macet"
private const val SUMBER_SAYA = "jn-saya"
private const val SUMBER_TUJUAN = "jn-tujuan"
private const val SUMBER_MANUVER = "jn-manuver"
private const val GAMBAR_PANAH = "jn-panah"

/** Warnai ulang gaya gelap jadi biru malam dengan jalan utama keunguan. */
private fun warnai(s: Style) {
    s.layers.forEach { l ->
        val id = l.id
        when (l) {
            is BackgroundLayer -> l.setProperties(PropertyFactory.backgroundColor("#0A0E18"))
            is FillLayer -> when {
                "residential" in id -> l.setProperties(PropertyFactory.fillColor("#0D1220"))
                id.startsWith("water") -> l.setProperties(PropertyFactory.fillColor("#10305A"))
                "park" in id || "wood" in id || "grass" in id -> l.setProperties(PropertyFactory.fillColor("#10261E"))
                id.startsWith("building") -> l.setProperties(PropertyFactory.fillColor("#1A2236"))
            }
            is LineLayer -> when {
                id.startsWith("waterway") -> l.setProperties(PropertyFactory.lineColor("#10305A"))
                "casing" in id || "subtle" in id -> l.setProperties(PropertyFactory.lineColor("#0A0E18"))
                "path" in id -> l.setProperties(PropertyFactory.lineColor("#232B3D"))
                "motorway" in id || "trunk" in id -> l.setProperties(PropertyFactory.lineColor("#8A7640"))
                "major" in id || "primary" in id || "secondary" in id -> l.setProperties(PropertyFactory.lineColor("#4A5672"))
                "highway" in id || "road" in id || "minor" in id || "street" in id -> l.setProperties(PropertyFactory.lineColor("#2A3348"))
            }
            is SymbolLayer -> if ("label" in id || "name" in id || "place" in id) {
                runCatching {
                    l.setProperties(
                        PropertyFactory.textColor("#AEB6CC"),
                        PropertyFactory.textHaloColor("#0A0E18"),
                        PropertyFactory.textHaloWidth(1.4f),
                    )
                }
            }
        }
    }
}

private fun tambahLapisan(s: Style, kepadatan: Float, terang: Boolean) {
    // Gedung mengikuti bentuk tapak aslinya di OpenStreetMap. Makin tinggi makin terang, dan tumbuh saat peta didekatkan.
    s.layers.filter { it is FillExtrusionLayer }.forEach { s.removeLayer(it) }
    if (s.getSource("openmaptiles") != null) {
        s.addLayer(
            FillExtrusionLayer("jn-gedung", "openmaptiles").withSourceLayer("building").withProperties(
                PropertyFactory.fillExtrusionColor(Expression.interpolate(
                    Expression.linear(), Expression.coalesce(Expression.get("render_height"), Expression.literal(6)),
                    *(if (terang) listOf(0 to "#E4DFD3", 25 to "#D3D6E2", 90 to "#AEB9DA") else listOf(0 to "#1E2740", 25 to "#33426B", 90 to "#6076B8"))
                        .map { (h, w) -> Expression.stop(h, Expression.color(android.graphics.Color.parseColor(w))) }.toTypedArray(),
                )),
                PropertyFactory.fillExtrusionHeight(Expression.interpolate(
                    Expression.linear(), Expression.zoom(), Expression.stop(14.5f, 0f),
                    Expression.stop(15.5f, Expression.coalesce(Expression.get("render_height"), Expression.literal(6))),
                )),
                PropertyFactory.fillExtrusionVerticalGradient(true),
                PropertyFactory.fillExtrusionBase(Expression.coalesce(Expression.get("render_min_height"), Expression.literal(0))),
                PropertyFactory.fillExtrusionOpacity(0.92f),
            ).apply { minZoom = 14.5f },
        )
    }

    s.addSource(GeoJsonSource(SUMBER_RUTE))
    s.addSource(GeoJsonSource(SUMBER_MACET))
    s.addSource(GeoJsonSource(SUMBER_TUJUAN))
    s.addSource(GeoJsonSource(SUMBER_MANUVER))
    s.addSource(GeoJsonSource(SUMBER_SAYA))
    s.addImage(GAMBAR_PANAH, gambarPanah(kepadatan))
    s.addImage(GAMBAR_TITIK, gambarTitik(kepadatan))
    s.addSource(GeoJsonSource(SUMBER_AKURASI))
    s.addLayer(FillLayer("jn-akurasi", SUMBER_AKURASI).withProperties(PropertyFactory.fillColor("#F6C453"), PropertyFactory.fillOpacity(0.13f)))
    s.addSource(GeoJsonSource(SUMBER_TEMPAT))
    s.addLayer(
        SymbolLayer(LAPIS_TEMPAT, SUMBER_TEMPAT).withProperties(
            PropertyFactory.iconImage(GAMBAR_TITIK), PropertyFactory.iconPadding(6f),
            PropertyFactory.textField(Expression.get("nama")), PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(11.5f), PropertyFactory.textMaxWidth(8f), PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, 0.7f)), PropertyFactory.textOptional(true),
            PropertyFactory.textColor(if (terang) "#2B2F3A" else "#D9D5CA"), PropertyFactory.textHaloColor(if (terang) "#FFFFFF" else "#0A0E18"), PropertyFactory.textHaloWidth(1.4f),
        ),
    )

    val lebar = { kali: Float ->
        Expression.interpolate(
            Expression.exponential(1.5f), Expression.zoom(),
            Expression.stop(10, 2f * kali), Expression.stop(15, 5f * kali), Expression.stop(18, 11f * kali),
        )
    }
    val bulat = arrayOf(PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND))
    // Rute: lapisan cahaya lebar dan buram di bawah, garis terang di atasnya.
    s.addLayer(
        LineLayer("jn-rute-cahaya", SUMBER_RUTE).withProperties(
            *bulat, PropertyFactory.lineColor("#F6C453"), PropertyFactory.lineWidth(lebar(3.2f)),
            PropertyFactory.lineBlur(lebar(2f)), PropertyFactory.lineOpacity(0.45f),
        ),
    )
    s.addLayer(
        LineLayer("jn-rute", SUMBER_RUTE).withProperties(
            *bulat, PropertyFactory.lineColor(if (terang) "#E09A00" else "#FFD466"), PropertyFactory.lineWidth(lebar(1f)),
        ),
    )
    s.addLayer(LineLayer("jn-rute-macet", SUMBER_MACET).withProperties(*bulat, PropertyFactory.lineColor("#FF3B4E"), PropertyFactory.lineWidth(lebar(1f))))
    s.addLayer(
        CircleLayer("jn-manuver", SUMBER_MANUVER).withProperties(
            PropertyFactory.circleColor("#F6C453"), PropertyFactory.circleRadius(7f),
            PropertyFactory.circleStrokeColor("#000000"), PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    s.addLayer(
        CircleLayer("jn-tujuan-cahaya", SUMBER_TUJUAN).withProperties(
            PropertyFactory.circleColor("#6C7BFF"), PropertyFactory.circleRadius(22f),
            PropertyFactory.circleBlur(1f), PropertyFactory.circleOpacity(0.6f),
        ),
    )
    s.addLayer(
        CircleLayer("jn-tujuan", SUMBER_TUJUAN).withProperties(
            PropertyFactory.circleColor("#6C7BFF"), PropertyFactory.circleRadius(9f),
            PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    s.addLayer(
        CircleLayer("jn-saya-cahaya", SUMBER_SAYA).withProperties(
            PropertyFactory.circleColor("#F6C453"), PropertyFactory.circleRadius(26f),
            PropertyFactory.circleBlur(1f), PropertyFactory.circleOpacity(0.35f),
            PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
        ),
    )
    s.addLayer(
        SymbolLayer("jn-saya", SUMBER_SAYA).withProperties(
            PropertyFactory.iconImage(GAMBAR_PANAH),
            PropertyFactory.iconRotate(Expression.get("arah")),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ),
    )
}

private fun gambarTitik(kepadatan: Float): Bitmap {
    val u = (13 * kepadatan).toInt()
    val b = createBitmap(u, u); val c = Canvas(b); val cat = Paint(Paint.ANTI_ALIAS_FLAG)
    cat.color = 0xFF000000.toInt(); c.drawCircle(u / 2f, u / 2f, u / 2f, cat)
    cat.color = 0xFF6C7BFF.toInt(); c.drawCircle(u / 2f, u / 2f, u * 0.36f, cat)
    return b
}

/** Panah posisi: segitiga neon berbingkai putih. */
private fun gambarPanah(kepadatan: Float): Bitmap {
    val u = (44 * kepadatan).toInt()
    val b = createBitmap(u, u)
    val c = Canvas(b)
    val path = Path().apply {
        moveTo(u * 0.5f, u * 0.08f)
        lineTo(u * 0.86f, u * 0.88f)
        lineTo(u * 0.5f, u * 0.68f)
        lineTo(u * 0.14f, u * 0.88f)
        close()
    }
    val cat = Paint(Paint.ANTI_ALIAS_FLAG)
    cat.style = Paint.Style.FILL
    cat.color = 0xFFF6C453.toInt()
    c.drawPath(path, cat)
    cat.style = Paint.Style.STROKE
    cat.strokeWidth = 2.5f * kepadatan
    cat.strokeJoin = Paint.Join.ROUND
    cat.color = 0xFFFFFFFF.toInt()
    c.drawPath(path, cat)
    return b
}

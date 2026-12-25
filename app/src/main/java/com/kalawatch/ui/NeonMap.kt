package com.kalawatch.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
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
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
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

    fun ikuti() {
        mengikuti = true
    }

    fun lihatRute(rute: Rute, bawahPx: Int, atasPx: Int = 420, sampingPx: Int = 140) {
        val m = map ?: return
        mengikuti = false
        if (rute.titik.size < 2) return
        val b = LatLngBounds.Builder().apply { rute.titik.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(b, sampingPx, atasPx, sampingPx, bawahPx), 900)
    }
}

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
    onTekanLama: (LatLon) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val kepadatan = LocalDensity.current.density
    val tekanLama by rememberUpdatedState(onTekanLama)
    var style by remember { mutableStateOf<Style?>(null) }

    val mapView = remember {
        MapLibre.getInstance(context)
        val opsi = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .camera(CameraPosition.Builder().target(LatLng(-2.5, 118.0)).zoom(4.0).build())
            .attributionGravity(Gravity.BOTTOM or Gravity.START)
            .logoEnabled(false)
            .compassEnabled(false)
        MapView(context, opsi).apply { onCreate(null) }
    }

    DisposableEffect(lifecycle, mapView) {
        val pengamat = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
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
            map.addOnMapLongClickListener { t ->
                tekanLama(LatLon(t.latitude, t.longitude))
                true
            }
            map.setStyle(Style.Builder().fromUri(GAYA)) { s ->
                warnai(s)
                tambahLapisan(s, kepadatan)
                style = s
            }
            kendali.map = map
        }
    }

    LaunchedEffect(style, rute) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val fitur = rute?.takeIf { it.titik.size >= 2 }?.let {
            listOf(Feature.fromGeometry(LineString.fromLngLats(it.titik.map { p -> Point.fromLngLat(p.lon, p.lat) })))
        }.orEmpty()
        s.getSourceAs<GeoJsonSource>(SUMBER_RUTE)?.setGeoJson(FeatureCollection.fromFeatures(fitur))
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
    LaunchedEffect(style, posisi, arah, navigasi, kendali.mengikuti) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val p = posisi ?: return@LaunchedEffect
        val f = Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply { addNumberProperty("arah", arah) }
        s.getSourceAs<GeoJsonSource>(SUMBER_SAYA)?.setGeoJson(FeatureCollection.fromFeatures(listOf(f)))

        val m = kendali.map ?: return@LaunchedEffect
        if (!kendali.mengikuti) return@LaunchedEffect
        val kamera = if (navigasi) {
            // Mode jalan: miring 3D, peta berputar searah perjalanan, posisi agak ke bawah layar.
            CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(17.3).tilt(58.0).bearing(arah.toDouble())
                .padding(0.0, mapView.height * 0.45, 0.0, 0.0).build()
        } else {
            CameraPosition.Builder().target(LatLng(p.lat, p.lon))
                .zoom(if (sudahTerbang) m.cameraPosition.zoom else 16.0)
                .tilt(if (sudahTerbang) m.cameraPosition.tilt else 45.0)
                .bearing(m.cameraPosition.bearing)
                .padding(0.0, 0.0, 0.0, 0.0).build()
        }
        m.animateCamera(CameraUpdateFactory.newCameraPosition(kamera), if (sudahTerbang) 900 else 1_500)
        sudahTerbang = true
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
    }
}

private fun titikKe(t: LatLon?): FeatureCollection =
    FeatureCollection.fromFeatures(t?.let { listOf(Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat))) }.orEmpty())

private const val GAYA = "https://tiles.openfreemap.org/styles/dark"
private const val SUMBER_RUTE = "jn-rute"
private const val SUMBER_SAYA = "jn-saya"
private const val SUMBER_TUJUAN = "jn-tujuan"
private const val SUMBER_MANUVER = "jn-manuver"
private const val GAMBAR_PANAH = "jn-panah"

/** Warnai ulang gaya gelap jadi biru malam dengan jalan utama keunguan. */
private fun warnai(s: Style) {
    s.layers.forEach { l ->
        val id = l.id
        when (l) {
            is BackgroundLayer -> l.setProperties(PropertyFactory.backgroundColor("#000000"))
            is FillLayer -> when {
                id.startsWith("water") -> l.setProperties(PropertyFactory.fillColor("#0A0E1F"))
                "park" in id || "wood" in id || "grass" in id -> l.setProperties(PropertyFactory.fillColor("#0B1410"))
                id.startsWith("building") -> l.setProperties(PropertyFactory.fillColor("#141414"))
            }
            is LineLayer -> when {
                id.startsWith("waterway") -> l.setProperties(PropertyFactory.lineColor("#141B3A"))
                "casing" in id -> Unit
                "motorway" in id || "trunk" in id -> l.setProperties(PropertyFactory.lineColor("#3A3426"))
                "major" in id || "primary" in id || "secondary" in id -> l.setProperties(PropertyFactory.lineColor("#2A2A2A"))
                "highway" in id || "road" in id || "minor" in id || "street" in id -> l.setProperties(PropertyFactory.lineColor("#1C1C1C"))
            }
            is SymbolLayer -> if ("label" in id || "name" in id || "place" in id) {
                runCatching {
                    l.setProperties(
                        PropertyFactory.textColor("#A9A59B"),
                        PropertyFactory.textHaloColor("#000000"),
                        PropertyFactory.textHaloWidth(1.4f),
                    )
                }
            }
        }
    }
}

private fun tambahLapisan(s: Style, kepadatan: Float) {
    // Gedung 3D tipis supaya kota terasa berdiri saat peta dimiringkan.
    if (s.getSource("openmaptiles") != null && s.layers.none { it is FillExtrusionLayer }) {
        s.addLayer(
            FillExtrusionLayer("jn-gedung", "openmaptiles").withSourceLayer("building").withProperties(
                PropertyFactory.fillExtrusionColor("#161616"),
                PropertyFactory.fillExtrusionHeight(Expression.coalesce(Expression.get("render_height"), Expression.literal(6))),
                PropertyFactory.fillExtrusionBase(Expression.coalesce(Expression.get("render_min_height"), Expression.literal(0))),
                PropertyFactory.fillExtrusionOpacity(0.85f),
            ).apply { minZoom = 14.5f },
        )
    }

    s.addSource(GeoJsonSource(SUMBER_RUTE))
    s.addSource(GeoJsonSource(SUMBER_TUJUAN))
    s.addSource(GeoJsonSource(SUMBER_MANUVER))
    s.addSource(GeoJsonSource(SUMBER_SAYA))
    s.addImage(GAMBAR_PANAH, gambarPanah(kepadatan))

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
            *bulat, PropertyFactory.lineColor("#FFE3A0"), PropertyFactory.lineWidth(lebar(1f)),
        ),
    )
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

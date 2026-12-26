package com.kalawatch.nav

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Selisih dua arah, 0..180 derajat. */
fun bedaArah(a: Double, b: Double): Double = Math.abs((a - b + 540).mod(360.0) - 180)

/** Arah hadap HP dari sensor, untuk saat diam (arah GPS hanya benar selagi bergerak). Kosong kalau HP tidak punya sensornya. */
fun arahKompas(ctx: Context): Flow<Float> = callbackFlow {
    val m = ctx.getSystemService(SensorManager::class.java)
    val sensor = m?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    var x = 0.0; var y = 0.0; var terakhir = -1f; var kirim = 0L
    val r = FloatArray(9); val o = FloatArray(3)
    val l = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            SensorManager.getRotationMatrixFromVector(r, e.values)
            SensorManager.getOrientation(r, o)
            // Dirata-ratakan sebagai vektor supaya tidak melompat di sekitar utara.
            x = x * 0.85 + Math.sin(o[0].toDouble()) * 0.15; y = y * 0.85 + Math.cos(o[0].toDouble()) * 0.15
            val a = Math.toDegrees(Math.atan2(x, y)).mod(360.0).toFloat()
            val kini = System.currentTimeMillis()
            if (kini - kirim < 120 || (terakhir >= 0 && bedaArah(a.toDouble(), terakhir.toDouble()) < 2.5)) return
            kirim = kini; terakhir = a; trySend(a)
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    }
    if (sensor != null) m.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
    awaitClose { m?.unregisterListener(l) }
}.conflate()

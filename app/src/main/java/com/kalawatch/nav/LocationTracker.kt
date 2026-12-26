package com.kalawatch.nav

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.kalawatch.geo.LatLon

/** Pembungkus GPS. Pemanggil wajib sudah memastikan izin lokasi diberikan. */
class LocationTracker(context: Context, private val intervalMs: Long, private val onPosisi: (Posisi) -> Unit) {
    private val klien = LocationServices.getFusedLocationProviderClient(context)
    private var aktif = false
    private var bagus = 0L

    /** Posisi kasar (dari menara seluler) dibuang selama GPS baru saja memberi posisi yang tepat. */
    private fun saring(l: Location) {
        val kini = SystemClock.elapsedRealtime()
        val kasar = l.hasAccuracy() && l.accuracy > 60
        if (kasar && kini - bagus < 15_000) return
        if (!kasar) bagus = kini
        onPosisi(l.kePosisi())
    }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(hasil: LocationResult) {
            hasil.lastLocation?.let(::saring)
        }
    }

    @SuppressLint("MissingPermission")
    fun mulai() {
        if (aktif) return
        aktif = true
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .build()
        runCatching {
            klien.lastLocation.addOnSuccessListener { if (it != null && bagus == 0L) onPosisi(it.kePosisi()) }
            klien.requestLocationUpdates(req, callback, Looper.getMainLooper())
        }.onFailure { aktif = false }
    }

    fun berhenti() {
        if (!aktif) return
        aktif = false
        klien.removeLocationUpdates(callback)
    }
}

fun Location.kePosisi() = Posisi(
    titik = LatLon(latitude, longitude),
    akurasi = if (hasAccuracy()) accuracy else 30f,
    arah = if (hasBearing() && hasSpeed() && speed > 1.5f) bearing else null,
    kecepatan = if (hasSpeed()) speed else 0f,
    waktu = elapsedRealtimeNanos / 1_000_000,
)

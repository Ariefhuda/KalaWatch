package com.kalawatch.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.delay

/**
 * Animasi pembuka 1,3 detik: titik start emas memantul masuk, rute tergambar dari titik itu,
 * lalu nama naik pelan. Kalau "hapus animasi" aktif di HP, logo langsung tampil utuh.
 */
@Composable
fun Pembuka(selesai: () -> Unit) {
    val ctx = LocalContext.current
    val tanpaAnimasi = remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val rute = remember { Animatable(if (tanpaAnimasi) 1f else 0f) }
    val titik = remember { Animatable(if (tanpaAnimasi) 1f else 0f) }
    val nama = remember { Animatable(if (tanpaAnimasi) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (!tanpaAnimasi) {
            val a = async { titik.animateTo(1f, tween(450, easing = CubicBezierEasing(.2f, 1.6f, .4f, 1f))) }
            rute.animateTo(1f, tween(900, easing = CubicBezierEasing(.65f, 0f, .35f, 1f)))
            a.await()
            nama.animateTo(1f, tween(400, easing = CubicBezierEasing(.2f, .8f, .2f, 1f)))
            delay(250)
        } else delay(400)
        selesai()
    }

    Box(Modifier.fillMaxSize().background(Malam), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
            LogoKala(132.dp, kemajuan = rute.value, titik = titik.value)
            Column(
                Modifier.alpha(nama.value).offset(y = (10 * (1 - nama.value)).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row {
                    Text("Kala", fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, color = Siang)
                    Text(" Watch", fontFamily = Judul, fontWeight = FontWeight.Medium, fontSize = 44.sp, color = Redup)
                }
                Text("untuk Redmi Watch 3", Modifier.padding(top = 8.dp), fontSize = 15.sp, color = Redup)
            }
        }
    }
}

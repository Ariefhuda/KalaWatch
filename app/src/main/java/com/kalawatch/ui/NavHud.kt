package com.kalawatch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.geo.formatDurasi
import com.kalawatch.geo.formatJarak
import com.kalawatch.nav.Kemajuan
import com.kalawatch.nav.Panah
import com.kalawatch.nav.kalimat
import com.kalawatch.nav.panahDari
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Panel petunjuk besar di atas layar saat navigasi. */
@Composable
fun PanelPetunjuk(k: Kemajuan?, menghitungUlang: Boolean, modifier: Modifier = Modifier) {
    val bentuk = RoundedCornerShape(26.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(bentuk)
            .background(Brush.linearGradient(listOf(Panel, PanelTerang)))
            .border(1.5.dp, Brush.linearGradient(listOf(Neon, Magenta)), bentuk)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(Latar),
            contentAlignment = Alignment.Center,
        ) {
            GambarPanah(if (k == null) Panah.LURUS else panahDari(k.manuver), Modifier.size(62.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            when {
                menghitungUlang -> {
                    Text("Keluar jalur", color = Bahaya, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                    Text("Menghitung ulang rute…", color = TeksRedup, fontSize = 16.sp)
                }
                k == null -> {
                    Text("Mencari GPS…", color = Teks, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                    Text("Pastikan lokasi HP menyala", color = TeksRedup, fontSize = 15.sp)
                }
                else -> {
                    Text(formatJarak(k.jarakKeManuver), color = Neon, fontWeight = FontWeight.Black, fontSize = 38.sp)
                    Text(kalimat(k.manuver), color = Teks, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                    if (k.manuver.nama.isNotBlank()) {
                        Text(k.manuver.nama, color = TeksRedup, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Macet, perbaikan, atau penutupan jalan terdekat di rute. */
@Composable
fun BilahMacet(r: com.kalawatch.data.RuasMacet, sepanjang: Double, modifier: Modifier = Modifier) {
    val (judul, isi) = com.kalawatch.data.kalimatMacet(r, sepanjang)
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Bahaya).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, Modifier.size(24.dp), tint = Latar)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(judul, color = Latar, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            if (isi.isNotEmpty()) Text(isi, color = Latar, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Bilah bawah saat navigasi: sisa jarak, waktu tiba, keadaan peta di jam, dan tombol stop. */
@Composable
fun BilahPerjalanan(k: Kemajuan?, namaTujuan: String, statusJam: String, petaTampil: Boolean, kecepatan: Float?, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val bentuk = RoundedCornerShape(26.dp)
    Column(
        modifier.fillMaxWidth().clip(bentuk).background(Panel).border(1.dp, PanelTerang, bentuk).padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val tiba = k?.let { SimpleDateFormat("HH:mm", Locale.forLanguageTag("id")).format(Date(System.currentTimeMillis() + (it.sisaDetik * 1000).toLong())) }
                Text(
                    if (k == null) "–" else "${formatDurasi(k.sisaDetik)} · ${formatJarak(k.sisaJarak)}",
                    color = Limau, fontWeight = FontWeight.Bold, fontSize = 22.sp,
                )
                Text(
                    "Tiba ${tiba ?: "–"} · $namaTujuan", color = TeksRedup, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = Bahaya, contentColor = Teks),
                shape = CircleShape,
            ) {
                Icon(Icons.Filled.Close, null)
                Spacer(Modifier.width(4.dp))
                Text("Stop")
            }
        }
        Spacer(Modifier.padding(top = 10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Watch, null, Modifier.size(18.dp), tint = if (petaTampil) Neon else TeksRedup)
            Spacer(Modifier.width(8.dp))
            Text(statusJam, Modifier.weight(1f), color = if (petaTampil) Teks else TeksRedup, fontSize = 14.sp)
            if (kecepatan != null) Text("${Math.round(kecepatan * 3.6f)} km/jam", color = Teks, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

/** Panah manuver yang digambar sendiri (tidak bergantung font emoji). */
@Composable
fun GambarPanah(p: Panah, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val garis = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val warna = Brush.verticalGradient(listOf(Neon, Magenta))
        when (p) {
            Panah.TIBA -> {
                drawCircle(brush = warna, radius = w * 0.4f, style = Stroke(w * 0.1f))
                drawCircle(color = Limau, radius = w * 0.16f)
            }
            Panah.BUNDARAN -> {
                val pusat = Offset(w * 0.5f, w * 0.42f)
                val r = w * 0.2f
                drawCircle(brush = warna, radius = r, center = pusat, style = Stroke(w * 0.1f))
                drawLine(warna, Offset(w * 0.5f, w * 0.95f), Offset(w * 0.5f, pusat.y + r), w * 0.13f, StrokeCap.Round)
                // Jalan keluar ke kanan atas.
                val tepi = Offset(pusat.x + r * 0.707f, pusat.y - r * 0.707f)
                val ujung = Offset(pusat.x + w * 0.32f, pusat.y - w * 0.32f)
                drawLine(warna, tepi, ujung, w * 0.13f, StrokeCap.Round)
                panahKepala(ujung, 45f, w, warna)
            }
            Panah.PUTAR_BALIK -> {
                val path = Path().apply {
                    moveTo(w * 0.68f, w * 0.92f)
                    lineTo(w * 0.68f, w * 0.42f)
                    cubicTo(w * 0.68f, w * 0.1f, w * 0.28f, w * 0.1f, w * 0.28f, w * 0.42f)
                    lineTo(w * 0.28f, w * 0.62f)
                }
                drawPath(path, warna, style = garis)
                panahKepala(Offset(w * 0.28f, w * 0.72f), 180f, w, warna)
            }
            else -> {
                val sudut = when (p) {
                    Panah.AGAK_KIRI -> -45f
                    Panah.KIRI -> -90f
                    Panah.TAJAM_KIRI -> -135f
                    Panah.AGAK_KANAN -> 45f
                    Panah.KANAN -> 90f
                    Panah.TAJAM_KANAN -> 135f
                    else -> 0f
                }
                val tekuk = Offset(w * 0.5f, if (sudut == 0f) w * 0.5f else w * 0.55f)
                drawLine(warna, Offset(w * 0.5f, w * 0.95f), tekuk, w * 0.13f, StrokeCap.Round)
                val r = Math.toRadians(sudut.toDouble())
                val pjg = if (sudut == 0f) w * 0.32f else w * 0.36f
                val ujung = Offset(tekuk.x + (pjg * Math.sin(r)).toFloat(), tekuk.y - (pjg * Math.cos(r)).toFloat())
                drawLine(warna, tekuk, ujung, w * 0.13f, StrokeCap.Round)
                panahKepala(ujung, sudut, w, warna)
            }
        }
    }
}

/** Kepala panah segitiga di [ujung], menghadap [sudut] (0 = atas). */
private fun DrawScope.panahKepala(ujung: Offset, sudut: Float, w: Float, warna: Brush) {
    rotate(sudut, ujung) {
        val path = Path().apply {
            moveTo(ujung.x, ujung.y - w * 0.16f)
            lineTo(ujung.x + w * 0.17f, ujung.y + w * 0.06f)
            lineTo(ujung.x - w * 0.17f, ujung.y + w * 0.06f)
            close()
        }
        drawPath(path, warna)
    }
}

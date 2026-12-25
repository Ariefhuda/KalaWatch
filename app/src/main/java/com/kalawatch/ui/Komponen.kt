package com.kalawatch.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Garis rute logo Kala di kotak 64×64: busur besar dari titik start, lalu busur kecil masuk ke tengah. */
fun jalurLogo(): Path = Path().apply {
    arcTo(Rect(12f, 12f, 52f, 52f), 135f, 225f, true)
    arcTo(Rect(32f, 22f, 52f, 42f), 0f, 180f, false)
}

/** Logo Kala. [kemajuan] 0..1 menggambar rute sebagian (untuk animasi), [titik] skala titik emas. */
@Composable
fun LogoKala(ukuran: Dp, modifier: Modifier = Modifier, kemajuan: Float = 1f, titik: Float = 1f, warna: Color = Siang) {
    val jalur = jalurLogo()
    Canvas(modifier.size(ukuran)) {
        val s = size.minDimension / 64f
        scale(s, s, pivot = Offset.Zero) {
            val bagian = if (kemajuan >= 1f) jalur else Path().also { out ->
                val pm = PathMeasure(); pm.setPath(jalur, false)
                pm.getSegment(0f, pm.length * kemajuan.coerceIn(0f, 1f), out, true)
            }
            if (kemajuan > 0f) drawPath(bagian, warna, style = Stroke(width = 8.5f, cap = StrokeCap.Round))
            if (titik > 0f) drawCircle(Emas, radius = 8f * titik, center = Offset(17.9f, 46.1f))
        }
    }
}

@Composable
fun Kepala(judul: String, keterangan: String, warnaKet: Color = Redup, aksi: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 24.dp, end = if (aksi == null) 24.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LogoKala(26.dp)
        Text(judul, Modifier.padding(start = 10.dp).weight(1f), fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = Siang)
        Text(keterangan, fontSize = 13.sp, color = warnaKet)
        aksi?.invoke()
    }
}

@Composable
fun BarisMetrik(label: String, nilai: String, warna: Color = Siang, onClick: (() -> Unit)? = null) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, fontSize = 15.sp, color = Redup)
            Text(nilai, fontFamily = Judul, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, color = warna)
        }
        HorizontalDivider(color = Garis)
    }
}

@Composable
fun Kartu(modifier: Modifier = Modifier, isi: @Composable () -> Unit) {
    Box(
        modifier.fillMaxWidth()
            .border(1.dp, Garis, RoundedCornerShape(24.dp))
            .padding(20.dp),
    ) { isi() }
}

@Composable
fun KepalaKembali(judul: String, kembali: () -> Unit, aksi: @Composable () -> Unit = {}) {
    androidx.activity.compose.BackHandler(onBack = kembali)
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = kembali) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Siang) }
        Text(judul, Modifier.weight(1f).padding(start = 4.dp), fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = Siang, maxLines = 1)
        aksi()
    }
}

@Composable
fun JudulBagian(teks: String, modifier: Modifier = Modifier) =
    Text(teks, modifier, fontFamily = Judul, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Siang)

@Composable
fun AngkaBesar(nilai: String, satuan: String, ket: String) {
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(nilai, fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 48.sp, color = Siang)
            if (satuan.isNotEmpty()) Text(" $satuan", fontSize = 16.sp, color = Redup, modifier = Modifier.padding(bottom = 9.dp))
        }
        Text(ket, fontSize = 14.sp, color = Redup)
    }
}

@Composable
fun Kosong(teks: String) = Text(teks, Modifier.padding(vertical = 20.dp), fontSize = 15.sp, color = Redup, lineHeight = 22.sp)

@Composable
fun Tombol(teks: String, modifier: Modifier = Modifier.fillMaxWidth(), aktif: Boolean = true, warna: Color = Emas, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = aktif, modifier = modifier.heightIn(min = 54.dp), shape = RoundedCornerShape(27.dp),
        colors = ButtonDefaults.buttonColors(containerColor = warna, contentColor = Malam, disabledContainerColor = PanelTerang, disabledContentColor = Redup),
    ) { Text(teks, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

@Composable
fun TombolGaris(teks: String, modifier: Modifier = Modifier.fillMaxWidth(), warna: Color = Siang, aktif: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = aktif, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Color(0xFF34322E)), colors = ButtonDefaults.outlinedButtonColors(contentColor = warna),
    ) { Text(teks, fontSize = 14.sp) }
}

@Composable
fun BarisSakelar(teks: String, nilai: Boolean, ket: String? = null, aktif: Boolean = true, ubah: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(nilai, enabled = aktif, role = Role.Switch, onValueChange = ubah),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(teks, fontSize = 16.sp, color = if (aktif) Siang else Redup)
            if (ket != null) Text(ket, fontSize = 13.sp, color = Redup, lineHeight = 18.sp)
        }
        Switch(nilai, onCheckedChange = null, enabled = aktif, colors = SwitchDefaults.colors(checkedTrackColor = Emas, checkedThumbColor = Malam))
    }
}

@Composable
fun BarisMenu(ikon: ImageVector, teks: String, ket: String?, onClick: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(ikon, null, tint = Emas, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(teks, fontSize = 16.sp, color = Siang)
                if (ket != null) Text(ket, fontSize = 13.sp, color = Redup, maxLines = 1)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Redup)
        }
        HorizontalDivider(color = Garis)
    }
}

/** Pilihan berdampingan; yang aktif berlatar emas. */
@Composable
fun <T> Pilihan(isi: List<Pair<T, String>>, aktif: T?, modifier: Modifier = Modifier, bisa: Boolean = true, pilih: (T) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        isi.forEach { (n, label) ->
            val on = n == aktif
            val latar by animateColorAsState(if (on) Emas else PanelTerang, label = "pilihan")
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(latar).selectable(on, enabled = bisa, role = Role.RadioButton) { pilih(n) },
                contentAlignment = Alignment.Center,
            ) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) Malam else if (bisa) Siang else Redup, maxLines = 1) }
        }
    }
}

enum class Tab(val label: String, val ikon: ImageVector) {
    HARI_INI("Hari ini", Icons.Filled.WbSunny), OLAHRAGA("Olahraga", Icons.AutoMirrored.Filled.DirectionsRun),
    ARAH("Arah", Icons.Filled.Navigation), JAM("Jam", Icons.Filled.Watch)
}

@Composable
fun NavBawah(aktif: Tab, pilih: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Malam)) {
        HorizontalDivider(color = Garis)
        Row(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Tab.entries.forEach { t ->
                val on = t == aktif
                val warna by animateColorAsState(if (on) Emas else Redup, label = "tab")
                Column(
                    Modifier.weight(1f).heightIn(min = 60.dp).selectable(on, role = Role.Tab) { pilih(t) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(t.ikon, null, tint = warna, modifier = Modifier.size(24.dp))
                    Text(t.label, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) Siang else Redup)
                }
            }
        }
    }
}

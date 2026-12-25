package com.kalawatch.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kalawatch.R

// Arah desain "Jam Matahari": hitam pekat untuk layar AMOLED, emas untuk gerak, nila untuk tidur.
val Malam = Color(0xFF000000)
val Permukaan = Color(0xFF0E0E0E)
val Garis = Color(0xFF1E1E1E)
val Siang = Color(0xFFF2F0EA)
val Redup = Color(0xFFA9A59B)
val Emas = Color(0xFFF6C453)
val Nila = Color(0xFF6C7BFF)
val Detak = Color(0xFFFF7A85)
val Tenang = Color(0xFF8FD9B6)

// Nama lama dari JamNav, dipetakan ke palet baru supaya layar peta ikut berganti.
val Latar = Malam
val Panel = Color(0xF20E0E0E)
val PanelTerang = Color(0xFF1A1A1A)
val Neon = Emas
val Magenta = Nila
val Limau = Tenang
val Teks = Siang
val TeksRedup = Redup
val Bahaya = Detak

@OptIn(ExperimentalTextApi::class)
private fun varian(id: Int, w: Int) = Font(id, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Judul = FontFamily(varian(R.font.bricolage, 800), varian(R.font.bricolage, 700), varian(R.font.bricolage, 600), varian(R.font.bricolage, 500))
val Badan = FontFamily(varian(R.font.instrument, 400), varian(R.font.instrument, 500), varian(R.font.instrument, 600))

@Composable
fun KalaTheme(content: @Composable () -> Unit) {
    val dasar = TextStyle(fontFamily = Badan)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Emas,
            onPrimary = Malam,
            secondary = Nila,
            background = Malam,
            surface = Permukaan,
            surfaceVariant = PanelTerang,
            onSurface = Siang,
            onSurfaceVariant = Redup,
            outline = Garis,
            error = Detak,
        ),
        typography = Typography(
            bodyLarge = dasar.copy(fontSize = 16.sp),
            bodyMedium = dasar.copy(fontSize = 14.sp),
            bodySmall = dasar.copy(fontSize = 12.sp),
            labelLarge = dasar.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            titleMedium = dasar.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            titleLarge = TextStyle(fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp),
        ),
    ) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Siang, content = content) }
}

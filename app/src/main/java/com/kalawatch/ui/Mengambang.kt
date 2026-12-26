package com.kalawatch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.data.Rute
import com.kalawatch.geo.formatJarak
import com.kalawatch.nav.NavRepository
import com.kalawatch.nav.Panah
import com.kalawatch.nav.Pengaturan
import com.kalawatch.nav.Rekam
import com.kalawatch.nav.formatKm
import com.kalawatch.nav.formatWaktu
import com.kalawatch.nav.kalimat
import com.kalawatch.nav.panahDari

/** Isi jendela kecil saat aplikasi ditinggalkan: peta yang mengikuti posisi dan satu baris yang paling perlu dilihat. */
@Composable
fun LayarMengambang() {
    val ctx = LocalContext.current
    val lapisan = remember { Pengaturan(ctx).lapisan() }
    val kendali = remember { KendaliPeta() }
    val posisi by NavRepository.posisi.collectAsState()
    val sesi by NavRepository.sesi.collectAsState()
    val k by NavRepository.kemajuan.collectAsState()
    val ulang by NavRepository.menghitungUlang.collectAsState()
    val macet by NavRepository.macet.collectAsState()
    val rekam by Rekam.kini.collectAsState()
    val s = sesi; val r = rekam
    Column(Modifier.fillMaxSize().background(Malam)) {
        if (s == null && r == null) {
            Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) { Text("Sudah selesai", fontSize = 15.sp, color = Siang, textAlign = TextAlign.Center) }
            return
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s != null) GambarPanah(k?.let { panahDari(it.manuver) } ?: Panah.LURUS, Modifier.size(30.dp))
            Column(Modifier.padding(start = if (s != null) 8.dp else 0.dp)) {
                Text(if (s != null) (if (ulang) "Cari rute" else k?.let { formatJarak(it.jarakKeManuver) } ?: "GPS…") else "${formatKm(r!!.jarakM)} km",
                    fontFamily = Judul, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = Emas, maxLines = 1)
                Text(if (s != null) k?.manuver?.let { it.nama.ifBlank { kalimat(it) } } ?: s.namaTujuan else r!!.aba ?: (formatWaktu(r.durasiMs / 1000) + (r.detak?.let { ", $it bpm" } ?: "")),
                    fontSize = 11.sp, color = Siang, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val sepanjang = k?.sepanjang ?: 0.0
        val depan = macet?.takeIf { s != null && it.rute === s.rute }?.diDepan(sepanjang).orEmpty()
        depan.firstOrNull { it.penting && it.mulai - sepanjang < 3_000 }?.let {
            Text(com.kalawatch.data.kalimatMacet(it, sepanjang).first, Modifier.fillMaxWidth().background(Bahaya).padding(horizontal = 10.dp, vertical = 3.dp), color = Malam, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        val jejak = remember(r?.titik?.size, s == null) { if (s == null && r != null && r.titik.size >= 2) Rute(r.rute, r.jarakM, 0.0, emptyList()) else null }
        val p = posisi
        NeonMap(
            kendali, if (s != null) k?.titikDiRute ?: p?.titik else p?.titik,
            if (s != null) p?.arah ?: k?.arahRute?.toFloat() ?: 0f else p?.arah ?: 0f,
            s?.rute ?: jejak, s?.tujuan, k?.manuver?.lokasi?.takeIf { s != null }, navigasi = s != null,
            Modifier.weight(1f).fillMaxWidth(), lapisan = lapisan, zoomNavigasi = 16.2, macet = depan.map { it.titik },
        ) {}
    }
}

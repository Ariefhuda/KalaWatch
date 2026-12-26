package com.kalawatch.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalawatch.link.Setelan
import com.kalawatch.sehat.Asisten
import com.kalawatch.sehat.Gudang
import com.kalawatch.sehat.HariSehat
import com.kalawatch.sehat.Temuan
import com.kalawatch.sehat.Tingkat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalTime

private fun warna(t: Tingkat): Color = when (t) { Tingkat.PERHATIAN -> Detak; Tingkat.SARAN -> Emas; Tingkat.BAIK -> Tenang; Tingkat.INFO -> Redup }
private fun nama(t: Tingkat) = when (t) { Tingkat.PERHATIAN -> "Perlu dicek"; Tingkat.SARAN -> "Saran"; Tingkat.BAIK -> "Baik"; Tingkat.INFO -> "Info" }

/** Data dua bulan terakhir, dimuat ulang tiap ada sinkron. */
@Composable
fun ingatHariSehat(): List<HariSehat>? {
    val ctx = LocalContext.current
    val versi by Gudang.versi.collectAsState()
    // Umur mengubah zona detak, jadi beban latihannya dihitung ulang.
    val h by produceState<List<HariSehat>?>(null, versi) { value = withContext(Dispatchers.IO) { Asisten.muat(Gudang.ambil(ctx), Setelan(ctx).umur) } }
    return h
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LayarAsisten(kembali: () -> Unit) {
    val ctx = LocalContext.current
    val fokus = LocalFocusManager.current
    val set = remember { Setelan(ctx) }
    val hari = ingatHariSehat()
    var tanya by rememberSaveable { mutableStateOf("") }
    var ditanya by rememberSaveable { mutableStateOf<String?>(null) }
    var pengingat by remember { mutableStateOf(set.pengingatSehat) }
    var bagikan by remember { mutableStateOf(false) }
    var pagi by remember { mutableStateOf(set.kabarPagi) }
    var umur by remember { mutableStateOf(set.umur.takeIf { it > 0 }?.toString().orEmpty()) }
    val jam = LocalTime.now().hour

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState())) {
        KepalaKembali("Asisten kesehatan", kembali)
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val h = hari ?: return@Column
            fun kirim(q: String) { if (q.isNotBlank()) { ditanya = q.trim(); tanya = ""; fokus.clearFocus() } }
            OutlinedTextField(
                tanya, { tanya = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(28.dp),
                placeholder = { Text("Tanya soal data jammu", color = Redup) },
                trailingIcon = { IconButton(onClick = { kirim(tanya) }, enabled = tanya.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Kirim", tint = if (tanya.isBlank()) Redup else Emas) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { kirim(tanya) }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Emas, unfocusedBorderColor = Color(0xFF34322E), cursorColor = Emas, focusedTextColor = Siang, unfocusedTextColor = Siang),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Gimana kondisiku?", "Kesiapanku?", "Boleh lari hari ini?", "Tidurku cukup?", "Oksigen darahku?").forEach { q ->
                    SuggestionChip({ kirim(q) }, { Text(q, color = Siang, fontSize = 14.sp) })
                }
            }
            ditanya?.let { q ->
                Column(Modifier.fillMaxWidth().background(Color(0xFF161616), RoundedCornerShape(20.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(q, fontSize = 14.sp, color = Redup)
                    Text(Asisten.jawab(q, h, set.targetLangkah, jam), fontSize = 16.sp, color = Siang, lineHeight = 23.sp)
                }
            }
            BagianKesiapan(h)
            JudulBagian("Temuan hari ini")
            Column { Asisten.nilai(h, set.targetLangkah, jam).forEach { BarisTemuan(it) } }
            BagianPola(h)
            BagianLaporan(h)
            JudulBagian("Pengaturan")
            OutlinedTextField(
                umur, { umur = it.filter(Char::isDigit).take(3); val n = umur.toIntOrNull() ?: 0; if (n == 0 || n in 10..100) { set.umur = n; Gudang.berubah() } }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp),
                label = { Text("Umur") }, supportingText = { Text("Untuk menghitung zona detak. Hanya disimpan di HP ini.", color = Redup) },
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { fokus.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Emas, unfocusedBorderColor = Color(0xFF34322E), cursorColor = Emas, focusedTextColor = Siang, unfocusedTextColor = Siang, focusedLabelColor = Emas, unfocusedLabelColor = Redup),
            )
            BarisSakelar("Kesiapan tiap pagi", pagi, "Skor kesiapan muncul di jam sekali sehari, setelah kamu bangun dan datanya tersinkron.") { pagi = it; set.kabarPagi = it }
            BarisSakelar("Ingatkan lewat jam", pengingat, "Jam bergetar kalau ada angka yang perlu dicek, paling banyak sekali sehari untuk tiap jenis.") { pengingat = it; set.pengingatSehat = it }
            TombolGaris("Bahas dengan aplikasi AI") { bagikan = true }
            Text("Asisten ini membandingkan angka dengan kebiasaanmu sendiri, langsung di HP tanpa internet. ${Asisten.BATAS}", fontSize = 13.sp, color = Redup, lineHeight = 19.sp)
        }
    }
    if (bagikan) AlertDialog(
        onDismissRequest = { bagikan = false }, containerColor = Color(0xFF161616),
        title = { Text("Bagikan ringkasan 14 hari?") },
        text = { Text("Aplikasi yang kamu pilih akan menerima angka langkah, detak, oksigen, stres, tidur, dan menit olahraga. Nama, lokasi, dan rute tidak ikut.", color = Redup) },
        confirmButton = { TextButton({
            bagikan = false
            val teks = Asisten.ringkasanTeks(hari.orEmpty(), set.targetLangkah)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, teks), "Pilih aplikasi AI"))
        }) { Text("Pilih aplikasi", color = Emas) } },
        dismissButton = { TextButton({ bagikan = false }) { Text("Batal", color = Siang) } },
    )
}

@Composable
private fun BarisTemuan(t: Temuan) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.padding(top = 7.dp).size(9.dp).background(warna(t.tingkat), CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(t.judul, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Siang)
                Text(t.isi, fontSize = 14.sp, color = Redup, lineHeight = 20.sp)
            }
            Text(nama(t.tingkat), fontSize = 12.sp, color = Redup, modifier = Modifier.align(Alignment.Top).padding(top = 3.dp))
        }
        HorizontalDivider(color = Garis)
    }
}

package com.kalawatch.link

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Membuat watchface "Kala Peta" dengan gambar peta sendiri.
 *
 * Cetakannya dibuat sekali dengan compiler Mi Create (Redmi Watch 3, 390×450): latar layar penuh,
 * jam digital di atas. Latarnya pola garis supaya compiler menyediakan ruang gambar 30 sampai 37 KB.
 * Jam menerima file yang lebih besar tetapi gambarnya tidak tampil, jadi ukurannya sengaja dijaga kecil.
 * Di sini hanya isi ruang gambar itu yang ditimpa dengan peta, dengan panjang byte
 * yang persis sama, jadi susunan file tetap identik dengan hasil compiler (file ini tidak punya
 * checksum internal: dua build yang beda satu piksel hanya beda satu byte).
 * kala_luncur punya panah posisi beranimasi yang bingkainya ikut ditimpa. Pembuatnya di alat/buat_cetakan_watchface.py.
 */
object WatchfacePeta {
    const val LEBAR = 390
    const val TINGGI = 450

    /** Posisi kepala gambar latar di cetakan: tipe, kompresi, -, lebar, tinggi, ukuran, data. */
    fun offsetLatar(d: ByteArray): Int {
        val kepala = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(3).put(4).putShort(0).putShort(LEBAR.toShort()).putShort(TINGGI.toShort()).array()
        val cocok = (0x100 until minOf(0x1000, d.size - 16)).filter { i ->
            kepala.indices.all { it == 2 || it == 3 || d[i + it] == kepala[it] } && MAGIC_RLE.indices.all { d[i + 12 + it] == MAGIC_RLE[it] }
        }
        return cocok.singleOrNull() ?: throw Galat("Cetakan tidak dikenal")
    }
    // Sama dengan alat/buat_cetakan_watchface.py.
    const val BINGKAI = 12
    const val DETIK_BINGKAI = 0.2
    const val PANAH_LEBAR = 56
    const val PANAH_TINGGI = 64
    /** Jarak pusat panah ke tepi bingkai. */
    private const val TEPI_X = 14
    private const val TEPI_Y = 17

    /** Rentang data RLE (tanpa kepala 8 byte) tiap bingkai panah. Kosong = cetakan diam. */
    fun bingkai(d: ByteArray): List<IntRange> {
        val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        val kepala = ((PANAH_LEBAR * PANAH_TINGGI * 4) shl 4) or 4
        val awal = (0x200 until d.size - 8).filter { i -> d[i] == MAGIC_RLE[0] && MAGIC_RLE.indices.all { d[i + it] == MAGIC_RLE[it] } && b.getInt(i + 4) == kepala }
        if (awal.isEmpty()) return emptyList()
        if (awal.size != BINGKAI) throw Galat("Jumlah bingkai panah tidak cocok")
        val n = awal[1] - awal[0]
        if (awal.zipWithNext().any { (x, y) -> y - x != n }) throw Galat("Ukuran bingkai panah tidak seragam")
        return awal.map { it + 8 until it + n }
    }

    /** Letak x,y animasi di tabel elemen. Cetakannya memakai penanda 301, 297. */
    private fun offsetLetak(d: ByteArray): Int {
        val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        return (0x100 until 0x1000).singleOrNull { d[it - 1].toInt() == 4 && b.getShort(it).toInt() == 301 && b.getShort(it + 2).toInt() == 297 }
            ?: throw Galat("Letak panah tidak ditemukan")
    }

    /**
     * Kotak animasi (kiri, atas) dan letak panah di tiap bingkainya. Panah mengikuti [jalur] (piksel layar);
     * kalau jalurnya keluar dari kotak, panah menunggu di tepi sampai peta berikutnya datang.
     */
    fun susunBingkai(jalur: List<Pair<Int, Int>>): Triple<Int, Int, List<Pair<Int, Int>>> {
        var x0 = jalur[0].first; var x1 = x0; var y0 = jalur[0].second; var y1 = y0
        val pakai = ArrayList<Pair<Int, Int>>()
        for (t in jalur) {
            val nx0 = minOf(x0, t.first); val nx1 = maxOf(x1, t.first); val ny0 = minOf(y0, t.second); val ny1 = maxOf(y1, t.second)
            if (nx1 - nx0 > PANAH_LEBAR - 2 * TEPI_X || ny1 - ny0 > PANAH_TINGGI - 2 * TEPI_Y) break
            x0 = nx0; x1 = nx1; y0 = ny0; y1 = ny1; pakai.add(t)
        }
        val kiri = (x0 - TEPI_X).coerceIn(0, LEBAR - PANAH_LEBAR); // Kotaknya tidak boleh masuk ke panel tulisan di bawah.
        val atas = (y0 - TEPI_Y).coerceIn(0, TINGGI - 116 - PANAH_TINGGI)
        return Triple(kiri, atas, List(BINGKAI) { i -> val (x, y) = pakai[minOf(i, pakai.lastIndex)]; x - kiri to y - atas })
    }

    /** Panah putih bertepi gelap, digambar per piksel supaya tepinya tegas dan hemat ukuran. */
    private fun panah(cx: Int, cy: Int, dasar: IntArray): IntArray {
        fun dalam(x: Double, y: Double, t: Double): Boolean {
            val dy = y - cy; val dx = kotlin.math.abs(x - cx)
            if (dy < -t || dx > t * 0.72) return false
            val sisi = (dy + t) / (1.8 * t) * 0.72 * t        // tepi luar melebar dari puncak
            val bawah = t * 0.38 + dx / (0.72 * t) * 0.42 * t // lekuk di bagian bawah
            return dx <= sisi && dy <= bawah
        }
        return IntArray(PANAH_LEBAR * PANAH_TINGGI) { i ->
            val x = (i % PANAH_LEBAR).toDouble(); val y = (i / PANAH_LEBAR).toDouble()
            if (dalam(x, y + 0.5, 12.5)) 0xFFF2F0EA.toInt() else if (dalam(x, y, 17.0)) 0xFF07080D.toInt() else dasar[i]
        }
    }

    /** Potongan latar di bawah kotak panah, persis seperti yang tampil di jam (setelah dibulatkan ke RGB565). */
    private fun potongan(mentah: ByteArray, kiri: Int, atas: Int) = IntArray(PANAH_LEBAR * PANAH_TINGGI) { i ->
        val o = 2 * ((atas + i / PANAH_LEBAR) * LEBAR + kiri + i % PANAH_LEBAR)
        val v = (mentah[o].toInt() and 0xff) or ((mentah[o + 1].toInt() and 0xff) shl 8)
        val r = v shr 11; val g = (v shr 5) and 63; val b = v and 31
        (0xff shl 24) or ((r shl 3 or (r shr 2)) shl 16) or ((g shl 2 or (g shr 4)) shl 8) or (b shl 3 or (b shr 2))
    }

    /** Gabungkan potongan mendatar yang lebih pendek dari [min] ke warna di kirinya. */
    private fun ratakan(px: IntArray, min: Int): IntArray {
        val out = px.copyOf()
        for (y in 0 until PANAH_TINGGI) {
            var x = 0; val o = y * PANAH_LEBAR
            while (x < PANAH_LEBAR) {
                var j = x + 1
                while (j < PANAH_LEBAR && px[o + j] == px[o + x]) j++
                if (x > 0 && j - x < min) for (k in x until j) out[o + k] = out[o + x - 1]
                x = j
            }
        }
        return out
    }

    private fun keBgra(px: IntArray) = ByteArray(px.size * 4) { i -> (px[i / 4] shr (8 * (i % 4))).toByte() }

    private const val OFFSET_ID = 0x28
    private val MAGIC_RLE = byteArrayOf(0xe0.toByte(), 0x21, 0xa5.toByte(), 0x5a)

    open class Galat(pesan: String) : Exception(pesan)
    /** Gambarnya tidak muat tanpa dirusak; perlu digambar ulang dengan isi lebih sedikit. */
    class TerlaluRumit(val kali: Double) : Galat("Peta terlalu rumit untuk layar jam")

    /**
     * @param cetakan salah satu isi assets/watchface
     * @param piksel ARGB, LEBAR×TINGGI
     * @param id 9 digit
     * @param luncur letak panah di tiap bingkai animasi; diabaikan kalau cetakannya diam
     */
    fun buat(cetakan: ByteArray, piksel: IntArray, id: String, luncur: List<Pair<Int, Int>> = emptyList(), maksTipis: Int = 16): ByteArray {
        if (piksel.size != LEBAR * TINGGI) throw Galat("Ukuran gambar harus ${LEBAR}x$TINGGI")
        if (!id.matches(Regex("^\\d{9}$"))) throw Galat("ID harus 9 digit")
        if (FileWatchface.periksa(cetakan) == null) throw Galat("Cetakan rusak")
        val bb = ByteBuffer.wrap(cetakan).order(ByteOrder.LITTLE_ENDIAN)
        val offset = offsetLatar(cetakan)
        val tipe = cetakan[offset].toInt() and 0xff
        val komp = cetakan[offset + 1].toInt() and 0xff
        val w = bb.getShort(offset + 4).toInt() and 0xffff
        val h = bb.getShort(offset + 6).toInt() and 0xffff
        val n = bb.getInt(offset + 8)
        if (tipe != 3 || komp != 4 || w != LEBAR || h != TINGGI) throw Galat("Cetakan tidak dikenal ($tipe/$komp ${w}x$h)")
        val awal = offset + 12
        if (!cetakan.copyOfRange(awal, awal + 4).contentEquals(MAGIC_RLE)) throw Galat("Kepala RLE tidak cocok")

        // Peta disederhanakan ke sedikit warna rata, lalu garis-garis tipisnya digabung bertahap sampai muat.
        val rata = palet(piksel)
        var mentah = ByteArray(0)
        var aliran: ByteArray? = null
        for (tipis in 1..maksTipis) {
            mentah = keRgb565(if (tipis == 1) rata else haluskan(rata, tipis))
            aliran = rleTepat(mentah, n - 8)
            if (aliran != null) break
        }
        if (aliran == null) throw TerlaluRumit(perintah(mentah) / ((n - 8) / 3.0))
        val hasil = cetakan.copyOf()
        aliran.copyInto(hasil, awal + 8)
        id.toByteArray(Charsets.US_ASCII).copyInto(hasil, OFFSET_ID)
        val tempat = bingkai(cetakan)
        val letak = if (tempat.isEmpty()) -1 else offsetLetak(cetakan)
        if (tempat.isNotEmpty()) {
            val (kiri, atas, isi) = susunBingkai(luncur.ifEmpty { listOf(LEBAR / 2 to 288) })
            ByteBuffer.wrap(hasil).order(ByteOrder.LITTLE_ENDIAN).putShort(letak, kiri.toShort()).putShort(letak + 2, atas.toShort())
            val dasar = potongan(mentah, kiri, atas)
            tempat.forEachIndexed { i, r ->
                var m = ByteArray(0); var a: ByteArray? = null; var tipis = 1
                while (a == null && tipis <= PANAH_LEBAR) {
                    m = keBgra(panah(isi[i].first, isi[i].second, ratakan(dasar, tipis)))
                    a = rleTepat(m, r.last + 1 - r.first, 4); tipis += if (tipis < 6) 1 else 8
                }
                if (a == null) throw Galat("Bingkai panah tidak muat")
                a.copyInto(hasil, r.first)
                if (!uraiRle(hasil.copyOfRange(r.first - 8, r.last + 1)).contentEquals(m)) throw Galat("Verifikasi panah gagal")
            }
        }

        // Periksa ulang sebelum dikirim ke jam: gambar harus terbaca kembali persis sama,
        // dan semua byte lain (selain ID) harus sama dengan cetakan.
        if (!uraiRle(hasil.copyOfRange(awal, awal + n)).contentEquals(mentah)) throw Galat("Verifikasi gambar gagal")
        for (i in hasil.indices) {
            val diGambar = i in (awal + 8) until (awal + n)
            val diId = i in OFFSET_ID until OFFSET_ID + 9
            if (!diGambar && !diId && (letak < 0 || i !in letak until letak + 4) && tempat.none { i in it } && hasil[i] != cetakan[i]) throw Galat("Verifikasi susunan gagal di $i")
        }
        if (FileWatchface.periksa(hasil)?.first != id) throw Galat("Verifikasi ID gagal")
        return hasil
    }

    /** RGB565 little endian, pembulatan sama dengan compiler (floor(x·max/255)). */
    fun keRgb565(px: IntArray): ByteArray {
        val out = ByteArray(px.size * 2)
        for (i in px.indices) {
            val p = px[i]
            val r = ((p shr 16) and 0xff) * 31 / 255
            val g = ((p shr 8) and 0xff) * 63 / 255
            val b = (p and 0xff) * 31 / 255
            val v = (r shl 11) or (g shl 5) or b
            out[2 * i] = (v and 0xff).toByte()
            out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }

    /** Warna di layar jam: latar, taman, air, gedung, jalan, rute, tulisan, belokan. */
    private val PALET = intArrayOf(0x07080D, 0x10241B, 0x14305C, 0x3C445C, 0x6A738C, 0x98A1B8, 0xF6C453, 0xF2F0EA, 0x6C7BFF)

    /** Tiap piksel diganti warna palet terdekat. */
    fun palet(px: IntArray): IntArray {
        val ingat = HashMap<Int, Int>()
        return IntArray(px.size) { i ->
            val p = px[i] and 0xffffff
            ingat.getOrPut(p) {
                PALET.minByOrNull { w ->
                    val r = (w shr 16) - (p shr 16); val g = ((w shr 8) and 0xff) - ((p shr 8) and 0xff); val b = (w and 0xff) - (p and 0xff)
                    r * r + g * g + b * b
                }!!
            }
        }
    }

    /** Potongan mendatar yang lebih pendek dari [min] piksel ikut warna di kirinya. Panel tulisan di bawah tidak disentuh. */
    fun haluskan(px: IntArray, min: Int): IntArray {
        val out = px.copyOf()
        for (y in 0 until TINGGI - 116) {
            var x = 0
            while (x < LEBAR) {
                val o = y * LEBAR
                var j = x + 1
                while (j < LEBAR && px[o + j] == px[o + x]) j++
                if (x > 0 && j - x < min) for (k in x until j) out[o + k] = out[o + x - 1]
                x = j
            }
        }
        return out
    }

    /**
     * Kompresi RLE LVGL yang panjangnya tepat [target] byte, memakai bentuk perintah yang sama dengan compiler:
     * 0x81 + piksel untuk satu piksel, c (2..127) + piksel untuk pengulangan. Tiap perintah satu byte ditambah satu piksel ([satuan] byte).
     * Kekurangan ditutup dengan memecah pengulangan. Null kalau gambarnya tidak muat.
     */
    fun rleTepat(mentah: ByteArray, target: Int, satuan: Int = 2): ByteArray? {
        val n = mentah.size / satuan; val u = satuan + 1
        fun sama(a: Int, b: Int): Boolean { for (k in 0 until satuan) if (mentah[satuan * a + k] != mentah[satuan * b + k]) return false; return true }
        val panjang = ArrayList<Int>()
        var i = 0
        while (i < n) {
            var j = i + 1
            while (j < n && j - i < 127 && sama(j, i)) j++
            panjang.add(j - i); i = j
        }
        if (target % u != 0) return null
        var kurang = target / u - panjang.size
        if (kurang < 0 || target / u > n) return null
        val out = ByteArray(target)
        var o = 0; var pos = 0
        fun tulis(c: Int) {
            out[o++] = (if (c == 1) 0x81 else c).toByte(); for (k in 0 until satuan) out[o++] = mentah[satuan * pos + k]; pos += c
        }
        for (p in panjang) {
            val pecah = minOf(p - 1, kurang); kurang -= pecah
            val potong = pecah + 1
            for (k in 0 until potong) tulis(p / potong + if (k < p % potong) 1 else 0)
        }
        if (o != target || pos != n) throw Galat("Encoder salah hitung")
        return out
    }

    /** Jumlah perintah RLE paling sedikit untuk gambar RGB565 ini. */
    private fun perintah(m: ByteArray): Int {
        var jumlah = 0; var i = 0; val n = m.size / 2
        while (i < n) {
            var j = i + 1
            while (j < n && j - i < 127 && m[2 * j] == m[2 * i] && m[2 * j + 1] == m[2 * i + 1]) j++
            jumlah++; i = j
        }
        return jumlah
    }

    /** Pengurai RLE LVGL v2 (sama dengan decompressLvglRleV2 di Gadgetbridge), termasuk kepala 8 byte. */
    fun uraiRle(d: ByteArray): ByteArray {
        val potong = (d[4].toInt() and 0xf).let { if (it == 0) 1 else it }
        val ukuran = (ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).getInt(4) shr 4) and 0xfffffff
        val out = ByteArray(ukuran)
        var o = 0; var i = 8
        while (i < d.size) {
            val c = d[i++].toInt() and 0xff
            val k = c and 0x7f
            if (o + potong * k > out.size) throw Galat("RLE meluap")
            if (c and 0x80 != 0) {
                System.arraycopy(d, i, out, o, potong * k); i += potong * k; o += potong * k
            } else {
                repeat(k) { System.arraycopy(d, i, out, o, potong); o += potong }
                i += potong
            }
        }
        if (o != ukuran) throw Galat("RLE kurang")
        return out
    }
}

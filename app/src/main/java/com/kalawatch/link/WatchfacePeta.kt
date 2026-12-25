package com.kalawatch.link

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Membuat watchface "Kala Peta" dengan gambar peta sendiri.
 *
 * Cetakannya dibuat sekali dengan compiler Mi Create (Redmi Watch 3, 390×450): latar layar penuh,
 * jam digital di atas. Sebagian latarnya diisi pola acak supaya compiler menyediakan ruang gambar
 * sekitar 100 KB (peta biasanya butuh 50-60 KB). Di sini hanya isi ruang gambar itu yang ditimpa dengan peta, dengan panjang byte
 * yang persis sama, jadi susunan file tetap identik dengan hasil compiler (file ini tidak punya
 * checksum internal: dua build yang beda satu piksel hanya beda satu byte).
 * kala_nav dan kala_lari punya denyut posisi yang berganti tiap detik; pembuatnya di alat/buat_cetakan_watchface.py.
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
    private const val OFFSET_ID = 0x28
    private val MAGIC_RLE = byteArrayOf(0xe0.toByte(), 0x21, 0xa5.toByte(), 0x5a)

    class Galat(pesan: String) : Exception(pesan)

    /**
     * @param cetakan salah satu isi assets/watchface
     * @param piksel ARGB, LEBAR×TINGGI
     * @param id 9 digit
     */
    fun buat(cetakan: ByteArray, piksel: IntArray, id: String): ByteArray {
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

        // Peta yang sangat ramai disederhanakan warnanya bertahap sampai muat di ruang cetakan.
        var mentah = ByteArray(0)
        var aliran: ByteArray? = null
        for (topeng in intArrayOf(0xffffff, 0xf0f0f0, 0xe0e0e0, 0xc0c0c0)) {
            mentah = keRgb565(if (topeng == 0xffffff) piksel else IntArray(piksel.size) { piksel[it] and topeng })
            aliran = rleTepat(mentah, n - 8)
            if (aliran != null) break
        }
        if (aliran == null) throw Galat("Peta terlalu rumit untuk layar jam")
        val hasil = cetakan.copyOf()
        aliran.copyInto(hasil, awal + 8)
        id.toByteArray(Charsets.US_ASCII).copyInto(hasil, OFFSET_ID)

        // Periksa ulang sebelum dikirim ke jam: gambar harus terbaca kembali persis sama,
        // dan semua byte lain (selain ID) harus sama dengan cetakan.
        if (!uraiRle(hasil.copyOfRange(awal, awal + n)).contentEquals(mentah)) throw Galat("Verifikasi gambar gagal")
        for (i in hasil.indices) {
            val diGambar = i in (awal + 8) until (awal + n)
            val diId = i in OFFSET_ID until OFFSET_ID + 9
            if (!diGambar && !diId && hasil[i] != cetakan[i]) throw Galat("Verifikasi susunan gagal di $i")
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

    /**
     * Kompresi RLE LVGL (satuan 2 byte) yang panjangnya tepat [target] byte.
     * Perintah: c < 0x80 = ulangi satu piksel c kali (3 byte); c >= 0x80 = salin (c and 0x7f) piksel.
     * Kekurangan byte ditutup dengan memecah perintah, bukan byte pengisi, jadi hasilnya tetap RLE yang sah.
     * Null kalau gambarnya tidak muat.
     */
    fun rleTepat(mentah: ByteArray, target: Int): ByteArray? {
        val n = mentah.size / 2
        fun px(i: Int) = (mentah[2 * i].toInt() and 0xff) or ((mentah[2 * i + 1].toInt() and 0xff) shl 8)
        // Positif = ulang, negatif = salin.
        val perintah = ArrayList<Int>()
        var salin = 0
        fun tutupSalin() { while (salin > 0) { val l = minOf(salin, 127); perintah.add(-l); salin -= l } }
        var i = 0
        while (i < n) {
            var j = i + 1
            while (j < n && j - i < 127 && px(j) == px(i)) j++
            if (j - i >= 3) { tutupSalin(); perintah.add(j - i) } else salin += j - i
            i = j
        }
        tutupSalin()
        var sisa = target - perintah.sumOf { (if (it > 0) 3 else 1 - 2 * it).toInt() }
        if (sisa < 0) return null

        val hasil = ArrayList<Int>(perintah.size)
        // Sisakan 0..2 byte untuk dipecah dari blok salin (+1 per pecahan).
        val bisaPecah = perintah.sumOf { if (it < 0) minOf(2, -it - 1) else 0 }
        if (bisaPecah < 2 && sisa % 3 != 0) return null
        var pecah = sisa % 3
        var ulang = sisa / 3
        for (p in perintah) {
            if (p > 0) {
                val lepas = minOf(p - 1, ulang)
                repeat(lepas) { hasil.add(1) }
                ulang -= lepas
                hasil.add(p - lepas)
            } else {
                var l = -p
                while (pecah > 0 && l > 1) { hasil.add(-1); l--; pecah-- }
                hasil.add(-l)
            }
        }
        // Masih kurang (gambar hampir tanpa pengulangan): pecah blok salin.
        var tambah = ulang * 3 + pecah
        val akhir = if (tambah == 0) hasil else ArrayList<Int>(hasil.size + tambah).also { a ->
            for (p in hasil) {
                var l = -p
                if (p < 0) while (tambah > 0 && l > 1) { a.add(-1); l--; tambah-- }
                a.add(if (p < 0) -l else p)
            }
        }
        if (tambah > 0) return null

        val out = ByteArray(target)
        var o = 0; var pos = 0
        for (p in akhir) {
            if (p > 0) {
                out[o++] = p.toByte(); out[o++] = mentah[2 * pos]; out[o++] = mentah[2 * pos + 1]; pos += p
            } else {
                val l = -p
                out[o++] = (0x80 or l).toByte()
                System.arraycopy(mentah, 2 * pos, out, o, 2 * l); o += 2 * l; pos += l
            }
        }
        if (o != target || pos != n) throw Galat("Encoder salah hitung")
        return out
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

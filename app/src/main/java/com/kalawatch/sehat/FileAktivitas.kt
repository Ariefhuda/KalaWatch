package com.kalawatch.sehat

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/** Penanda 7 byte untuk satu file aktivitas di jam (port dari XiaomiActivityFileId, Gadgetbridge, AGPL-3.0). */
data class IdFile(val waktu: Long, val zona: Int, val versi: Int, val olahraga: Boolean, val sub: Int, val detail: Int) {
    fun keByte(): ByteArray = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(waktu.toInt()).put(zona.toByte()).put(versi.toByte())
        .put((((if (olahraga) 1 else 0) shl 7) or (sub shl 2) or detail).toByte()).array()

    val kunci: String get() = keByte().joinToString("") { "%02x".format(it) }

    companion object {
        const val RINCI = 0
        const val RINGKAS = 1
        const val GPS = 2

        const val HARIAN = 0x00
        const val TIDUR_TAHAP = 0x03
        const val UKUR_MANUAL = 0x06
        const val TIDUR = 0x08

        fun baca(b: ByteArray, dari: Int = 0): IdFile {
            val bb = ByteBuffer.wrap(b, dari, 7).slice().order(ByteOrder.LITTLE_ENDIAN)
            val w = bb.int.toLong() and 0xffffffffL
            val z = bb.get().toInt(); val v = bb.get().toInt() and 0xff; val f = bb.get().toInt() and 0xff
            return IdFile(w, z, v, f shr 7 == 1, (f and 0x7f) shr 2, f and 3)
        }

        fun bacaDaftar(b: ByteArray): List<IdFile> =
            if (b.size % 7 != 0) emptyList()
            else (0 until b.size / 7).map { baca(b, it * 7) }.filter { it.waktu != 0L || it.versi != 0 }
    }
}

/** Satu menit data. Null = jam tidak mengukur. */
data class Menit(val waktu: Long, val langkah: Int, val kalori: Int, val jarakM: Int, val detak: Int?, val spo2: Int?, val stres: Int?)

data class Ukur(val waktu: Long, val jenis: Int, val nilai: Int) {
    companion object { const val DETAK = 1; const val SPO2 = 2; const val STRES = 3 }
}

data class TahapTidur(val waktu: Long, val jenis: Int) {
    companion object { const val LELAP = 2; const val RINGAN = 3; const val REM = 4; const val BANGUN = 5 }
}

/** Durasi dalam menit, waktu dalam detik epoch. */
data class Tidur(
    val mulai: Long, val selesai: Long, val total: Int, val lelap: Int, val ringan: Int, val rem: Int, val bangun: Int,
    val tahap: List<TahapTidur>,
)

data class RingkasOlahraga(
    val jenis: String, val selesai: Long, val aktif: Long, val jarakM: Int, val kalori: Int,
    val langkah: Int, val detakRata: Int, val detakMaks: Int,
)

data class TitikGps(val waktu: Long, val lat: Double, val lon: Double)

/** Pengurai file aktivitas. Semua murni (tanpa Android) supaya bisa diuji. Null = versi belum dikenal. */
object Pengurai {
    /** File utuh: 7 byte ID, 1 byte kosong, isi, CRC32. */
    fun sah(b: ByteArray): Boolean {
        if (b.size < 13) return false
        val crc = CRC32().apply { update(b, 0, b.size - 4) }.value.toInt()
        return crc == ByteBuffer.wrap(b, b.size - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun isi(b: ByteArray): ByteBuffer =
        ByteBuffer.wrap(b, 8, b.size - 12).slice().order(ByteOrder.LITTLE_ENDIAN)

    private fun ByteBuffer.u8() = get().toInt() and 0xff
    private fun ByteBuffer.u16() = short.toInt() and 0xffff
    private fun ByteBuffer.u32() = int.toLong() and 0xffffffffL
    private fun bit(h: ByteArray, i: Int) = h[i / 8].toInt() and (1 shl (7 - i % 8)) != 0

    /** Pembaca kelompok: tiap kelompok punya nibble di kepala; bit tertinggi = ada, 3 bit sisanya = bagian yang sah. */
    private class Kelompok(val kepala: ByteArray, val b: ByteBuffer) {
        var g = -1; var bit = 0; var nilai = 0
        private fun nibble(): Int { val x = kepala[g / 2].toInt() and 0xff; return if (g % 2 == 0) x shr 4 else x and 0xf }
        fun ulang() { g = -1 }
        fun lanjut(n: Int): Boolean {
            g++
            if (g >= kepala.size * 2 || nibble() and 8 == 0) return false
            bit = n
            nilai = if (n == 8) b.get().toInt() and 0xff else b.short.toInt() and 0xffff
            return true
        }
        fun ada(i: Int) = nibble() and (1 shl (2 - i)) != 0
        fun ambil(geser: Int, n: Int) = (nilai ushr (bit - geser - n)) and ((1 shl n) - 1)
    }

    fun harian(id: IdFile, data: ByteArray): List<Menit>? {
        val panjangKepala = when (id.versi) { 1, 2 -> 4; 3 -> 5; 4 -> 6; else -> return null }
        val b = isi(data)
        if (b.remaining() < panjangKepala) return emptyList()
        val h = ByteArray(panjangKepala).also { b.get(it) }
        val k = Kelompok(h, b)
        val hasil = ArrayList<Menit>()
        var t = id.waktu
        try {
            while (b.hasRemaining()) {
                val awal = b.position()
                k.ulang()
                var langkah = 0; var kal = 0; var jarak = 0
                var detak: Int? = null; var spo2: Int? = null; var stres: Int? = null
                var ekstra = 0
                if (k.lanjut(16)) { if (k.ada(1)) ekstra = k.ambil(1, 1); if (k.ada(2)) langkah = k.ambil(2, 14) }
                if (k.lanjut(8) && k.ada(1)) kal = k.ambil(2, 6)
                k.lanjut(8)
                if (k.lanjut(16) && k.ada(0)) jarak = k.ambil(0, 16)
                if (k.lanjut(8) && k.ada(0)) detak = k.ambil(0, 8).takeIf { it in 25..240 }
                k.lanjut(8)
                k.lanjut(16)
                if (id.versi >= 3) {
                    if (k.lanjut(8) && k.ada(0)) spo2 = k.ambil(0, 8).takeIf { it in 50..100 }
                    if (k.lanjut(8) && k.ada(0)) stres = k.ambil(0, 8).takeIf { it in 1..100 }
                }
                if (ekstra == 1) b.get()
                if (id.versi >= 4) { k.lanjut(16); k.lanjut(16) }
                if (b.position() == awal) break // kepala kosong: jangan berputar tanpa akhir
                hasil += Menit(t, langkah, kal, jarak, detak, spo2, stres)
                t += 60
            }
        } catch (_: java.nio.BufferUnderflowException) { /* menit terakhir belum lengkap */ }
        return hasil
    }

    fun manual(id: IdFile, data: ByteArray): List<Ukur>? {
        val b = isi(data)
        val hasil = ArrayList<Ukur>()
        if (id.versi == 1) {
            if (!b.hasRemaining()) return hasil
            b.get()
            while (b.remaining() >= 6) { val t = b.u32(); val j = b.u8(); val n = b.u8(); if (j in 1..3 && n > 0) hasil += Ukur(t, j, n) }
            return hasil
        }
        if (id.versi != 2) return null
        while (b.remaining() >= 5) {
            val t = b.u32(); val x = b.u8(); val pjg = x shr 4; val j = x and 0xf
            if (pjg > b.remaining()) break
            val n = when (pjg) { 1 -> b.u8(); 2 -> b.u16(); else -> { b.position(b.position() + pjg); 0 } }
            if (j in 1..3 && n in 1..254) hasil += Ukur(t, j, n)
        }
        return hasil
    }

    /** File tahap tidur (sub 3) versi 2. */
    fun tidurTahap(id: IdFile, data: ByteArray): Tidur? {
        if (id.versi != 2) return null
        val b = isi(data)
        if (b.remaining() < 29) return null
        b.position(7)
        val total = b.u16(); val mulai = b.u32(); val selesai = b.u32()
        b.position(b.position() + 3)
        val lelap = b.u16(); val ringan = b.u16(); val rem = b.u16(); val bangun = b.u16()
        b.get()
        if (mulai == 0L || selesai <= mulai || total == 0) return null
        val tahap = ArrayList<TahapTidur>()
        while (b.remaining() >= 5) tahap += TahapTidur(b.u32(), b.u8())
        return Tidur(mulai, selesai, total, lelap, ringan, rem, bangun, tahap)
    }

    /** File tidur (sub 8): waktu tidur, sampel detak/SpO2, lalu paket ringkasan (16) dan tahap (17). */
    fun tidur(id: IdFile, data: ByteArray): Tidur? {
        val pjgKepala = when (id.versi) { in 1..4 -> 1; 5 -> 2; else -> return null }
        val b = isi(data)
        if (b.remaining() < pjgKepala + 9 + when (id.versi) { 5 -> 18; 4 -> 1; else -> 0 }) return null
        val h = ByteArray(pjgKepala).also { b.get(it) }
        var i = 0
        b.get(); i++
        val mulai = b.u32(); i++
        val selesai = b.u32(); i++
        if (id.versi >= 4) { if (bit(h, i)) b.get(); i++ }
        if (id.versi >= 5) { b.position(b.position() + 17); i += 5 }
        var total = 0; var lelap = 0; var ringan = 0; var rem = 0; var bangun = 0
        val tahap = ArrayList<TahapTidur>()
        fun lewatiSampel(ukuran: Int) {
            b.short
            val n = b.u16()
            if (n > 0) { if (id.versi >= 2) b.int; b.position(b.position() + n * ukuran) }
        }
        try {
            if (bit(h, i)) lewatiSampel(1); i++
            if (bit(h, i)) lewatiSampel(1); i++
            if (id.versi >= 3) { if (bit(h, i)) lewatiSampel(4); i++ }
            while (b.remaining() >= 17) {
                // Paket diawali 0xFFFCFAFB (little endian)
                if (!cariPaket(b)) break
                b.get()
                val t = b.long
                b.get()
                val tipe = b.u8()
                val pjg = (b.u8() shl 8) or b.u8()
                if (tipe in TANPA_ISI) continue
                val d = ByteArray(pjg).also { b.get(it) }
                val bb = ByteBuffer.wrap(d) // big endian
                when (tipe) {
                    16 -> {
                        bb.get()
                        total += bb.u16(); bangun += bb.u16(); ringan += bb.u16(); rem += bb.u16(); lelap += bb.u16()
                    }
                    17 -> {
                        var w = t
                        while (bb.remaining() >= 2) {
                            val v = bb.u16()
                            tahap += TahapTidur(w, tahapDari(v shr 12))
                            w += (v and 0xfff) * 60L
                        }
                    }
                }
            }
        } catch (_: java.nio.BufferUnderflowException) {
        } catch (_: IllegalArgumentException) { /* posisi di luar file: pakai yang sudah terbaca */ }
        if (mulai == 0L || selesai <= mulai) return null
        if (total == 0) total = ((selesai - mulai) / 60).toInt()
        return Tidur(mulai, selesai, total, lelap, ringan, rem, bangun, tahap)
    }

    private val TANPA_ISI = setOf(0x2, 0x3, 0x9, 0xc, 0xd, 0xe, 0xf, 0x12)

    private fun cariPaket(b: ByteBuffer): Boolean {
        while (b.remaining() >= 17) {
            val p = b.position()
            if (b.getInt(p) == 0xfffcfafb.toInt()) {
                b.position(p + 4); return true
            }
            b.position(p + 1)
        }
        return false
    }

    private fun tahapDari(x: Int) = when (x) { 0 -> TahapTidur.BANGUN; 1 -> TahapTidur.RINGAN; 2 -> TahapTidur.LELAP; 3 -> TahapTidur.REM; else -> 0 }

    /**
     * Ringkasan olahraga. Panjang kepala berbeda per versi, jadi awal data dicari lewat waktu mulai (yang sama
     * dengan waktu di ID). Susunan dicocokkan dengan file asli Redmi Watch 3 firmware 1.1.40.
     */
    fun ringkasOlahraga(id: IdFile, data: ByteArray): RingkasOlahraga? {
        val d = ByteBuffer.wrap(data, 0, data.size - 4).slice().order(ByteOrder.LITTLE_ENDIAN)
        val awal = (9..24).firstOrNull { it + 40 <= d.limit() && d.getInt(it).toLong() and 0xffffffffL == id.waktu } ?: return null
        fun i32(o: Int) = d.getInt(awal + o)
        fun i16(o: Int) = d.getShort(awal + o).toInt() and 0xffff
        fun i8(o: Int) = d.get(awal + o).toInt() and 0xff
        val selesai = i32(4).toLong() and 0xffffffffL
        val aktif = i32(8).toLong()
        if (selesai < id.waktu || selesai - id.waktu > 48 * 3600 || aktif < 0 || aktif > 48 * 3600) return null
        val luar = id.sub in setOf(0x01, 0x02, 0x06, 0x16, 0x17)
        if (!luar) {
            val nama = when (id.sub) {
                0x03 -> "Treadmill"; 0x07 -> "Sepeda statis"; 0x08 -> "Latihan bebas"; 0x09 -> "Renang"; 0x0B -> "Elips"
                0x0D -> "Dayung"; 0x0E -> "Lompat tali"; 0x10 -> "HIIT"; else -> "Olahraga"
            }
            // Susunan ini pasti hanya untuk latihan bebas dan lompat tali; jenis lain cukup waktunya.
            val rinci = id.sub == 0x08 || id.sub == 0x0E
            return RingkasOlahraga(nama, selesai, aktif, 0, if (rinci) i16(12) else 0, 0, if (rinci) i8(14) else 0, if (rinci) i8(15) else 0)
        }
        // Dua byte sebelum waktu mulai = jenis menurut jam.
        val nama = when (d.getShort(awal - 2).toInt()) { 1 -> "Lari"; 2 -> "Jalan"; 6 -> "Sepeda"; else -> when (id.sub) { 0x01 -> "Lari"; 0x06, 0x17 -> "Sepeda"; else -> "Jalan" } }
        val jarak = i32(16); val kal = i16(20)
        if (jarak < 0 || jarak > 1_000_000) return null
        return when {
            id.sub == 0x16 && id.versi == 2 -> RingkasOlahraga(nama, selesai, aktif, jarak, kal, i32(36), i8(42), i8(43))
            id.sub == 0x17 && id.versi == 2 -> RingkasOlahraga(nama, selesai, aktif, jarak, kal, 0, i8(36), i8(37))
            else -> RingkasOlahraga(nama, selesai, aktif, jarak, kal, 0, 0, 0)
        }
    }

    /**
     * Rincian olahraga per detik. Susunannya dicocokkan dengan file asli Redmi Watch 3 firmware 1.1.40:
     * detak tertinggi, jarak, dan langkahnya sama dengan ringkasan dari jam. Tiap jeda memulai bagian baru.
     */
    private class Susunan(
        val peta: List<Int>, val kepala: Int, val jumlah: Int, val ukuran: Int, val detak: Int,
        val jarak: Int = -1, val meter: Double = 1.0, val langkah: Int = -1,
    )
    private fun susunan(id: IdFile): Susunan? = when (id.sub to id.versi) {
        0x08 to 1 -> Susunan(listOf(0xC0), 8, 0, 2, 0)
        0x0E to 3 -> Susunan(listOf(0xE0), 9, 0, 5, 0)
        0x16 to 2 -> Susunan(listOf(0xEC, 0xCC, 0xC0), 13, 4, 5, 1, jarak = 3, meter = 0.1, langkah = 0)
        0x17 to 1 -> Susunan(listOf(0xCC, 0xCC), 13, 4, 4, 1, jarak = 3)
        else -> null
    }

    /** Null = susunan file ini belum dikenal. */
    fun rinciOlahraga(id: IdFile, data: ByteArray): List<DetikOlahraga>? {
        val s = susunan(id) ?: return null
        val b = isi(data)
        // Bit teratas tiap nibble menandai kolom yang ada; kalau beda, ukuran barisnya juga beda.
        if (b.remaining() < s.peta.size || s.peta.withIndex().any { (i, x) -> b.get(i).toInt() and 0x88 != x and 0x88 }) return null
        var p = s.peta.size
        val hasil = ArrayList<DetikOlahraga>()
        while (b.limit() - p >= s.kepala) {
            val n = b.getInt(p + s.jumlah); val mulai = b.getInt(p + s.jumlah + 4).toLong() and 0xffffffffL
            if (n == 0) break
            p += s.kepala
            if (n < 0 || n.toLong() * s.ukuran > b.limit() - p || mulai < id.waktu - 60 || mulai > id.waktu + 48 * 3600) return null
            for (i in 0 until n) {
                val o = p + i * s.ukuran
                fun u(k: Int) = b.get(o + k).toInt() and 0xff
                hasil += DetikOlahraga(mulai + i, u(s.detak).takeIf { it > 0 }, if (s.jarak >= 0) u(s.jarak) * s.meter else null, if (s.langkah >= 0) u(s.langkah) and 0xf else null)
            }
            p += n * s.ukuran
        }
        return hasil
    }

    fun gps(id: IdFile, data: ByteArray): List<TitikGps>? {
        val ukuran = when (id.versi) { 1 -> 12; 2 -> 18; 3 -> 26; else -> return null }
        val b = isi(data)
        if (!b.hasRemaining()) return emptyList()
        b.get()
        val hasil = ArrayList<TitikGps>()
        while (b.remaining() >= ukuran) {
            val p = b.position()
            val t = b.u32(); val lon = b.float.toDouble(); val lat = b.float.toDouble()
            if ((lat != 0.0 || lon != 0.0) && lat in -90.0..90.0 && lon in -180.0..180.0) hasil += TitikGps(t, lat, lon)
            b.position(p + ukuran)
        }
        return hasil
    }
}

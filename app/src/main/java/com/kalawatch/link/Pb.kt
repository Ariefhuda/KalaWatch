package com.kalawatch.link

import java.io.ByteArrayOutputStream

/**
 * Penulis dan pembaca protobuf mini. Cukup untuk pesan-pesan jam Xiaomi (proto2):
 * varint, sint32 (zigzag), float (fixed32), bytes/string, dan pesan bersarang.
 */
class PbW {
    private val out = ByteArrayOutputStream()

    private fun raw(v: Long) {
        var x = v
        while (true) {
            if (x and 0x7FL.inv() == 0L) { out.write(x.toInt()); return }
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
    }

    private fun tag(field: Int, wire: Int) = raw(((field shl 3) or wire).toLong())

    fun uint(field: Int, v: Long) = apply { tag(field, 0); raw(v) }
    fun uint(field: Int, v: Int) = uint(field, v.toLong() and 0xFFFFFFFFL)
    fun bool(field: Int, v: Boolean) = uint(field, if (v) 1 else 0)
    fun sint(field: Int, v: Int) = apply { tag(field, 0); raw(((v shl 1) xor (v shr 31)).toLong() and 0xFFFFFFFFL) }
    fun float(field: Int, v: Float) = apply {
        tag(field, 5)
        val b = java.lang.Float.floatToIntBits(v)
        for (i in 0 until 4) out.write((b ushr (8 * i)) and 0xFF)
    }
    fun bytes(field: Int, v: ByteArray) = apply { tag(field, 2); raw(v.size.toLong()); out.write(v) }
    fun str(field: Int, v: String) = bytes(field, v.toByteArray(Charsets.UTF_8))
    fun msg(field: Int, m: PbW) = bytes(field, m.toBytes())

    fun toBytes(): ByteArray = out.toByteArray()
}

/** Hasil baca: tiap nomor field menyimpan daftar nilai (Long untuk varint/fixed, ByteArray untuk length-delimited). */
class PbR(bytes: ByteArray) {
    private val fields = HashMap<Int, MutableList<Any>>()

    init {
        var i = 0
        fun varint(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                require(i < bytes.size) { "varint terpotong" }
                val b = bytes[i++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                require(shift < 64) { "varint terlalu panjang" }
            }
        }
        while (i < bytes.size) {
            val key = varint()
            val field = (key ushr 3).toInt()
            val value: Any = when ((key and 7).toInt()) {
                0 -> varint()
                1 -> { var v = 0L; for (k in 0 until 8) v = v or ((bytes[i + k].toLong() and 0xFF) shl (8 * k)); i += 8; v }
                2 -> { val n = varint().toInt(); require(n >= 0 && i + n <= bytes.size) { "panjang salah" }; bytes.copyOfRange(i, i + n).also { i += n } }
                5 -> { var v = 0L; for (k in 0 until 4) v = v or ((bytes[i + k].toLong() and 0xFF) shl (8 * k)); i += 4; v }
                else -> throw IllegalArgumentException("wire type tidak dikenal")
            }
            fields.getOrPut(field) { mutableListOf() }.add(value)
        }
    }

    fun has(f: Int) = fields.containsKey(f)
    fun long(f: Int): Long? = fields[f]?.lastOrNull() as? Long
    fun int(f: Int): Int? = long(f)?.toInt()
    fun bytes(f: Int): ByteArray? = fields[f]?.lastOrNull() as? ByteArray
    fun str(f: Int): String? = bytes(f)?.toString(Charsets.UTF_8)
    fun msg(f: Int): PbR? = bytes(f)?.let { runCatching { PbR(it) }.getOrNull() }
    fun msgs(f: Int): List<PbR> = fields[f].orEmpty().mapNotNull { (it as? ByteArray)?.let { b -> runCatching { PbR(b) }.getOrNull() } }
}

/** Salin pesan protobuf dengan satu bidang diganti; bidang lain (termasuk yang tidak dikenal) tetap utuh. */
fun gantiBidang(pesan: ByteArray, bidang: Int, baru: PbW): ByteArray {
    val keluar = ByteArrayOutputStream()
    var i = 0
    fun varint(): Long {
        var g = 0; var h = 0L
        while (true) { val b = pesan[i++].toInt() and 0xFF; h = h or ((b and 0x7F).toLong() shl g); if (b and 0x80 == 0) return h; g += 7 }
    }
    while (i < pesan.size) {
        val awal = i
        val tag = varint().toInt()
        when (tag and 7) { 0 -> varint(); 1 -> i += 8; 2 -> { val n = varint().toInt(); i += n }; 5 -> i += 4; else -> error("wire ${tag and 7}") }
        if (tag ushr 3 != bidang) keluar.write(pesan, awal, i - awal)
    }
    keluar.write(baru.toBytes())
    return keluar.toByteArray()
}

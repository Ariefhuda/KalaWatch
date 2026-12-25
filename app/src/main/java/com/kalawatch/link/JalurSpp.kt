package com.kalawatch.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.HandlerThread
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Jalur Bluetooth klasik (SPP). Versi 1 memakai bingkai "ba dc fe … ef", versi 2 memakai "a5 a5" + CRC
 * dengan jendela kirim go-back-N. Diport dari XiaomiSppSupport/PacketV1/PacketV2/ProtocolV2
 * milik Gadgetbridge (AGPL-3.0).
 */
@SuppressLint("MissingPermission")
class JalurSpp(
    private val perangkat: BluetoothDevice,
    private val sesi: () -> Sesi?,
    private val p: Jalur.Pendengar,
) : Jalur {
    override val nama get() = if (v2) "Klasik v2" else "Klasik v1"

    private val utas = HandlerThread("kala-spp").apply { start() }
    private val h = Handler(utas.looper)
    private var soket: BluetoothSocket? = null
    @Volatile private var ditutup = false
    private val penyangga = ByteArrayOutputStream()

    private var v2 = false
    private var versiDijawab = false
    private var serialBingkai = 0
    private var penghitungEnk = 0

    // go-back-N untuk versi 2
    private val belumAck = ArrayDeque<Pair<Int, ByteArray>>()
    private var seqBerikut = 0
    private var habisWaktu = 0
    private val kirimUlang = Runnable { waktuHabis() }

    override fun buka() {
        Thread({
            try {
                p.log("Klasik: menyambung ke ${perangkat.address}")
                val s = perangkat.createRfcommSocketToServiceRecord(SPP)
                s.connect()
                soket = s
                p.log("Klasik: tersambung, tanya versi protokol")
                h.post { kirimVersi() }
                val buf = ByteArray(2048)
                val inp = s.inputStream
                while (!ditutup) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    val salinan = buf.copyOf(n)
                    h.post { masuk(salinan) }
                }
                if (!ditutup) p.putus("Koneksi klasik ditutup jam", false)
            } catch (e: Exception) {
                if (!ditutup) p.putus("Klasik gagal: ${e.message}", false)
            }
        }, "kala-spp-baca").start()
    }

    override fun tutup() {
        ditutup = true
        h.removeCallbacksAndMessages(null)
        runCatching { soket?.close() }
        soket = null
        utas.quitSafely()
    }

    private fun tulisMentah(b: ByteArray) {
        try {
            soket?.outputStream?.apply { write(b); flush() }
        } catch (e: Exception) {
            if (!ditutup) p.putus("Gagal menulis: ${e.message}", false)
        }
    }

    // ---------------- versi ----------------
    private fun kirimVersi() {
        // kanal 0 (versi), flag 0x80 + butuh-jawaban 0x40, opcode READ, serial 0, data polos, tanpa isi
        tulisMentah(byteArrayOf(0xba.toByte(), 0xdc.toByte(), 0xfe.toByte(), 0x00, 0xC0.toByte(), 3, 0, 0, 0, 0, 0xef.toByte()))
        serialBingkai = 1
        h.postDelayed({ if (!versiDijawab) aturVersi(ByteArray(0)) }, 5_000)
    }

    private fun aturVersi(isi: ByteArray) {
        if (versiDijawab) return
        versiDijawab = true
        p.log("Klasik: versi ${isi.hex(8).ifEmpty { "(tidak dijawab, anggap v1)" }}")
        if (isi.isNotEmpty() && isi[0] >= 2) {
            v2 = true
            serialBingkai = 0
            tulisMentah(bingkaiV2(2, 0, SESI_V2))
        } else {
            p.siapAuth()
        }
    }

    // ---------------- kirim ----------------
    override fun kirim(perintah: ByteArray, auth: Boolean) {
        h.post {
            if (v2) kirimV2(perintah, auth) else kirimV1(perintah, auth)
        }
    }

    private fun kirimV1(perintah: ByteArray, auth: Boolean) {
        var isi = perintah
        val tipeData: Int
        if (auth) {
            tipeData = 2
        } else {
            tipeData = 1
            val s = sesi()
            if (s != null && s.terenkripsi) {
                penghitungEnk++
                val enk = s.enkripsi(isi, penghitungEnk)
                isi = ByteBuffer.allocate(enk.size + 2).order(ByteOrder.LITTLE_ENDIAN).putShort(penghitungEnk.toShort()).put(enk).array()
            }
        }
        val b = ByteBuffer.allocate(11 + isi.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put(0xba.toByte()).put(0xdc.toByte()).put(0xfe.toByte())
        b.put(2) // PROTO_TX
        b.put(0x80.toByte())
        b.putShort((isi.size + 3).toShort())
        b.put(2) // SEND
        b.put((serialBingkai++ and 0xFF).toByte())
        b.put(tipeData.toByte())
        b.put(isi)
        b.put(0xef.toByte())
        tulisMentah(b.array())
    }

    override fun kirimData(potongan: ByteArray): Boolean {
        val s = sesi() ?: return false
        h.post {
            if (v2) {
                // kanal DATA (2), opcode terenkripsi
                val muatan = byteArrayOf(2, 2) + s.enkripsiV2(potongan)
                val seq = seqBerikut
                seqBerikut = (seqBerikut + 1) and 0xFF
                val bingkai = bingkaiV2(3, seq, muatan)
                belumAck.addLast(seq to bingkai)
                tulisMentah(bingkai)
                pasangWaktu()
            } else {
                val isi = s.enkripsi(potongan, 0)
                val b = ByteBuffer.allocate(11 + isi.size).order(ByteOrder.LITTLE_ENDIAN)
                b.put(0xba.toByte()).put(0xdc.toByte()).put(0xfe.toByte())
                b.put(5) // MASS
                b.put(0x80.toByte())
                b.putShort((isi.size + 3).toShort())
                b.put(2)
                b.put((serialBingkai++ and 0xFF).toByte())
                b.put(1) // terenkripsi
                b.put(isi)
                b.put(0xef.toByte())
                tulisMentah(b.array())
            }
        }
        return true
    }

    private fun kirimV2(perintah: ByteArray, auth: Boolean) {
        val opcode = if (auth) 1 else 2
        val s = sesi()
        val isi = if (opcode == 2 && s != null) s.enkripsiV2(perintah) else perintah
        val muatan = byteArrayOf(1, opcode.toByte()) + isi // kanal PROTOBUF = 1
        val seq = seqBerikut
        seqBerikut = (seqBerikut + 1) and 0xFF
        val bingkai = bingkaiV2(3, seq, muatan)
        belumAck.addLast(seq to bingkai)
        while (belumAck.size > 128) belumAck.removeFirst()
        tulisMentah(bingkai)
        pasangWaktu()
    }

    private fun pasangWaktu() {
        h.removeCallbacks(kirimUlang)
        if (belumAck.isNotEmpty()) h.postDelayed(kirimUlang, 10_000)
    }

    private fun waktuHabis() {
        if (belumAck.isEmpty()) { habisWaktu = 0; return }
        if (++habisWaktu >= 3) { p.putus("Jam tidak membalas (3x)", false); return }
        p.log("Klasik v2: kirim ulang ${belumAck.size} bingkai")
        belumAck.forEach { tulisMentah(it.second) }
        pasangWaktu()
    }

    private fun ack(seq: Int) {
        if (belumAck.none { it.first == seq }) return
        while (true) { val f = belumAck.removeFirst(); if (f.first == seq) break }
        habisWaktu = 0
        pasangWaktu()
    }

    // ---------------- terima ----------------
    private fun masuk(data: ByteArray) {
        penyangga.write(data)
        while (true) {
            val buf = penyangga.toByteArray()
            if (buf.isEmpty()) return
            val pakai = if (v2) uraiV2(buf) else uraiV1(buf)
            when {
                pakai == 0 -> return
                pakai > 0 -> buang(pakai)
                else -> { // tidak valid: lompat ke awal bingkai berikutnya
                    val awal = if (v2) 0xa5.toByte() else 0xba.toByte()
                    val i = (1 until buf.size).firstOrNull { buf[it] == awal } ?: buf.size
                    buang(i)
                }
            }
        }
    }

    private fun buang(n: Int) {
        val buf = penyangga.toByteArray()
        penyangga.reset()
        if (n < buf.size) penyangga.write(buf, n, buf.size - n)
    }

    /** Mengembalikan jumlah byte terpakai, 0 kalau belum lengkap, -1 kalau tidak valid. */
    private fun uraiV1(buf: ByteArray): Int {
        if (buf.size < 11) return 0
        if (buf[0] != 0xba.toByte() || buf[1] != 0xdc.toByte() || buf[2] != 0xfe.toByte()) {
            // Jawaban versi dari jam v2 bisa sudah berbingkai a5 a5
            return -1
        }
        val panjang = u16(buf, 5)
        val total = panjang + 8
        if (buf.size < total) return 0
        if (buf[total - 1] != 0xef.toByte()) return -1
        val kanal = buf[3].toInt() and 0x0F
        val tipeData = buf[9].toInt() and 0xFF
        val isi = buf.copyOfRange(10, total - 1)
        when (kanal) {
            0 -> aturVersi(isi)
            1, 2 -> {
                val s = sesi()
                val polos = if (tipeData == 1 && s != null && s.terenkripsi) s.dekripsi(isi) else isi
                p.terima(polos)
            }
            3 -> {
                val s = sesi()
                p.dataAktivitas(if (tipeData == 1 && s != null && s.terenkripsi) s.dekripsi(isi) else isi)
            }
            else -> p.log("Kanal $kanal: ${isi.hex(24)}")
        }
        return total
    }

    private fun uraiV2(buf: ByteArray): Int {
        if (buf.size < 8) return 0
        if (buf[0] != 0xa5.toByte() || buf[1] != 0xa5.toByte()) return -1
        val tipe = buf[2].toInt() and 0x0F
        val seq = buf[3].toInt() and 0xFF
        val panjang = u16(buf, 4)
        val crc = u16(buf, 6)
        val total = 8 + panjang
        if (buf.size < total) return 0
        val isi = buf.copyOfRange(8, total)
        if (crc16(isi) != crc) { p.log("Klasik v2: CRC salah"); return total }
        when (tipe) {
            2 -> { p.log("Klasik v2: sesi dibuka"); p.siapAuth() }
            3 -> {
                if (isi.size >= 2) {
                    val kanal = isi[0].toInt() and 0x0F
                    val opcode = isi[1].toInt() and 0xFF
                    val muatan = isi.copyOfRange(2, isi.size)
                    runCatching {
                        val s = sesi()
                        val polos = if (opcode == 2 && s != null) s.dekripsiV2(muatan) else muatan
                        if (kanal == 1) p.terima(polos) else p.log("Kanal v2 $kanal: ${polos.size} byte")
                    }.onFailure { p.log("Gagal memproses data: ${it.message}") }
                }
                tulisMentah(bingkaiV2(1, seq, ByteArray(0)))
            }
            1 -> ack(seq)
            0 -> { // NACK: seq = yang diharapkan jam
                ack((seq - 1) and 0xFF)
                if (belumAck.firstOrNull()?.first == seq) { belumAck.forEach { tulisMentah(it.second) }; pasangWaktu() }
            }
        }
        return total
    }

    companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

        /** START_SESSION_REQUEST, versi 1.0.0, bingkai maks 0xfc00, jendela 32, batas waktu 10000 ms */
        private val SESI_V2 = byteArrayOf(
            1, 1, 3, 0, 1, 0, 0, 2, 2, 0, 0, 0xfc.toByte(), 3, 2, 0, 0x20, 0, 4, 2, 0, 0x10, 0x27,
        )

        fun bingkaiV2(tipe: Int, seq: Int, isi: ByteArray): ByteArray =
            ByteBuffer.allocate(8 + isi.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(0xa5.toByte()).put(0xa5.toByte()).put((tipe and 0x0F).toByte()).put((seq and 0xFF).toByte())
                .putShort(isi.size.toShort()).putShort(crc16(isi).toShort()).put(isi).array()

        /** CRC-16/ARC, sama dengan calculatePayloadChecksum di Gadgetbridge. */
        fun crc16(data: ByteArray): Int {
            var crc = 0
            for (b in data) {
                for (j in 0 until 8) {
                    crc = crc shl 1
                    if ((((crc shr 16) and 1) xor ((b.toInt() shr j) and 1)) == 1) crc = crc xor 0x8005
                }
            }
            return Integer.reverse(crc) ushr 16
        }
    }
}

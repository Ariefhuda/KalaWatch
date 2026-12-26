package com.kalawatch.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Jalur BLE versi 1 (layanan fe95, karakteristik 0051/0052/0053/0055), dengan potongan paket dan ACK.
 * Diport dari XiaomiBleProtocolV1 + XiaomiCharacteristicV1 milik Gadgetbridge (AGPL-3.0).
 */
@SuppressLint("MissingPermission")
class JalurBle(
    private val ctx: Context,
    private val perangkat: BluetoothDevice,
    private val sesi: () -> Sesi?,
    private val p: Jalur.Pendengar,
) : Jalur {
    override val nama = "BLE"

    private val utas = HandlerThread("kala-ble").apply { start() }
    private val h = Handler(utas.looper)
    private var gatt: BluetoothGatt? = null
    private var tulis: Kanal? = null
    private var baca: Kanal? = null
    private var aktivitas: Kanal? = null
    private var unggah: Kanal? = null
    @Volatile private var ditutup = false

    // ---- antrean operasi GATT (Android hanya boleh satu operasi berjalan) ----
    private val antreanOp = ArrayDeque<Pair<String, () -> Boolean>>()
    private var opJalan: String? = null
    private val batasWaktuOp = Runnable { p.log("Operasi \"$opJalan\" tidak dijawab, lanjut"); opSelesai() }

    private fun op(nama: String, aksi: () -> Boolean): Boolean = h.post { antreanOp.addLast(nama to aksi); jalankanOp() }
    private fun jalankan(aksi: () -> Unit): Boolean = op("tugas") { aksi(); false }

    private fun jalankanOp() {
        while (opJalan == null) {
            val (nama, aksi) = antreanOp.removeFirstOrNull() ?: return
            val menunggu = runCatching { aksi() }.onFailure { p.log("Gagal $nama: ${it.message}") }.getOrDefault(false)
            if (menunggu) {
                opJalan = nama
                h.postDelayed(batasWaktuOp, 5_000)
            }
        }
    }

    private fun opSelesai(): Unit { h.post {
        h.removeCallbacks(batasWaktuOp)
        opJalan = null
        jalankanOp()
    } }

    override fun buka() {
        p.log("BLE: menyambung ke ${perangkat.address}")
        gatt = perangkat.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE)
    }

    override fun tutup() {
        ditutup = true
        h.removeCallbacksAndMessages(null)
        runCatching { gatt?.disconnect(); gatt?.close() }
        gatt = null
        utas.quitSafely()
    }

    override fun kirim(perintah: ByteArray, auth: Boolean) {
        h.post { tulis?.tulis(perintah) }
    }

    override fun authSelesai() {
        h.post { listOfNotNull(baca, tulis, aktivitas, unggah).forEach { it.reset() } }
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
            if (ditutup) return
            if (state == BluetoothProfile.STATE_CONNECTED) {
                p.log("BLE: tersambung, mencari layanan")
                h.post { g.discoverServices() }
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                p.putus("BLE terputus (status $status)", false)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            h.post { siapkan(g) }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) h.post {
                p.log("BLE: MTU $mtu")
                listOfNotNull(baca, tulis, aktivitas, unggah).forEach { it.maxTulis = mtu - 3 }
            }
            opSelesai()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { opSelesai() }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) p.log("BLE: tulis gagal status $status")
            opSelesai()
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val salinan = value.copyOf()
            h.post { kanalUntuk(c.uuid)?.masuk(salinan) }
        }

        @Deprecated("Android 12 ke bawah")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION") val v = c.value?.copyOf() ?: return
            h.post { kanalUntuk(c.uuid)?.masuk(v) }
        }
    }

    private fun kanalUntuk(u: UUID) = listOfNotNull(baca, tulis, aktivitas, unggah).firstOrNull { it.ch.uuid == u }

    private fun siapkan(g: BluetoothGatt) {
        val svc = g.getService(SVC)
        val c51 = svc?.getCharacteristic(CH_BACA)
        val c52 = svc?.getCharacteristic(CH_TULIS)
        val c53 = svc?.getCharacteristic(CH_AKTIVITAS)
        val c55 = svc?.getCharacteristic(CH_UNGGAH)
        if (c51 == null || c52 == null || c53 == null) {
            p.putus("Jam tidak punya layanan BLE fe95, coba Bluetooth klasik", true)
            return
        }
        baca = Kanal(c51, "baca") { p.terima(it) }
        tulis = Kanal(c52, "tulis") { p.terima(it) }
        aktivitas = Kanal(c53, "aktivitas") { p.dataAktivitas(it) }
        unggah = c55?.let { Kanal(it, "unggah") { _ -> }.apply { naikNonce = false } }

        op("MTU") { g.requestMtu(512) }
        listOfNotNull(c52, c51, c53, c55).forEach { c -> op("notifikasi ${c.uuid.toString().substring(4, 8)}") { aktifkanNotif(g, c) } }
        jalankan { p.log("BLE: siap, mulai autentikasi"); p.siapAuth() }
    }

    private fun aktifkanNotif(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: return false
        val nilai = if (c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 &&
            c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0
        ) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, nilai) == android.bluetooth.BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION") run { d.value = nilai; g.writeDescriptor(d) }
        }
    }

    private fun tulisMentah(c: BluetoothGattCharacteristic, data: ByteArray) {
        op("tulis ${data.size}B") {
            val g = gatt ?: return@op false
            val tipe = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 &&
                c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
            ) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, data, tipe) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION") run { c.writeType = tipe; c.value = data; g.writeCharacteristic(c) }
            }
        }
    }

    /** Satu karakteristik dengan protokol potongan/ACK-nya sendiri. Semua dipanggil di utas [h]. */
    private inner class Kanal(val ch: BluetoothGattCharacteristic, val label: String, val penerima: (ByteArray) -> Unit) {
        var naikNonce = true
        var maxTulis = 244
        private var maxTulisPesan = 244
        private var indexEnk = 0
        private var jumlahPotong = 0
        private val potongan = HashMap<Int, ByteArray>()
        private val antrean = ArrayDeque<ByteArray>()
        private var tungguAck = false
        private var kirimPotongan = false
        private var sekarang: ByteArray? = null
        private val mintaUlang = Runnable { mintaPotonganHilang() }

        fun reset() {
            jumlahPotong = 0
            indexEnk = 1 // 0 dipakai autentikasi
            potongan.clear()
            antrean.clear()
            tungguAck = false
            kirimPotongan = false
            sekarang = null
            h.removeCallbacks(mintaUlang)
        }

        fun tulis(data: ByteArray) {
            antrean.addLast(data)
            kirimBerikut()
        }

        private fun kirimBerikut() {
            if (tungguAck || kirimPotongan) return
            var data = antrean.removeFirstOrNull() ?: return
            val s = sesi()
            val enk = s != null && s.terenkripsi
            if (enk) data = s!!.enkripsi(data, if (naikNonce) indexEnk else 0)
            maxTulisPesan = maxTulis
            if (data.size + 6 > maxTulisPesan) {
                if (enk && naikNonce) {
                    data = ByteBuffer.allocate(2 + data.size).order(ByteOrder.LITTLE_ENDIAN).putShort(indexEnk++.toShort()).put(data).array()
                }
                sekarang = data
                kirimPotongan = true
                val n = Math.ceil(data.size / (maxTulisPesan - 2).toDouble()).toInt()
                tulisMentah(ch, ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(0).put(0).put((if (enk) 1 else 0).toByte()).putShort(n.toShort()).array())
            } else {
                val b = ByteBuffer.allocate((if (enk) 6 else 4) + data.size).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(0).put(2).put((if (enk) 1 else 2).toByte())
                if (enk) b.putShort((if (naikNonce) indexEnk++ else 0).toShort())
                b.put(data)
                sekarang = data
                tungguAck = true
                tulisMentah(ch, b.array())
            }
        }

        private fun kirimPotong(i: Int, ukuran: Int) {
            val data = sekarang ?: return
            val awal = i * ukuran
            val akhir = minOf((i + 1) * ukuran, data.size)
            if (awal >= akhir) return
            val potong = ByteArray(2 + akhir - awal)
            potong[0] = ((i + 1) and 0xFF).toByte(); potong[1] = (((i + 1) shr 8) and 0xFF).toByte()
            data.copyInto(potong, 2, awal, akhir)
            tulisMentah(ch, potong)
        }

        private fun mintaPotonganHilang() {
            if (jumlahPotong <= 0) return
            val hilang = (1..jumlahPotong).filter { !potongan.containsKey(it) }
            val n = minOf(hilang.size, (maxTulis - 4) / 2)
            val b = ByteBuffer.allocate(4 + n * 2).order(ByteOrder.LITTLE_ENDIAN).putShort(0).put(1).put(5)
            hilang.take(n).forEach { b.putShort(it.toShort()) }
            tulisMentah(ch, b.array())
        }

        fun masuk(v: ByteArray) {
            if (v.size < 2) return
            val b = ByteBuffer.wrap(v).order(ByteOrder.LITTLE_ENDIAN)
            val idx = b.short.toInt() and 0xFFFF
            if (idx != 0) {
                if (idx > jumlahPotong) return
                potongan[idx] = ByteArray(b.remaining()).also { b.get(it) }
                h.removeCallbacks(mintaUlang); h.postDelayed(mintaUlang, 5_000)
                if (potongan.size == jumlahPotong) {
                    h.removeCallbacks(mintaUlang)
                    tulisMentah(ch, byteArrayOf(0, 0, 1, 0))
                    val utuh = (1..jumlahPotong).fold(ByteArray(0)) { acc, i -> acc + (potongan[i] ?: ByteArray(0)) }
                    jumlahPotong = 0; potongan.clear()
                    val s = sesi()
                    serahkan(if (s != null && s.terenkripsi) s.dekripsi(utuh) else utuh)
                }
                return
            }
            if (!b.hasRemaining()) return
            when (b.get().toInt()) {
                0 -> { // awal pesan berpotong
                    b.get()
                    jumlahPotong = b.short.toInt() and 0xFFFF
                    potongan.clear()
                    tulisMentah(ch, byteArrayOf(0, 0, 1, 1))
                }
                1 -> { // ACK potongan
                    val sub = if (b.hasRemaining()) b.get().toInt() else -1
                    when (sub) {
                        0, 2 -> {
                            if (sub == 2) p.log("Jam menolak pesan berpotong ($label)")
                            sekarang = null; kirimPotongan = false; kirimBerikut()
                        }
                        1 -> {
                            val data = sekarang ?: return
                            val ukuran = maxTulisPesan - 2
                            var i = 0
                            while (i * ukuran < data.size) { kirimPotong(i, ukuran); i++ }
                        }
                        5 -> {
                            val sisa = ByteArray(b.remaining()).also { b.get(it) }
                            if (sisa.isEmpty() && maxTulis != maxTulisPesan) {
                                sekarang?.let { antrean.addFirst(it) }
                                sekarang = null; kirimPotongan = false; kirimBerikut()
                            } else {
                                var j = 0
                                while (j + 1 < sisa.size) { kirimPotong(u16(sisa, j) - 1, maxTulisPesan - 2); j += 2 }
                            }
                        }
                    }
                }
                2 -> { // perintah tunggal
                    tulisMentah(ch, byteArrayOf(0, 0, 3, 0))
                    val enk = b.get().toInt()
                    val isi = ByteArray(b.remaining()).also { b.get(it) }
                    val s = sesi()
                    serahkan(if (enk == 1 && s != null) s.dekripsi(isi) else isi)
                }
                3 -> { // ACK perintah tunggal
                    val hasil = if (b.hasRemaining()) b.get().toInt() else 0
                    if (hasil != 0) p.log("Jam menolak perintah ($label), kode $hasil")
                    sekarang = null; tungguAck = false; kirimBerikut()
                }
            }
        }

        private fun serahkan(data: ByteArray) {
            runCatching { penerima(data) }.onFailure { p.log("Gagal memproses pesan $label: ${it.message}") }
        }
    }

    companion object {
        val SVC: UUID = UUID.fromString("0000fe95-0000-1000-8000-00805f9b34fb")
        val CH_BACA: UUID = UUID.fromString("00000051-0000-1000-8000-00805f9b34fb")
        val CH_TULIS: UUID = UUID.fromString("00000052-0000-1000-8000-00805f9b34fb")
        val CH_AKTIVITAS: UUID = UUID.fromString("00000053-0000-1000-8000-00805f9b34fb")
        val CH_UNGGAH: UUID = UUID.fromString("00000055-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}

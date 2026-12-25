package com.kalawatch.link

/** Jalur fisik ke jam: BLE (fe95) atau Bluetooth klasik (SPP). */
interface Jalur {
    val nama: String

    /** Membuka koneksi. Memanggil [Pendengar.siapAuth] kalau sudah boleh memulai autentikasi. */
    fun buka()

    /** Kirim Command protobuf. [auth] = true untuk pesan autentikasi (tidak dienkripsi). */
    fun kirim(perintah: ByteArray, auth: Boolean)

    /** Kirim potongan data mentah (unggah gambar/watchface) lewat kanal data. */
    fun kirimData(potongan: ByteArray): Boolean = false

    /** Dipanggil setelah autentikasi selesai (BLE mereset penghitung enkripsi). */
    fun authSelesai() {}

    fun tutup()

    interface Pendengar {
        fun siapAuth()
        fun terima(perintah: ByteArray)
        /** Potongan file aktivitas (sudah didekripsi). */
        fun dataAktivitas(potongan: ByteArray) {}
        fun putus(alasan: String, cobaJalurLain: Boolean)
        fun log(pesan: String)
    }
}

fun ByteArray.hex(max: Int = 64): String {
    val s = take(max).joinToString(" ") { "%02x".format(it) }
    return if (size > max) "$s … (${size}B)" else s
}

fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)

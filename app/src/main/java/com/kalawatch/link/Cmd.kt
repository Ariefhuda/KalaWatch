package com.kalawatch.link

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Perintah protobuf untuk jam. Nomor field mengikuti xiaomi.proto di Gadgetbridge (AGPL-3.0).
 * Command { type=1; subtype=2; auth=3; system=4; notification=9; status=100 }
 */
object Cmd {
    const val AUTH = 1
    const val SYSTEM = 2
    const val NOTIF = 7
    const val UNGGAH = 22
    const val WF = 4
    const val CUACA = 10
    const val WF_DAFTAR = 0
    const val WF_PAKAI = 1
    const val WF_HAPUS = 2
    const val WF_PASANG = 4
    /** Dikirim jam setelah file selesai diterima dan dipasang. */
    const val WF_TERPASANG = 5

    const val NOTIF_HAPUS = 1
    const val NOTIF_IKON_MINTA = 15
    const val NOTIF_IKON_TANYA = 16
    const val UNGGAH_MULAI = 0
    const val TIPE_IKON = 50
    const val TIPE_WATCHFACE = 16

    const val AUTH_NONCE = 26
    const val AUTH_KONFIRM = 27

    const val SYS_BATERAI = 1
    const val SYS_INFO = 2
    const val SYS_JAM = 3
    const val SYS_CARI_HP = 17
    const val SYS_CARI_JAM = 18

    fun polos(type: Int, subtype: Int): ByteArray = PbW().uint(1, type).uint(2, subtype).toBytes()

    fun nonce(nonce: ByteArray): ByteArray =
        PbW().uint(1, AUTH).uint(2, AUTH_NONCE)
            .msg(3, PbW().msg(30, PbW().bytes(1, nonce)))
            .toBytes()

    /** CompanionDevice { unknown1=0; phoneApiLevel; phoneName; unknown3=224; region } */
    fun infoHp(apiLevel: Int, model: String, region: String): ByteArray =
        PbW().uint(1, 0).float(2, apiLevel.toFloat()).str(3, model).uint(4, 224).str(5, region).toBytes()

    fun konfirmasi(nonceTerenkripsi: ByteArray, infoTerenkripsi: ByteArray): ByteArray =
        PbW().uint(1, AUTH).uint(2, AUTH_KONFIRM)
            .msg(3, PbW().msg(32, PbW().bytes(1, nonceTerenkripsi).bytes(2, infoTerenkripsi)))
            .toBytes()

    fun aturJam(sekarang: Calendar = Calendar.getInstance(), tz: TimeZone = TimeZone.getDefault(), format24: Boolean = true): ByteArray {
        val c = sekarang
        val clock = PbW()
            .msg(1, PbW().uint(1, c.get(Calendar.YEAR)).uint(2, c.get(Calendar.MONTH) + 1).uint(3, c.get(Calendar.DATE)))
            .msg(2, PbW().uint(1, c.get(Calendar.HOUR_OF_DAY)).uint(2, c.get(Calendar.MINUTE))
                .uint(3, c.get(Calendar.SECOND)).uint(4, c.get(Calendar.MILLISECOND)))
            .msg(3, PbW().sint(1, c.get(Calendar.ZONE_OFFSET) / 1000 / 60 / 15)
                .sint(2, c.get(Calendar.DST_OFFSET) / 1000 / 60 / 15).str(3, tz.id))
            .bool(4, !format24)
        return PbW().uint(1, SYSTEM).uint(2, SYS_JAM).msg(4, PbW().msg(4, clock)).toBytes()
    }

    /** findDevice: 0 = mulai bergetar, 1 = berhenti. */
    fun cariJam(mulai: Boolean): ByteArray =
        PbW().uint(1, SYSTEM).uint(2, SYS_CARI_JAM).msg(4, PbW().uint(5, if (mulai) 0 else 1)).toBytes()

    fun hentikanCariHp(): ByteArray =
        PbW().uint(1, SYSTEM).uint(2, SYS_CARI_HP).msg(4, PbW().uint(5, 1)).toBytes()

    private val FORMAT_WAKTU = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT)

    /** Notification { notification2(3) { notification3(1) { package, appName, title, unknown4, body, timestamp, id } } } */
    fun notifikasi(id: Int, paket: String, namaApp: String, judul: String, isi: String, waktu: Long = System.currentTimeMillis()): ByteArray {
        val n3 = PbW().str(1, paket).str(2, namaApp).str(3, judul).str(4, "")
            .str(5, isi).str(6, synchronized(FORMAT_WAKTU) { FORMAT_WAKTU.format(Date(waktu)) }).uint(7, id)
        return PbW().uint(1, NOTIF).uint(2, 0).msg(9, PbW().msg(3, PbW().msg(1, n3))).toBytes()
    }

    /** NotificationDismiss(4) { NotificationId(1) { id, package } } */
    fun hapusNotifikasi(id: Int, paket: String): ByteArray =
        PbW().uint(1, NOTIF).uint(2, NOTIF_HAPUS)
            .msg(9, PbW().msg(4, PbW().msg(1, PbW().uint(1, id).str(2, paket)))).toBytes()

    /** Jawaban atas pertanyaan ikon: ikon untuk paket ini tersedia. */
    fun balasIkon(paket: String): ByteArray =
        PbW().uint(1, NOTIF).uint(2, NOTIF_IKON_MINTA).msg(9, PbW().msg(14, PbW().str(1, paket))).toBytes()

    /** Watchface(6) { watchfaceId(2) } untuk pakai/hapus; installStart(6) { id, size } untuk pasang. */
    fun watchfaceDaftar(): ByteArray = polos(WF, WF_DAFTAR)
    fun watchfacePakai(id: String): ByteArray = PbW().uint(1, WF).uint(2, WF_PAKAI).msg(6, PbW().str(2, id)).toBytes()
    fun watchfaceHapus(id: String): ByteArray = PbW().uint(1, WF).uint(2, WF_HAPUS).msg(6, PbW().str(2, id)).toBytes()
    fun watchfacePasang(id: String, ukuran: Int): ByteArray =
        PbW().uint(1, WF).uint(2, WF_PASANG).msg(6, PbW().msg(6, PbW().str(1, id).uint(2, ukuran))).toBytes()

    /** DataUpload(24) { DataUploadRequest(1) { type, md5, size } } */
    fun mintaUnggah(tipe: Int, md5: ByteArray, ukuran: Int): ByteArray =
        PbW().uint(1, UNGGAH).uint(2, UNGGAH_MULAI)
            .msg(24, PbW().msg(1, PbW().uint(1, tipe).bytes(2, md5).uint(3, ukuran))).toBytes()
}

/** Command yang diterima dari jam, sudah diurai seperlunya. */
class Masuk(bytes: ByteArray) {
    private val r = PbR(bytes)
    val type = r.int(1) ?: -1
    val subtype = r.int(2) ?: -1
    val status = r.int(100)

    private val auth = r.msg(3)
    private val verifikasi = auth?.msg(31)
    val nonceJam: ByteArray? = verifikasi?.bytes(1)
    val hmacJam: ByteArray? = verifikasi?.bytes(2)

    private val sys = r.msg(4)
    private val baterai = sys?.msg(2)?.msg(1)
    val levelBaterai: Int? = baterai?.int(1)
    val statusBaterai: Int? = baterai?.int(2)
    private val info = sys?.msg(3)
    val serial: String? = info?.str(1)
    val firmware: String? = info?.str(2)
    val model: String? = info?.str(4)
    val cari: Int? = sys?.int(5)

    private val notif = r.msg(9)
    /** Jam menanyakan ikon untuk paket ini (7/16). */
    val ikonPaket: String? = notif?.msg(16)?.str(1)
    private val ikonMinta = notif?.msg(15)
    val ikonStatus: Int? = ikonMinta?.int(1)
    val ikonFormat: Int? = ikonMinta?.int(2)
    val ikonUkuran: Int? = ikonMinta?.int(3)

    private val wf = r.msg(6)
    val wfStatusPasang: Int? = wf?.int(5)
    /** Daftar watchface: (id, nama, aktif, bisaDihapus) */
    val wfDaftar: List<WfInfo> = wf?.msg(1)?.msgs(1).orEmpty().map {
        WfInfo(it.str(1) ?: "", it.str(2) ?: "", (it.int(3) ?: 0) != 0, (it.int(4) ?: 0) != 0)
    }

    private val unggahAck = r.msg(24)?.msg(2)
    val unggahErr: Int? = unggahAck?.int(2)
    val unggahLanjut: Int = unggahAck?.int(4) ?: 0
    val unggahPotong: Int? = unggahAck?.int(5)
}

data class WfInfo(val id: String, val nama: String, val aktif: Boolean, val bisaDihapus: Boolean)

/** Pemeriksa file watchface Xiaomi (.face/.bin), mengikuti XiaomiFWHelper di Gadgetbridge. */
object FileWatchface {
    /** Mengembalikan (id, nama) kalau file terlihat valid, selain itu null. */
    fun periksa(b: ByteArray): Pair<String, String>? {
        if (b.size < 0x80 || b[0] != 0x5A.toByte() || b[1] != 0xA5.toByte()) return null
        val id = sampaiNol(b, 0x28) ?: return null
        if (!id.matches(Regex("^\\d+$"))) return null
        val nama = if (b[0x68] == 0xff.toByte() && b[0x69] == 0xff.toByte()) "" else sampaiNol(b, 0x68) ?: ""
        return id to nama
    }

    private fun sampaiNol(b: ByteArray, dari: Int): String? {
        var i = dari
        while (i < b.size && b[i] != 0.toByte()) i++
        if (i == dari || i >= b.size) return null
        return String(b, dari, i - dari, Charsets.US_ASCII)
    }
}

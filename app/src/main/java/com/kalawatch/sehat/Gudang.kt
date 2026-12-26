package com.kalawatch.sehat

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.kalawatch.geo.LatLon
import kotlinx.coroutines.flow.MutableStateFlow

/** Satu olahraga: direkam HP ("hp") atau diambil dari jam ("jam"). Waktu dalam detik epoch. */
data class Lari(
    val id: Long, val mulai: Long, val selesai: Long, val jenis: String, val sumber: String,
    val jarakM: Double, val durasi: Long, val titik: List<TitikGps>,
    val kalori: Int = 0, val langkah: Int = 0, val detakRata: Int = 0, val detakMaks: Int = 0,
    /** Hanya diisi saat menyimpan rekaman HP; untuk membaca pakai [Gudang.detikOlahraga]. */
    val detik: List<DetikOlahraga> = emptyList(),
) {
    val rute: List<LatLon> get() = titik.map { LatLon(it.lat, it.lon) }
}

data class RingkasHari(
    val langkah: Int, val kalori: Int, val jarakM: Int,
    val detakTerakhir: Int?, val detakMin: Int?, val detakMaks: Int?, val detakRata: Int?,
    val spo2: Int?, val stres: Int?,
)

/** Penyimpanan lokal. Semua data kesehatan hanya ada di HP ini. Panggil di luar thread utama. */
class Gudang private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "kala.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE berkas(kunci TEXT PRIMARY KEY, waktu INTEGER, data BLOB, terurai INTEGER)")
        db.execSQL("CREATE TABLE menit(waktu INTEGER PRIMARY KEY, langkah INTEGER, kalori INTEGER, jarak INTEGER, detak INTEGER, spo2 INTEGER, stres INTEGER)")
        db.execSQL("CREATE TABLE ukur(waktu INTEGER, jenis INTEGER, nilai INTEGER, PRIMARY KEY(waktu, jenis))")
        db.execSQL("CREATE TABLE tidur(mulai INTEGER PRIMARY KEY, selesai INTEGER, total INTEGER, lelap INTEGER, ringan INTEGER, rem INTEGER, bangun INTEGER, tahap TEXT)")
        db.execSQL("CREATE TABLE lari(id INTEGER PRIMARY KEY AUTOINCREMENT, mulai INTEGER, selesai INTEGER, jenis TEXT, sumber TEXT, jarak REAL, durasi INTEGER, titik TEXT, kalori INTEGER DEFAULT 0, langkah INTEGER DEFAULT 0, detak INTEGER DEFAULT 0, detakmaks INTEGER DEFAULT 0, detik TEXT DEFAULT '', UNIQUE(mulai, sumber))")
    }

    override fun onUpgrade(db: SQLiteDatabase, lama: Int, baru: Int) {
        if (lama < 3) db.execSQL("ALTER TABLE lari ADD COLUMN detik TEXT DEFAULT ''")
        if (lama < 2) {
            listOf("kalori", "langkah", "detak", "detakmaks").forEach { db.execSQL("ALTER TABLE lari ADD COLUMN $it INTEGER DEFAULT 0") }
            // Olahraga dari jam diurai ulang dari file mentahnya.
            db.delete("lari", "sumber='jam'", null)
            val mentah = db.rawQuery("SELECT data FROM berkas", null).semua { it.getBlob(0) }
            mentah.forEach { d -> val id = IdFile.baca(d); if (id.olahraga) simpanOlahraga(db, id, d) }
        }
    }

    /** Ringkasan dan jalur GPS datang sebagai file terpisah; keduanya digabung lewat waktu mulai. */
    private fun simpanOlahraga(db: SQLiteDatabase, id: IdFile, data: ByteArray): Boolean {
        val lama = db.rawQuery("SELECT $KOLOM FROM lari WHERE mulai=? AND sumber='jam'", arrayOf("${id.waktu}")).semua { bacaLari(it) }.firstOrNull()
        when (id.detail) {
            IdFile.RINGKAS -> {
                val r = Pengurai.ringkasOlahraga(id, data) ?: return false
                simpanLari(db, Lari(0, id.waktu, r.selesai, r.jenis, "jam", r.jarakM.toDouble(), r.aktif, lama?.titik.orEmpty(), r.kalori, r.langkah, r.detakRata, r.detakMaks))
            }
            IdFile.GPS -> {
                val t = Pengurai.gps(id, data) ?: return false
                if (t.size < 2) return true
                val dasar = lama ?: Lari(0, id.waktu, t.last().waktu, "Olahraga", "jam", jarakTotal(t), t.last().waktu - t.first().waktu, t)
                simpanLari(db, dasar.copy(titik = t))
            }
        }
        return true
    }

    fun sudahAda(kunci: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM berkas WHERE kunci=? AND terurai=1", arrayOf(kunci)).use { it.moveToFirst() }

    /** Simpan file mentah dan hasil urainya. Mengembalikan false kalau versinya belum dikenal. */
    fun simpanBerkas(id: IdFile, data: ByteArray): Boolean {
        val db = writableDatabase
        var terurai = true
        db.beginTransaction()
        try {
            if (id.olahraga) {
                terurai = simpanOlahraga(db, id, data)
            } else when (id.sub) {
                IdFile.HARIAN -> if (id.detail == IdFile.RINCI) Pengurai.harian(id, data)?.forEach { m ->
                    db.insertWithOnConflict("menit", null, ContentValues().apply {
                        put("waktu", m.waktu); put("langkah", m.langkah); put("kalori", m.kalori); put("jarak", m.jarakM)
                        put("detak", m.detak); put("spo2", m.spo2); put("stres", m.stres)
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                } ?: run { terurai = false }
                IdFile.UKUR_MANUAL -> Pengurai.manual(id, data)?.forEach { u ->
                    db.insertWithOnConflict("ukur", null, ContentValues().apply {
                        put("waktu", u.waktu); put("jenis", u.jenis); put("nilai", u.nilai)
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                } ?: run { terurai = false }
                IdFile.TIDUR_TAHAP -> Pengurai.tidurTahap(id, data)?.let { simpanTidur(db, it) }
                IdFile.TIDUR -> Pengurai.tidur(id, data)?.let { simpanTidur(db, it) }
            }
            db.insertWithOnConflict("berkas", null, ContentValues().apply {
                put("kunci", id.kunci); put("waktu", id.waktu); put("data", data); put("terurai", if (terurai) 1 else 0)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return terurai
    }

    private fun simpanTidur(db: SQLiteDatabase, t: Tidur) {
        // Tidur yang sama bisa dikirim beberapa kali sampai bangun, dan lewat dua jenis file: simpan yang paling lengkap.
        db.rawQuery("SELECT mulai, selesai, length(tahap) FROM tidur WHERE mulai < ? AND selesai > ?", arrayOf("${t.selesai}", "${t.mulai}")).use { c ->
            while (c.moveToNext()) {
                val durLama = c.getLong(1) - c.getLong(0); val durBaru = t.selesai - t.mulai
                val lebihBaik = durBaru > durLama + 60 || (durBaru >= durLama - 60 && t.tahap.isNotEmpty() && c.getInt(2) == 0) || c.getLong(0) == t.mulai && durBaru >= durLama && t.tahap.isNotEmpty()
                if (!lebihBaik) return
            }
        }
        db.delete("tidur", "mulai < ? AND selesai > ?", arrayOf("${t.selesai}", "${t.mulai}"))
        db.insertWithOnConflict("tidur", null, ContentValues().apply {
            put("mulai", t.mulai); put("selesai", t.selesai); put("total", t.total); put("lelap", t.lelap)
            put("ringan", t.ringan); put("rem", t.rem); put("bangun", t.bangun)
            put("tahap", t.tahap.joinToString(";") { "${it.waktu},${it.jenis}" })
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun simpanLari(db: SQLiteDatabase, l: Lari): Long = db.insertWithOnConflict("lari", null, ContentValues().apply {
        put("mulai", l.mulai); put("selesai", l.selesai); put("jenis", l.jenis); put("sumber", l.sumber)
        put("jarak", l.jarakM); put("durasi", l.durasi)
        put("titik", l.titik.joinToString(";") { "${it.waktu},${it.lat},${it.lon}" })
        put("kalori", l.kalori); put("langkah", l.langkah); put("detak", l.detakRata); put("detakmaks", l.detakMaks)
        put("detik", l.detik.joinToString(";") { "${it.waktu},${it.detak ?: 0}" })
    }, SQLiteDatabase.CONFLICT_REPLACE)

    fun tambahLari(l: Lari): Long = simpanLari(writableDatabase, l)
    fun hapusRekaman(mulai: Long) { writableDatabase.delete("lari", "mulai=? AND sumber='hp'", arrayOf("$mulai")) }
    fun hapusLari(id: Long) { writableDatabase.delete("lari", "id=?", arrayOf("$id")) }

    /** Detak per detik: dari file jam, atau dari rekaman HP. Kosong kalau tidak ada. */
    fun detikOlahraga(l: Lari): List<DetikOlahraga> {
        if (l.sumber != "jam") return readableDatabase.rawQuery("SELECT detik FROM lari WHERE mulai=? AND sumber=?", arrayOf("${l.mulai}", l.sumber)).semua { it.getString(0).orEmpty() }
            .firstOrNull().orEmpty().split(';').mapNotNull { s -> s.split(',').takeIf { it.size == 2 }?.let { DetikOlahraga(it[0].toLong(), it[1].toInt().takeIf { n -> n > 0 }) } }
        return readableDatabase.rawQuery("SELECT data FROM berkas WHERE waktu=?", arrayOf("${l.mulai}")).semua { it.getBlob(0) }.firstNotNullOfOrNull { d ->
            val id = IdFile.baca(d)
            if (id.olahraga && id.detail == IdFile.RINCI) Pengurai.rinciOlahraga(id, d)?.takeIf { it.isNotEmpty() } else null
        }.orEmpty()
    }

    fun daftarLari(): List<Lari> = readableDatabase.rawQuery("SELECT $KOLOM FROM lari ORDER BY mulai DESC LIMIT 200", null).semua { bacaLari(it) }

    private fun bacaLari(c: Cursor) = Lari(
        c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4), c.getDouble(5), c.getLong(6),
        c.getString(7).split(';').mapNotNull { s -> s.split(',').takeIf { it.size == 3 }?.let { TitikGps(it[0].toLong(), it[1].toDouble(), it[2].toDouble()) } },
        c.getInt(8), c.getInt(9), c.getInt(10), c.getInt(11),
    )

    fun menit(dari: Long, sampai: Long): List<Menit> =
        readableDatabase.rawQuery("SELECT waktu,langkah,kalori,jarak,detak,spo2,stres FROM menit WHERE waktu>=? AND waktu<? ORDER BY waktu", arrayOf("$dari", "$sampai")).semua { c ->
            Menit(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.angka(4), c.angka(5), c.angka(6))
        }

    fun ukur(jenis: Int, dari: Long, sampai: Long): List<Ukur> =
        readableDatabase.rawQuery("SELECT waktu,jenis,nilai FROM ukur WHERE jenis=? AND waktu>=? AND waktu<? ORDER BY waktu", arrayOf("$jenis", "$dari", "$sampai"))
            .semua { Ukur(it.getLong(0), it.getInt(1), it.getInt(2)) }

    fun tidurSelesaiAntara(dari: Long, sampai: Long): List<Tidur> =
        readableDatabase.rawQuery("SELECT mulai,selesai,total,lelap,ringan,rem,bangun,tahap FROM tidur WHERE selesai>=? AND selesai<? ORDER BY mulai", arrayOf("$dari", "$sampai")).semua { c ->
            Tidur(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6),
                c.getString(7).split(';').mapNotNull { s -> s.split(',').takeIf { it.size == 2 }?.let { TahapTidur(it[0].toLong(), it[1].toInt()) } })
        }

    fun ringkas(dari: Long, sampai: Long): RingkasHari {
        val m = menit(dari, sampai)
        val d = m.mapNotNull { it.detak } 
        fun akhir(jenis: Int, ambil: (Menit) -> Int?): Int? {
            val a = m.lastOrNull { ambil(it) != null }?.let { it.waktu to ambil(it)!! }
            val b = ukur(jenis, dari, sampai).lastOrNull()?.let { it.waktu to it.nilai }
            return listOfNotNull(a, b).maxByOrNull { it.first }?.second
        }
        return RingkasHari(
            m.sumOf { it.langkah }, m.sumOf { it.kalori }, m.sumOf { it.jarakM },
            akhir(Ukur.DETAK) { it.detak }, d.minOrNull(), d.maxOrNull(), if (d.isEmpty()) null else d.average().toInt(),
            akhir(Ukur.SPO2) { it.spo2 }, akhir(Ukur.STRES) { it.stres },
        )
    }

    private fun Cursor.angka(i: Int): Int? = if (isNull(i)) null else getInt(i)
    private fun <T> Cursor.semua(f: (Cursor) -> T): List<T> = use { c -> buildList { while (c.moveToNext()) add(f(c)) } }

    companion object {
        private const val KOLOM = "id,mulai,selesai,jenis,sumber,jarak,durasi,titik,kalori,langkah,detak,detakmaks"
        @Volatile private var satu: Gudang? = null
        fun ambil(ctx: Context): Gudang = satu ?: synchronized(this) { satu ?: Gudang(ctx.applicationContext).also { satu = it } }

        /** Naik setiap ada data baru; layar memuat ulang saat nilainya berubah. */
        val versi = MutableStateFlow(0)
        fun berubah() { versi.value++ }

        fun jarakTotal(t: List<TitikGps>): Double =
            t.zipWithNext { a, b -> com.kalawatch.geo.jarak(LatLon(a.lat, a.lon), LatLon(b.lat, b.lon)) }.sum()
    }
}

package com.kalawatch.link

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mengubah gambar ke format piksel yang diminta jam (nilai format dari XiaomiBitmapUtils, Gadgetbridge). */
object Gambar {
    const val RGB565_LE = 0
    const val RGB565_BE = 1
    const val XRGB8888_LE = 2
    const val ARGB8888_LE = 3
    const val ARGB8565_LE = 7
    const val ABGR8565_LE = 8

    fun dariDrawable(d: Drawable, ukuran: Int): Bitmap {
        val b = Bitmap.createBitmap(ukuran, ukuran, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val lama = d.copyBounds()
        d.setBounds(0, 0, ukuran, ukuran)
        d.draw(c)
        d.bounds = lama
        return b
    }

    fun keFormat(b: Bitmap, format: Int): ByteArray? {
        val w = b.width; val h = b.height
        val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        return when (format) {
            RGB565_LE, RGB565_BE -> {
                val buf = ByteBuffer.allocate(w * h * 2).order(if (format == RGB565_LE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                for (p in px) buf.putShort(rgb565(p).toShort())
                buf.array()
            }
            XRGB8888_LE, ARGB8888_LE -> {
                val buf = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN)
                for (p in px) buf.putInt(p)
                buf.array()
            }
            ARGB8565_LE, ABGR8565_LE -> {
                val tukar = format == ABGR8565_LE
                val buf = ByteBuffer.allocate(w * h * 3).order(ByteOrder.LITTLE_ENDIAN)
                for (p in px) {
                    val r = (p shr 19) and 0x1f; val g = (p shr 10) and 0x3f; val bl = (p shr 3) and 0x1f
                    buf.putShort((((if (tukar) bl else r) shl 11) or (g shl 5) or (if (tukar) r else bl)).toShort())
                    buf.put((p ushr 24).toByte())
                }
                buf.array()
            }
            else -> null
        }
    }

    private fun rgb565(p: Int): Int = (((p shr 19) and 0x1f) shl 11) or (((p shr 10) and 0x3f) shl 5) or ((p shr 3) and 0x1f)
}

package com.kalawatch.link

import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.modes.CCMBlockCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Kunci dan enkripsi sesi dengan jam. Diport dari XiaomiAuthService milik Gadgetbridge (AGPL-3.0).
 *
 * Alurnya: HP kirim nonce acak, jam balas nonce + HMAC. Dari kunci jam (auth key, 16 byte) dan
 * kedua nonce diturunkan 64 byte (HKDF-SHA256, info "miwear-auth") lalu dibagi jadi
 * kunci dekripsi, kunci enkripsi, nonce dekripsi, dan nonce enkripsi.
 */
class Sesi(val kunciJam: ByteArray) {
    val nonceHp = ByteArray(16).also { SecureRandom().nextBytes(it) }
    private val kunciEnk = ByteArray(16)
    private val kunciDek = ByteArray(16)
    private val nonceEnk = ByteArray(4)
    private val nonceDek = ByteArray(4)

    @Volatile var terenkripsi = false

    /** Menghitung kunci sesi. Mengembalikan false kalau HMAC dari jam tidak cocok (kunci jam salah). */
    fun turunkanKunci(nonceJam: ByteArray, hmacJam: ByteArray): Boolean {
        val out = kdf(kunciJam, nonceHp, nonceJam)
        out.copyInto(kunciDek, 0, 0, 16)
        out.copyInto(kunciEnk, 0, 16, 32)
        out.copyInto(nonceDek, 0, 32, 36)
        out.copyInto(nonceEnk, 0, 36, 40)
        return hmac(kunciDek, nonceJam + nonceHp).contentEquals(hmacJam)
    }

    fun konfirmasiNonce(nonceJam: ByteArray): ByteArray = hmac(kunciEnk, nonceHp + nonceJam)

    /** AES-128-CCM tag 4 byte, nonce = nonceEnk(4) | 0(4) | penghitung(4, LE). */
    fun enkripsi(data: ByteArray, penghitung: Int): ByteArray {
        val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).put(nonceEnk).putInt(0).putInt(penghitung).array()
        return ccm(true, kunciEnk, nonce, data, 32)
    }

    /** Pesan dari jam selalu memakai penghitung 0. */
    fun dekripsi(data: ByteArray): ByteArray {
        val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).put(nonceDek).putInt(0).putInt(0).array()
        return ccm(false, kunciDek, nonce, data, 32)
    }

    /** SPP versi 2: AES-CTR dengan IV = kunci itu sendiri. */
    fun enkripsiV2(data: ByteArray) = ctr(Cipher.ENCRYPT_MODE, kunciEnk, data)
    fun dekripsiV2(data: ByteArray) = ctr(Cipher.DECRYPT_MODE, kunciDek, data)

    companion object {
        fun kdf(kunci: ByteArray, nonceHp: ByteArray, nonceJam: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(nonceHp + nonceJam, "HmacSHA256"))
            val prk = mac.doFinal(kunci)
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            val info = "miwear-auth".toByteArray()
            val out = ByteArray(64)
            var t = ByteArray(0)
            var n = 1
            var i = 0
            while (i < out.size) {
                mac.update(t); mac.update(info); mac.update(n.toByte())
                t = mac.doFinal()
                for (b in t) { if (i < out.size) out[i++] = b }
                n++
            }
            return out
        }

        fun hmac(kunci: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(kunci, "HmacSHA256")); doFinal(data) }

        fun ccm(enkrip: Boolean, kunci: ByteArray, nonce: ByteArray, data: ByteArray, macBits: Int): ByteArray {
            val c = CCMBlockCipher.newInstance(AESEngine.newInstance())
            c.init(enkrip, AEADParameters(KeyParameter(kunci), macBits, nonce, null))
            val out = ByteArray(c.getOutputSize(data.size))
            val n = c.processBytes(data, 0, data.size, out, 0)
            c.doFinal(out, n)
            return out
        }

        private fun ctr(mode: Int, kunci: ByteArray, data: ByteArray): ByteArray =
            Cipher.getInstance("AES/CTR/NoPadding").run {
                init(mode, SecretKeySpec(kunci, "AES"), IvParameterSpec(kunci)); doFinal(data)
            }

        /** "0x" boleh, spasi dibuang. Harus 32 karakter hex. */
        fun parseKunci(teks: String): ByteArray? {
            val t = teks.trim().removePrefix("0x").removePrefix("0X").replace(" ", "")
            if (!Regex("^[0-9a-fA-F]{32}$").matches(t)) return null
            return ByteArray(16) { t.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        /** Mencari kunci terakhir di isi file log Mi Fitness. */
        fun cariKunciDiLog(isi: String): String? =
            Regex("(encryptKey|token|authKey|huamiAuthKey)[\":= ]+([0-9a-fA-F]{32})")
                .findAll(isi).lastOrNull()?.groupValues?.get(2)?.lowercase()
    }
}

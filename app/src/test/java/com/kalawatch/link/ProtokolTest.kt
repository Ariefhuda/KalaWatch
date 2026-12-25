package com.kalawatch.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtokolTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun crcKosongNol() = assertEquals(0, JalurSpp.crc16(ByteArray(0)))

    @Test fun crcArcStandar() = assertEquals(0xBB3D, JalurSpp.crc16("123456789".toByteArray()))

    @Test fun bingkaiNackSamaDenganGadgetbridge() =
        assertArrayEquals(hex("a5 a5 00 f6 00 00 00 00"), JalurSpp.bingkaiV2(0, 0xf6, ByteArray(0)))

    @Test fun protobufBolakBalik() {
        val b = PbW().uint(1, 7).sint(2, -28).str(3, "Halo").msg(4, PbW().uint(1, 300L)).float(5, 34f).toBytes()
        val r = PbR(b)
        assertEquals(7, r.int(1))
        assertEquals("Halo", r.str(3))
        assertEquals(300, r.msg(4)?.int(1))
        assertTrue(r.has(5))
    }

    @Test fun perintahNonce() {
        val n = ByteArray(16) { it.toByte() }
        val r = PbR(Cmd.nonce(n))
        assertEquals(Cmd.AUTH, r.int(1))
        assertEquals(Cmd.AUTH_NONCE, r.int(2))
        assertNotNull(r.msg(3))
    }

    @Test fun parseKunci() {
        assertNotNull(Sesi.parseKunci("0x0123456789abcdef0123456789ABCDEF"))
        assertNull(Sesi.parseKunci("12345"))
        assertNull(Sesi.parseKunci("zz23456789abcdef0123456789abcdef"))
    }

    @Test fun kunciDariLogAmbilYangTerakhir() {
        val log = "x encryptKey=11111111111111111111111111111111 y\n z \"encryptKey\":\"0123456789abcdef0123456789abcdef\""
        assertEquals("0123456789abcdef0123456789abcdef", Sesi.cariKunciDiLog(log)?.lowercase())
    }

    @Test fun handshakeCocokDenganJamTiruan() {
        val kunci = hex("0123456789abcdef0123456789abcdef")
        val hp = Sesi(kunci)
        val nonceJam = ByteArray(16) { (it * 3 + 1).toByte() }
        val km = Sesi.kdf(kunci, hp.nonceHp, nonceJam)
        val dekHp = km.copyOfRange(0, 16)
        val hmacJam = Sesi.hmac(dekHp, nonceJam + hp.nonceHp)
        assertTrue(hp.turunkanKunci(nonceJam, hmacJam))
        assertFalse(Sesi(hex("ffffffffffffffffffffffffffffffff")).turunkanKunci(nonceJam, hmacJam))
    }

    @Test fun ccmBolakBalik() {
        val k = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { 9 }
        val pesan = "notifikasi tes".toByteArray()
        val enk = Sesi.ccm(true, k, nonce, pesan, 32)
        assertEquals(pesan.size + 4, enk.size)
        assertArrayEquals(pesan, Sesi.ccm(false, k, nonce, enk, 32))
    }
}

package app.ptt.mobile.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class BioCoreTest {
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun sealAndOpenRoundTrip() {
        val k = key(); val secret = "dev-token-ABCdef0123456789_-xyzXYZ0123456789ab"
        val enc = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
        val blob = BioCore.seal(enc, secret)
        assertFalse("密文不能含原文", blob.contains(secret))
        val (iv, ct) = BioCore.unpack(blob)!!
        val dec = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(BioCore.GCM_TAG_BITS, iv)) }
        assertEquals(secret, BioCore.open(dec, ct))
    }

    @Test fun wrongKeyOrTamperFails() {
        val enc = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val (iv, ct) = BioCore.unpack(BioCore.seal(enc, "secret-token-0123456789"))!!
        val dec = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        try { BioCore.open(dec, ct); fail("換了金鑰（例如新增指紋後重建）不能解開") } catch (e: AEADBadTagException) {}
    }

    @Test fun unpackRejectsGarbage() {
        assertNull(BioCore.unpack(null)); assertNull(BioCore.unpack("")); assertNull(BioCore.unpack("abc"))
        assertNull(BioCore.unpack(".AAAA")); assertNull(BioCore.unpack("AAAA.")); assertNull(BioCore.unpack("!!!.???"))
        assertNull(BioCore.unpack("AAAA.AAAAAAAAAAAAAAAAAAAAAAAAAAAA")) // IV 太短
    }

    @Test fun offerOnlyWhenReadyAndNotDeclined() {
        assertTrue(BioCore.shouldOffer(false, false, BioCore.Avail.READY))
        assertFalse(BioCore.shouldOffer(true, false, BioCore.Avail.READY))
        assertFalse(BioCore.shouldOffer(false, true, BioCore.Avail.READY))
        for (a in listOf(BioCore.Avail.NONE_ENROLLED, BioCore.Avail.NO_HARDWARE, BioCore.Avail.UNAVAILABLE, BioCore.Avail.NEEDS_UPDATE))
            assertFalse(BioCore.shouldOffer(false, false, a))
    }

    @Test fun buttonOnlyForSameServerOrgUser() {
        val s = "https://ptt-prototype.onrender.com"
        assertTrue(BioCore.showButton(true, s, "DEMO", "frank", "$s/", "demo", "frank"))
        assertTrue(BioCore.showButton(true, s, "DEMO", "frank", s, "DEMO", ""))
        assertFalse(BioCore.showButton(false, s, "DEMO", "frank", s, "DEMO", "frank"))
        assertFalse(BioCore.showButton(true, s, "DEMO", "frank", "https://evil.example", "DEMO", "frank"))
        assertFalse(BioCore.showButton(true, s, "DEMO", "frank", s, "OTHER", "frank"))
        assertFalse(BioCore.showButton(true, s, "DEMO", "frank", s, "DEMO", "friend1"))
    }

    @Test fun messagesAreTraditionalChineseAndActionable() {
        assertTrue(BioCore.availText(BioCore.Avail.NONE_ENROLLED).contains("設定"))
        assertTrue(BioCore.TEXT_INVALIDATED.contains("密碼登入"))
        assertTrue(BioCore.TEXT_OFFER.contains("不會傳給我們") && BioCore.TEXT_OFFER.contains("不會保存你的密碼"))
        for (a in BioCore.Avail.values()) assertTrue(BioCore.availText(a).isNotBlank())
    }
}

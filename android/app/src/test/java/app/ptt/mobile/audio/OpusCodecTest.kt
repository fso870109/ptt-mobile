package app.ptt.mobile.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class OpusCodecTest {
    private fun chirp(n: Int): ShortArray = ShortArray(n) { i -> val t = i / 16000.0; (9000 * sin(2 * PI * (200 * t + 1500 * t * t / 2))).roundToInt().toShort() }
    private fun le(s: ShortArray): ByteArray { val b = ByteArray(s.size * 2); for (i in s.indices) { b[2 * i] = (s[i].toInt() and 0xff).toByte(); b[2 * i + 1] = (s[i].toInt() shr 8).toByte() }; return b }
    private fun fromLe(b: ByteArray): ShortArray = ShortArray(b.size / 2) { i -> ((b[2 * i].toInt() and 0xff) or (b[2 * i + 1].toInt() shl 8)).toShort() }
    private fun corr(x: ShortArray, y: ShortArray): Double {
        var best = 0.0
        for (d in 0 until 400) {
            var a = 0.0; var b = 0.0; var c = 0.0
            var i = 1600
            while (i < x.size - 1600) { val q = if (i + d < y.size) y[i + d].toDouble() else 0.0; a += x[i] * q; b += x[i].toDouble() * x[i]; c += q * q; i += 2 }
            val r = a / sqrt(b * c + 1e-9); if (r > best) best = r
        }
        return best
    }

    @Test fun roundTripIsAccurateAndSmall() {
        val x = chirp(16000 + 160)
        val enc = OpusStreamEncoder(); val dec = OpusStreamDecoder()
        val pcm = le(x); val msgs = ArrayList<ByteArray>()
        var o = 0
        while (o < pcm.size) { val p = enc.push(pcm.copyOfRange(o, minOf(pcm.size, o + 3200))); if (p.isNotEmpty()) msgs.add(OpusFraming.frame(p)); o += 3200 }
        enc.flush().let { if (it.isNotEmpty()) msgs.add(OpusFraming.frame(it)) }
        val bytes = msgs.sumOf { it.size }
        var samples = 0; val outs = ArrayList<Byte>()
        for (m in msgs) { val pk = OpusFraming.parse(m)!!; pk.forEach { samples += OpusFraming.packetSamples(it) }; outs.addAll(dec.decode(pk).toList()) }
        val y = fromLe(outs.toByteArray())
        assertEquals(16320, samples)
        assertEquals(16320, y.size)
        assertTrue("bytes=$bytes", bytes * 8 < pcm.size)
        assertTrue("corr=${corr(x, y)}", corr(x, y) > 0.9)
    }

    @Test fun framingAndTocParsing() {
        val f = OpusFraming.frame(listOf(byteArrayOf(1, 2, 3), byteArrayOf(4)))
        val back = OpusFraming.parse(f)!!
        assertArrayEquals(byteArrayOf(1, 2, 3), back[0]); assertArrayEquals(byteArrayOf(4), back[1])
        assertNull(OpusFraming.parse(f.copyOf(f.size - 1)))
        assertNull(OpusFraming.parse(byteArrayOf(0, 0)))
        assertEquals(320, OpusFraming.packetSamples(byteArrayOf(((9 shl 3) or 0).toByte(), 1)))
        assertEquals(80, OpusFraming.packetSamples(byteArrayOf(((16 shl 3) or 1).toByte(), 1)))
        assertEquals(1920, OpusFraming.packetSamples(byteArrayOf(((11 shl 3) or 3).toByte(), 2, 0)))
        assertEquals(0, OpusFraming.packetSamples(byteArrayOf(((11 shl 3) or 3).toByte(), 3)))
        assertEquals(0, OpusFraming.packetSamples(ByteArray(0)))
    }

    @Test fun garbageDoesNotCrashDecoder() {
        val dec = OpusStreamDecoder()
        val r = dec.decode(listOf(byteArrayOf(0x7f, 0x01, 0x02), ByteArray(40) { (it * 37).toByte() }))
        assertTrue(r.size % 2 == 0)
    }

    /** 跟伺服器／網頁（libopus）互通：寫出檔案給 node 驗證，也讀 node 寫的檔案來解碼 */
    @Test fun interopFiles() {
        val dir = File(System.getProperty("opus.interop.dir") ?: return)
        dir.mkdirs()
        val x = chirp(16000)
        val enc = OpusStreamEncoder()
        val pk = enc.push(le(x)) + enc.flush()
        File(dir, "android.framed").writeBytes(OpusFraming.frame(pk.take(50)))
        val fromNode = File(dir, "node.framed")
        if (fromNode.exists()) {
            val y = fromLe(OpusStreamDecoder().decode(OpusFraming.parse(fromNode.readBytes())!!))
            assertEquals(16000, y.size)
            val c = corr(x, y)
            File(dir, "android-decoded-corr.txt").writeText(c.toString())
            assertTrue("corr=$c", c > 0.9)
        }
        assertTrue(abs(pk.size - 50) <= 1)
    }
}

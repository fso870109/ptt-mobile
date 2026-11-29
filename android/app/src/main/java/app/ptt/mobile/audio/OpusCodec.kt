package app.ptt.mobile.audio

import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal

/**
 * 語音壓縮（Opus，純 Java 的 Concentus）：16 kHz 單聲道、每格 20 ms、約 16 kbps。
 * 原始 PCM 是 256 kbps，行動網路用量少約 93%。
 * 一則 WebSocket 二進位訊息 = [u16 長度（大端）][Opus 封包] 重複，跟伺服器、網頁同一格式。
 */
object OpusFraming {
    const val SAMPLE_RATE = 16000
    const val FRAME = 320
    const val MAX_PKT = 1275

    fun frame(pkts: List<ByteArray>): ByteArray {
        val out = ByteArray(pkts.sumOf { it.size + 2 })
        var o = 0
        for (p in pkts) {
            out[o] = (p.size shr 8).toByte(); out[o + 1] = (p.size and 0xff).toByte()
            System.arraycopy(p, 0, out, o + 2, p.size); o += p.size + 2
        }
        return out
    }

    /** 格式不對回傳 null */
    fun parse(b: ByteArray, start: Int = 0): List<ByteArray>? {
        val out = ArrayList<ByteArray>()
        var o = start
        while (o < b.size) {
            if (o + 2 > b.size) return null
            val len = ((b[o].toInt() and 0xff) shl 8) or (b[o + 1].toInt() and 0xff); o += 2
            if (len == 0 || len > MAX_PKT || o + len > b.size) return null
            out.add(b.copyOfRange(o, o + len)); o += len
            if (out.size > 64) return null
        }
        return out.ifEmpty { null }
    }

    /** 一個封包在 16 kHz 下有幾個取樣（RFC 6716）；壞封包回傳 0 */
    fun packetSamples(p: ByteArray): Int {
        if (p.isEmpty() || p.size > MAX_PKT) return 0
        val toc = p[0].toInt() and 0xff
        val cfg = toc shr 3
        val code = toc and 3
        val ms10 = when {
            cfg < 12 -> intArrayOf(100, 200, 400, 600)[cfg and 3]
            cfg < 16 -> intArrayOf(100, 200)[cfg and 1]
            else -> intArrayOf(25, 50, 100, 200)[cfg and 3]
        }
        val n = when (code) {
            0 -> 1
            1, 2 -> 2
            else -> { if (p.size < 2) return 0; val k = p[1].toInt() and 0x3f; if (k == 0) return 0; k }
        }
        if (n * ms10 > 1200) return 0
        return n * ms10 * SAMPLE_RATE / 10000
    }
}

/** 講話用：送進任意長度的 PCM（16-bit 小端），湊滿 20 ms 就壓一格；講完 flush() 補零送出尾巴 */
class OpusStreamEncoder(bitrate: Int = 16000, complexity: Int = 5) {
    private val enc = OpusEncoder(OpusFraming.SAMPLE_RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP).apply {
        setBitrate(bitrate); setComplexity(complexity); setSignalType(OpusSignal.OPUS_SIGNAL_VOICE)
    }
    private val buf = ShortArray(OpusFraming.FRAME)
    private var fill = 0
    private val out = ByteArray(OpusFraming.MAX_PKT)

    private fun encodeBuf(): ByteArray {
        val n = enc.encode(buf, 0, OpusFraming.FRAME, out, 0, out.size)
        return out.copyOf(n)
    }

    fun push(pcmLE: ByteArray): List<ByteArray> {
        val pkts = ArrayList<ByteArray>()
        var i = 0
        while (i + 1 < pcmLE.size) {
            buf[fill++] = ((pcmLE[i].toInt() and 0xff) or (pcmLE[i + 1].toInt() shl 8)).toShort()
            i += 2
            if (fill == OpusFraming.FRAME) { pkts.add(encodeBuf()); fill = 0 }
        }
        return pkts
    }

    fun flush(): List<ByteArray> {
        if (fill == 0) return emptyList()
        for (k in fill until OpusFraming.FRAME) buf[k] = 0
        fill = 0
        return listOf(encodeBuf())
    }
}

/** 聽的時候用：每個說話串流一個（解碼器有狀態） */
class OpusStreamDecoder {
    private val dec = OpusDecoder(OpusFraming.SAMPLE_RATE, 1)
    private val pcm = ShortArray(5760)

    /** 回傳 PCM（16-bit 小端）；壞掉的封包略過 */
    fun decode(pkts: List<ByteArray>): ByteArray {
        val chunks = ArrayList<ByteArray>()
        for (p in pkts) {
            val n = try { dec.decode(p, 0, p.size, pcm, 0, pcm.size, false) } catch (e: Exception) { 0 }
            if (n <= 0) continue
            val b = ByteArray(n * 2)
            for (k in 0 until n) { val v = pcm[k].toInt(); b[2 * k] = (v and 0xff).toByte(); b[2 * k + 1] = (v shr 8).toByte() }
            chunks.add(b)
        }
        if (chunks.size == 1) return chunks[0]
        val all = ByteArray(chunks.sumOf { it.size }); var o = 0
        for (c in chunks) { System.arraycopy(c, 0, all, o, c.size); o += c.size }
        return all
    }
}

package app.ptt.mobile.security

import java.util.Base64
import javax.crypto.Cipher

/**
 * 刷臉／指紋登入的純邏輯（不碰 Android API，可以在電腦上做單元測試）。
 *
 * 運作方式：
 * - 第一次用密碼登入後，伺服器發一把隨機的「裝置金鑰」（device token）。
 * - 手機用 Android Keystore 裡「必須通過生物辨識才能用」的 AES 金鑰把它加密後存起來，不存密碼。
 * - 之後在登入畫面刷臉或指紋 → Keystore 解開 → 拿裝置金鑰向伺服器換一個新的登入。
 * - 指紋、臉部資料只在手機的安全硬體裡比對，App 和伺服器都拿不到。
 */
object BioCore {
    const val GCM_TAG_BITS = 128

    /** 存到偏好設定的格式：base64(iv) + "." + base64(密文) */
    fun pack(iv: ByteArray, ct: ByteArray): String =
        Base64.getEncoder().encodeToString(iv) + "." + Base64.getEncoder().encodeToString(ct)

    fun unpack(s: String?): Pair<ByteArray, ByteArray>? {
        if (s.isNullOrBlank()) return null
        val i = s.indexOf('.')
        if (i <= 0 || i == s.length - 1) return null
        return try {
            val iv = Base64.getDecoder().decode(s.substring(0, i))
            val ct = Base64.getDecoder().decode(s.substring(i + 1))
            if (iv.size !in 12..16 || ct.size < 17) null else iv to ct
        } catch (e: IllegalArgumentException) { null }
    }

    /** cipher 必須已用 ENCRYPT_MODE 初始化（Android 上是生物辨識通過後的那個 Cipher） */
    fun seal(cipher: Cipher, secret: String): String = pack(cipher.iv, cipher.doFinal(secret.toByteArray(Charsets.UTF_8)))

    /** cipher 必須已用 DECRYPT_MODE + 同一個 IV 初始化 */
    fun open(cipher: Cipher, ct: ByteArray): String = String(cipher.doFinal(ct), Charsets.UTF_8)

    /** 手機狀態（對應 BiometricManager.canAuthenticate 的結果） */
    enum class Avail { READY, NONE_ENROLLED, NO_HARDWARE, UNAVAILABLE, NEEDS_UPDATE }

    /** 第一次密碼登入成功後，要不要問「開啟刷臉／指紋登入？」 */
    fun shouldOffer(enabled: Boolean, declined: Boolean, avail: Avail): Boolean =
        !enabled && !declined && avail == Avail.READY

    /** 登入畫面要不要顯示「刷臉／指紋登入」按鈕：要已開啟，而且伺服器、公司、帳號都跟開啟時一樣 */
    fun showButton(enabled: Boolean, boundServer: String, boundOrg: String, boundUser: String, server: String, org: String, user: String): Boolean =
        enabled && boundServer.trimEnd('/').equals(server.trim().trimEnd('/'), true) &&
            boundOrg.equals(org.trim(), true) && (user.isBlank() || boundUser.equals(user.trim(), true))

    fun availText(a: Avail): String = when (a) {
        Avail.READY -> "這支手機可以使用刷臉／指紋登入。"
        Avail.NONE_ENROLLED -> "這支手機還沒設定指紋或臉部辨識。\n請先到手機的「設定」→「安全性」（或「生物辨識」）新增指紋或臉部，再回來開啟。"
        Avail.NO_HARDWARE -> "這支手機沒有可用的指紋或臉部辨識（或安全等級不夠），無法使用刷臉／指紋登入，請繼續用密碼登入。"
        Avail.UNAVAILABLE -> "指紋或臉部辨識暫時不能用，請稍後再試，或先用密碼登入。"
        Avail.NEEDS_UPDATE -> "手機需要先安裝系統安全性更新，才能使用刷臉／指紋登入。"
    }

    const val TEXT_INVALIDATED = "手機的指紋或臉部資料有變更。\n為了安全，刷臉／指紋登入已自動關閉。\n請用密碼登入一次，再到「設定」重新開啟。"
    const val TEXT_REVOKED = "刷臉／指紋登入已失效（可能改過密碼、登出過或帳號被停用）。\n請用密碼登入，再到「設定」重新開啟。"
    const val TEXT_LOCKOUT = "嘗試太多次，指紋或臉部辨識暫時鎖住了。\n請稍後再試，或先用密碼登入。"
    const val TEXT_OFFER = "下次登入不用打密碼，刷一下臉或指紋就好。\n\n• 指紋和臉部資料只留在你的手機裡，不會傳給我們。\n• 不會保存你的密碼。\n• 隨時可以在「設定」關掉；登出或改密碼也會自動關閉。"
}

package app.ptt.mobile.engine

import android.content.Context

class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("ptt", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = p.getString("serverUrl", DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) { p.edit().putString("serverUrl", v.trim().trimEnd('/')).apply() }

    var company: String
        get() {
            val v = p.getString("company", DEFAULT_ORG)?.trim().orEmpty()
            return v.ifBlank { DEFAULT_ORG }
        }
        set(v) { p.edit().putString("company", v.trim().uppercase()).apply() }

    var username: String
        get() = p.getString("username", "") ?: ""
        set(v) { p.edit().putString("username", v).apply() }

    // 登入 token：加密後存在 "token_enc"（見 TokenCrypto）。舊版的明文 "token" 第一次讀到時自動轉成加密並刪除。
    // Keystore 壞掉的少數手機才退回明文，避免使用者無法登入。
    @Volatile private var tokenCache: String? = null
    var token: String
        get() {
            tokenCache?.let { return it }
            val enc = p.getString("token_enc", null)
            if (enc != null) {
                val v = try { app.ptt.mobile.security.TokenCrypto.decrypt(enc) } catch (_: Exception) { "" }
                if (v.isNotEmpty()) { tokenCache = v; return v }
            }
            val plain = p.getString("token", "") ?: ""
            if (plain.isNotEmpty()) token = plain // 轉成加密
            return plain
        }
        set(v) {
            tokenCache = v
            if (v.isEmpty()) { p.edit().remove("token").remove("token_enc").apply(); return }
            val enc = try { app.ptt.mobile.security.TokenCrypto.encrypt(v) } catch (_: Exception) { null }
            if (enc != null) p.edit().putString("token_enc", enc).remove("token").apply()
            else p.edit().putString("token", v).remove("token_enc").apply()
        }

    var channel: String
        get() = p.getString("channel", "") ?: ""
        set(v) { p.edit().putString("channel", v).apply() }

    var shareLoc: Boolean
        get() = p.getBoolean("shareLoc", false)
        set(v) { p.edit().putBoolean("shareLoc", v).apply() }

    /** 講話方式：hold＝按住講話、lock＝鎖定講話、vox＝聲控 */
    var talkMode: String
        get() = (p.getString("talkMode", "hold") ?: "hold").let { if (it in TALK_MODES) it else "hold" }
        set(v) { p.edit().putString("talkMode", if (v in TALK_MODES) v else "hold").apply() }

    /** 聲控靈敏度 0～100（越大越容易觸發） */
    var voxSens: Int
        get() = p.getInt("voxSens", 50).coerceIn(0, 100)
        set(v) { p.edit().putInt("voxSens", v.coerceIn(0, 100)).apply() }

    /** 提示音：拿到發言權「嗶嗶」、對方講完「嘟」 */
    /** 省流量：語音用 Opus 壓縮（約 16 kbps，原本 256 kbps）；伺服器不支援時自動用 PCM */
    var saveData: Boolean
        get() = p.getBoolean("saveData", true)
        set(v) { p.edit().putBoolean("saveData", v).apply() }
    var cueTones: Boolean
        get() = p.getBoolean("cueTones", true)
        set(v) { p.edit().putBoolean("cueTones", v).apply() }

    /** 實體對講鍵（工業對講手機的側鍵廣播）：預設關閉。開啟後才接收其他 App 送來的按鍵廣播。 */
    var hwPttKey: Boolean
        get() = p.getBoolean("hwPttKey", false)
        set(v) { p.edit().putBoolean("hwPttKey", v).apply() }

    fun clearSession() {
        tokenCache = ""
        p.edit().remove("token").remove("token_enc").apply()
    }

    companion object {
        const val DEFAULT_SERVER = "https://ptt-prototype.onrender.com"
        const val DEFAULT_ORG = "DEMO"
        val TALK_MODES = listOf("hold", "lock", "vox")
    }
}

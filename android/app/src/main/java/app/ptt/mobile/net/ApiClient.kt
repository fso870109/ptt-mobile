package app.ptt.mobile.net

import app.ptt.mobile.model.ChatMessage
import app.ptt.mobile.model.JsonX
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object ApiErrors {
    fun message(error: String, fallback: String): String = when (error) {
        "need_org" -> fallback.ifBlank { "請輸入公司代碼" }
        "invalid_credentials" -> fallback.ifBlank { "帳號、密碼或公司代碼錯誤" }
        "disabled" -> fallback.ifBlank { "此帳號已停用" }
        "org_disabled" -> fallback.ifBlank { "此公司已被停用" }
        "org_expired" -> fallback.ifBlank { "此公司方案已到期，請聯絡平台管理員" }
        "org_inactive" -> fallback.ifBlank { "此公司已停用或方案到期" }
        "seat_limit" -> fallback.ifBlank { "已達此公司方案的人數上限" }
        "too_many_attempts" -> fallback.ifBlank { "嘗試次數過多，請稍後再試" }
        "too_many" -> fallback.ifBlank { "回報過於頻繁，請一小時後再試" }
        "too_large" -> fallback.ifBlank { "截圖請壓縮到約 300KB 以內" }
        "wrong_password" -> fallback.ifBlank { "密碼錯誤" }
        "device_key_invalid" -> fallback.ifBlank { "刷臉／指紋登入已失效，請用密碼登入後再重新開啟" }
        "last_admin" -> fallback.ifBlank { "你是此公司最後一位管理員，請先指定其他管理員" }
        "platform_admin" -> fallback.ifBlank { "平台管理員請聯絡營運者處理帳號" }
        else -> fallback.ifBlank { error }
    }
}

class ApiClient(private val http: OkHttpClient = defaultClient()) {
    data class LoginResult(val token: String, val userJson: JSONObject)
    data class ApiError(val status: Int, val error: String, override val message: String) : RuntimeException(message) {
        val display: String get() = ApiErrors.message(error, message)
    }

    fun login(baseUrl: String, username: String, password: String, org: String): LoginResult {
        val code = org.trim().uppercase()
        if (code.isBlank()) throw ApiError(400, "need_org", "請輸入公司代碼")
        val body = JSONObject()
            .put("username", username)
            .put("password", password)
            .put("org", code)
        val json = request(baseUrl, "POST", "/api/login", body, null)
        val token = json.optString("token")
        if (token.isBlank()) throw ApiError(200, "no_token", "伺服器沒有回傳 token")
        return LoginResult(token, json.getJSONObject("user"))
    }

    fun logout(baseUrl: String, token: String, deviceKeyId: String = "") {
        val body = JSONObject(); if (deviceKeyId.isNotBlank()) body.put("deviceKeyId", deviceKeyId)
        try { request(baseUrl, "POST", "/api/logout", body, token) } catch (_: Exception) {}
    }

    data class DeviceKey(val id: String, val token: String)

    /** 開啟刷臉／指紋登入：向伺服器要一把裝置金鑰（只回傳一次，伺服器只存雜湊） */
    fun createDeviceKey(baseUrl: String, token: String, name: String): DeviceKey {
        val json = request(baseUrl, "POST", "/api/me/device-keys", JSONObject().put("name", name), token)
        val t = json.optString("deviceToken"); val id = json.optJSONObject("deviceKey")?.optString("id").orEmpty()
        if (t.isBlank() || id.isBlank()) throw ApiError(200, "no_token", "伺服器沒有回傳裝置金鑰")
        return DeviceKey(id, t)
    }

    fun deleteDeviceKey(baseUrl: String, token: String, id: String) {
        try { request(baseUrl, "DELETE", "/api/me/device-keys/$id", null, token) } catch (_: Exception) {}
    }

    /** 刷臉／指紋通過後，用裝置金鑰換新的登入 */
    fun deviceLogin(baseUrl: String, deviceToken: String): LoginResult {
        val json = request(baseUrl, "POST", "/api/login/device", JSONObject().put("deviceToken", deviceToken), null)
        val token = json.optString("token")
        if (token.isBlank()) throw ApiError(200, "no_token", "伺服器沒有回傳 token")
        return LoginResult(token, json.getJSONObject("user"))
    }

    fun me(baseUrl: String, token: String): JSONObject = request(baseUrl, "GET", "/api/me", null, token)

    fun health(baseUrl: String): JSONObject = request(baseUrl, "GET", "/api/health", null, null)

    fun listMessages(baseUrl: String, token: String, conv: String): List<ChatMessage> {
        val q = URLEncoder.encode(conv, "UTF-8")
        val json = request(baseUrl, "GET", "/api/messages?conv=$q&limit=100", null, token)
        return JsonX.chats(json.optJSONArray("messages"))
    }

    fun uploadPhoto(baseUrl: String, token: String, conv: String, jpeg: ByteArray): ChatMessage {
        val b64 = android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)
        val body = JSONObject().put("conv", conv).put("data", b64)
        val json = request(baseUrl, "POST", "/api/photos", body, token)
        return JsonX.chat(json.getJSONObject("message"))
    }

    fun deleteAccount(baseUrl: String, token: String, password: String): JSONObject {
        return request(baseUrl, "POST", "/api/me/delete", JSONObject().put("password", password), token)
    }

    fun submitReport(baseUrl: String, token: String, text: String, screenshotJpeg: ByteArray?, meta: JSONObject, log: List<String>): JSONObject {
        val arr = org.json.JSONArray()
        log.forEach { arr.put(it) }
        val body = JSONObject().put("text", text).put("meta", meta).put("log", arr)
        if (screenshotJpeg != null) body.put("screenshot", android.util.Base64.encodeToString(screenshotJpeg, android.util.Base64.NO_WRAP))
        return request(baseUrl, "POST", "/api/reports", body, token)
    }

    fun listCalls(baseUrl: String, token: String): org.json.JSONArray {
        val json = request(baseUrl, "GET", "/api/calls?limit=200", null, token)
        return json.optJSONArray("calls") ?: org.json.JSONArray()
    }

    fun downloadCallsCsv(baseUrl: String, token: String): ByteArray {
        val url = baseUrl.trim().trimEnd('/') + "/api/calls?format=csv"
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiError(resp.code, "csv", "無法匯出通話紀錄（${resp.code}）")
            return resp.body?.bytes() ?: ByteArray(0)
        }
    }

    // 邀請碼放在 POST 內文（不放網址），避免出現在伺服器或 CDN 的存取紀錄
    fun previewInvite(baseUrl: String, code: String): JSONObject {
        val json = request(baseUrl, "POST", "/api/invites/lookup", JSONObject().put("code", code), null)
        return json.optJSONObject("invite") ?: json
    }

    fun acceptInvite(baseUrl: String, token: String, code: String): JSONObject {
        return request(baseUrl, "POST", "/api/invites/accept", JSONObject().put("code", code), token)
    }

    fun createInvite(baseUrl: String, token: String, channelId: String, kind: String, hours: Int?, uses: Int?): JSONObject {
        val body = JSONObject().put("channelId", channelId).put("kind", kind)
        if (hours != null) body.put("expiresInHours", hours)
        if (uses != null) body.put("maxUses", uses)
        val json = request(baseUrl, "POST", "/api/invites", body, token)
        return json.optJSONObject("invite") ?: json
    }

    fun getPhoto(baseUrl: String, token: String, photoId: String): ByteArray {
        val url = baseUrl.trim().trimEnd('/') + "/api/photos/" + photoId
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiError(resp.code, "photo", "無法載入照片（${resp.code}）")
            return resp.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun request(baseUrl: String, method: String, path: String, json: JSONObject?, token: String?): JSONObject {
        val url = baseUrl.trim().trimEnd('/') + path
        val builder = Request.Builder().url(url)
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        val media = "application/json; charset=utf-8".toMediaType()
        when (method) {
            "POST" -> builder.post((json ?: JSONObject()).toString().toRequestBody(media))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        http.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val parsed = try { JSONObject(text.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
            if (!resp.isSuccessful) {
                throw ApiError(
                    resp.code,
                    parsed.optString("error", "http_${resp.code}"),
                    parsed.optString("message", "HTTP ${resp.code}"),
                )
            }
            return parsed
        }
    }

    companion object {
        /** 從邀請連結或純邀請碼取出邀請碼。支援新格式 /join#code=XXXX 與舊格式 /join?code=XXXX */
        fun parseInviteCode(raw: String): String? {
            val s = raw.trim()
            if (s.matches(CODE_RE)) return s
            val m = Regex("[#?&]code=([A-Za-z0-9_-]{8,24})(?:[&#]|$)").find(s) ?: return null
            return m.groupValues[1]
        }
        private val CODE_RE = Regex("[A-Za-z0-9_-]{8,24}")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(40, TimeUnit.SECONDS)
            .build()

        fun wsUrl(httpUrl: String): String {
            val u = httpUrl.trim().trimEnd('/')
            return when {
                u.startsWith("https://", true) -> "wss://" + u.substring(8) + "/ws"
                u.startsWith("http://", true) -> "ws://" + u.substring(7) + "/ws"
                u.startsWith("wss://", true) || u.startsWith("ws://", true) -> u.trimEnd('/') + "/ws"
                else -> "wss://$u/ws"
            }
        }
    }
}

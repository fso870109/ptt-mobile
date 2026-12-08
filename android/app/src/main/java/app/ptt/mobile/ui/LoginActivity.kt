package app.ptt.mobile.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.ptt.mobile.R
import app.ptt.mobile.engine.Prefs
import app.ptt.mobile.model.JsonX
import app.ptt.mobile.net.ApiClient
import app.ptt.mobile.security.BioCore
import app.ptt.mobile.security.BiometricLogin
import com.google.android.material.button.MaterialButton
import kotlin.concurrent.thread

class LoginActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var bio: BiometricLogin
    private val api = ApiClient()
    private lateinit var server: EditText
    private lateinit var company: EditText
    private lateinit var user: EditText
    private lateinit var err: TextView
    private lateinit var btn: MaterialButton
    private lateinit var bioBtn: MaterialButton
    private lateinit var bioHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        bio = BiometricLogin(this)
        if (prefs.token.isNotBlank()) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_login)
        Insets.apply(this)
        server = findViewById(R.id.serverUrl)
        company = findViewById(R.id.company)
        user = findViewById(R.id.username)
        val pass = findViewById<EditText>(R.id.password)
        btn = findViewById(R.id.loginBtn)
        err = findViewById(R.id.error)
        bioBtn = findViewById(R.id.bioBtn)
        bioHint = findViewById(R.id.bioHint)
        server.setText(prefs.serverUrl.ifBlank { Prefs.DEFAULT_SERVER })
        company.setText(prefs.company.ifBlank { Prefs.DEFAULT_ORG })
        user.setText(prefs.username)

        bioBtn.setOnClickListener { startBioLogin() }
        refreshBio()
        // 開啟過刷臉／指紋登入：一進登入畫面就直接跳出來，不用再按
        if (savedInstanceState == null && bioBtn.visibility == View.VISIBLE) bioBtn.post { startBioLogin() }

        btn.setOnClickListener {
            val url = server.text.toString().trim().trimEnd('/')
            val username = user.text.toString().trim()
            val password = pass.text.toString()
            val org = company.text.toString().trim()
            if (url.isBlank() || username.isBlank() || password.isBlank() || org.isBlank()) {
                err.text = "請輸入伺服器、公司代碼、帳號與密碼"
                return@setOnClickListener
            }
            btn.isEnabled = false
            err.text = ""
            thread {
                try {
                    val result = api.login(url, username, password, org)
                    runOnUiThread {
                        saveSession(url, org, username, result)
                        offerBioThenGo(url, org.uppercase(), username, result.token)
                    }
                } catch (e: ApiClient.ApiError) {
                    runOnUiThread {
                        err.text = e.display
                        btn.isEnabled = true
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        err.text = "無法連線到伺服器（若剛喚醒免費主機請等 30–60 秒再試）\n${e.message ?: ""}"
                        btn.isEnabled = true
                    }
                }
            }
        }
    }

    private fun saveSession(url: String, org: String, username: String, result: ApiClient.LoginResult) {
        prefs.serverUrl = url
        prefs.company = org.uppercase()
        prefs.username = username
        prefs.token = result.token
        JsonX.user(result.userJson) // validate shape
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun refreshBio() {
        val show = BioCore.showButton(bio.enabled, bio.boundServer, bio.boundOrg, bio.boundUser,
            server.text.toString(), company.text.toString(), user.text.toString())
        bioBtn.visibility = if (show) View.VISIBLE else View.GONE
        bioHint.visibility = bioBtn.visibility
    }

    private fun startBioLogin() {
        err.text = ""
        bio.unlock(this) { r ->
            when (r) {
                is BiometricLogin.Result.Ok -> {
                    bioBtn.isEnabled = false
                    err.text = "登入中…"
                    val url = bio.boundServer
                    thread {
                        try {
                            val result = api.deviceLogin(url, r.secret)
                            runOnUiThread { saveSession(url, bio.boundOrg, bio.boundUser, result); goMain() }
                        } catch (e: ApiClient.ApiError) {
                            runOnUiThread {
                                bioBtn.isEnabled = true
                                if (e.status == 401 || e.error == "disabled") { bio.clear(); refreshBio(); err.text = BioCore.TEXT_REVOKED }
                                else err.text = e.display
                            }
                        } catch (e: Exception) {
                            runOnUiThread { bioBtn.isEnabled = true; err.text = "無法連線到伺服器（若剛喚醒免費主機請等 30–60 秒再試）\n${e.message ?: ""}" }
                        }
                    }
                }
                is BiometricLogin.Result.Cancelled -> { /* 使用者選「改用密碼登入」 */ }
                is BiometricLogin.Result.Failed -> { if (r.invalidated) refreshBio(); err.text = r.message }
            }
        }
    }

    /** 第一次用密碼登入成功後：問要不要開啟刷臉／指紋登入 */
    private fun offerBioThenGo(url: String, org: String, username: String, token: String) {
        val enabledHere = BioCore.showButton(bio.enabled, bio.boundServer, bio.boundOrg, bio.boundUser, url, org, username)
        if (!BioCore.shouldOffer(enabledHere, bio.declined, bio.availability())) { goMain(); return }
        BioUi.bigDialog(this, "開啟刷臉／指紋登入？", BioCore.TEXT_OFFER)
            .setPositiveButton("開啟") { _, _ -> BioUi.enable(this, api, bio, url, org, username, token) { goMain() } }
            .setNegativeButton("以後再說") { _, _ -> goMain() }
            .setNeutralButton("不要再問") { _, _ -> bio.declined = true; goMain() }
            .setCancelable(false)
            .show()
    }
}

/** 刷臉／指紋登入共用的畫面小工具（大字） */
object BioUi {
    fun bigDialog(a: AppCompatActivity, title: String, msg: String): AlertDialog.Builder {
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val tv = TextView(a).apply { text = msg; textSize = 18f; setLineSpacing(0f, 1.25f); setPadding(pad, pad / 2, pad, 0) }
        return AlertDialog.Builder(a).setTitle(title).setView(tv)
    }

    /** 向伺服器要裝置金鑰 → 刷臉／指紋 → 加密存起來；失敗會把伺服器那把撤銷 */
    fun enable(a: AppCompatActivity, api: ApiClient, bio: BiometricLogin, url: String, org: String, username: String, token: String, after: () -> Unit) {
        thread {
            val key = try { api.createDeviceKey(url, token, android.os.Build.MODEL ?: "Android 手機") } catch (e: Exception) {
                a.runOnUiThread { Toast.makeText(a, "無法開啟：" + ((e as? ApiClient.ApiError)?.display ?: "連線失敗"), Toast.LENGTH_LONG).show(); after() }
                return@thread
            }
            a.runOnUiThread {
                bio.enable(a, key.token, key.id, url, org, username) { r ->
                    when (r) {
                        is BiometricLogin.Result.Ok -> Toast.makeText(a, "已開啟刷臉／指紋登入", Toast.LENGTH_LONG).show()
                        is BiometricLogin.Result.Cancelled -> thread { api.deleteDeviceKey(url, token, key.id) }
                        is BiometricLogin.Result.Failed -> { thread { api.deleteDeviceKey(url, token, key.id) }; Toast.makeText(a, r.message, Toast.LENGTH_LONG).show() }
                    }
                    after()
                }
            }
        }
    }

    fun openEnroll(a: AppCompatActivity) {
        val i = if (android.os.Build.VERSION.SDK_INT >= 30)
            Intent(android.provider.Settings.ACTION_BIOMETRIC_ENROLL).putExtra(android.provider.Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG)
        else Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
        try { a.startActivity(i) } catch (_: Exception) { try { a.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) {} }
    }
}

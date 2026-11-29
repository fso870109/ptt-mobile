package app.ptt.mobile.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 刷臉／指紋登入（只有 Android）。
 * - 金鑰放在 Android Keystore，每次使用都要通過「強」生物辨識（BIOMETRIC_STRONG），
 *   手機新增或刪除指紋／臉部後金鑰自動作廢（setInvalidatedByBiometricEnrollment）。
 * - 不提供「改用手機密碼／圖形鎖」解鎖這把金鑰：那樣新增指紋就不會作廢、知道手機 PIN 的人也能登入；
 *   想不用生物辨識時，畫面上有「改用密碼登入」。
 */
class BiometricLogin(ctx: Context) {
    private val app = ctx.applicationContext
    private val p = app.getSharedPreferences("ptt_bio", Context.MODE_PRIVATE)

    val enabled: Boolean get() = p.getString("blob", null) != null && hasKey()
    val deviceKeyId: String get() = p.getString("keyId", "") ?: ""
    val boundServer: String get() = p.getString("server", "") ?: ""
    val boundOrg: String get() = p.getString("org", "") ?: ""
    val boundUser: String get() = p.getString("user", "") ?: ""
    var declined: Boolean
        get() = p.getBoolean("declined", false)
        set(v) { p.edit().putBoolean("declined", v).apply() }

    fun availability(): BioCore.Avail = when (BiometricManager.from(app).canAuthenticate(BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> BioCore.Avail.READY
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BioCore.Avail.NONE_ENROLLED
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE, BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED -> BioCore.Avail.NO_HARDWARE
        BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BioCore.Avail.NEEDS_UPDATE
        else -> BioCore.Avail.UNAVAILABLE
    }

    /** 關閉：刪掉本機的加密資料與 Keystore 金鑰（伺服器那邊由呼叫端撤銷） */
    fun clear() {
        p.edit().remove("blob").remove("keyId").remove("server").remove("org").remove("user").apply()
        try { keyStore().deleteEntry(ALIAS) } catch (_: Exception) {}
    }

    sealed class Result {
        data class Ok(val secret: String) : Result()
        object Cancelled : Result()
        data class Failed(val message: String, val invalidated: Boolean = false) : Result()
    }

    /** 開啟：產生新金鑰 → 刷臉／指紋 → 把裝置金鑰加密存起來 */
    fun enable(activity: FragmentActivity, deviceToken: String, keyId: String, server: String, org: String, user: String, done: (Result) -> Unit) {
        val cipher = try {
            try { keyStore().deleteEntry(ALIAS) } catch (_: Exception) {}
            val c = Cipher.getInstance(TRANSFORMATION); c.init(Cipher.ENCRYPT_MODE, createKey()); c
        } catch (e: Exception) { done(Result.Failed("無法建立安全金鑰：${e.message ?: ""}")); return }
        prompt(activity, cipher, "開啟刷臉／指紋登入", "刷一下臉或指紋，確認是你本人", "取消") { r ->
            when (r) {
                is Result.Ok -> {
                    try {
                        val blob = BioCore.seal(cipher, deviceToken)
                        p.edit().putString("blob", blob).putString("keyId", keyId).putString("server", server.trimEnd('/'))
                            .putString("org", org.uppercase()).putString("user", user).putBoolean("declined", false).apply()
                        done(Result.Ok(""))
                    } catch (e: Exception) { clear(); done(Result.Failed("加密失敗：${e.message ?: ""}")) }
                }
                else -> { try { keyStore().deleteEntry(ALIAS) } catch (_: Exception) {}; done(r) }
            }
        }
    }

    /** 登入：刷臉／指紋 → 解開裝置金鑰 */
    fun unlock(activity: FragmentActivity, done: (Result) -> Unit) {
        val packed = BioCore.unpack(p.getString("blob", null))
        val key = try { keyStore().getKey(ALIAS, null) as? SecretKey } catch (_: Exception) { null }
        if (packed == null || key == null) { clear(); done(Result.Failed(BioCore.TEXT_INVALIDATED, invalidated = true)); return }
        val cipher = try {
            val c = Cipher.getInstance(TRANSFORMATION); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(BioCore.GCM_TAG_BITS, packed.first)); c
        } catch (e: KeyPermanentlyInvalidatedException) {
            clear(); done(Result.Failed(BioCore.TEXT_INVALIDATED, invalidated = true)); return
        } catch (e: Exception) { clear(); done(Result.Failed(BioCore.TEXT_INVALIDATED, invalidated = true)); return }
        prompt(activity, cipher, "刷臉／指紋登入", "登入 Geelo 吉洛", "改用密碼登入") { r ->
            if (r is Result.Ok) {
                try { done(Result.Ok(BioCore.open(cipher, packed.second))) }
                catch (e: Exception) { clear(); done(Result.Failed(BioCore.TEXT_INVALIDATED, invalidated = true)) }
            } else done(r)
        }
    }

    private fun prompt(activity: FragmentActivity, cipher: Cipher, title: String, subtitle: String, negative: String, done: (Result) -> Unit) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title).setSubtitle(subtitle).setNegativeButtonText(negative)
            .setAllowedAuthenticators(BIOMETRIC_STRONG).setConfirmationRequired(false).build()
        val bp = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (result.cryptoObject?.cipher == null) done(Result.Failed("驗證沒有完成，請再試一次")) else done(Result.Ok(""))
            }
            override fun onAuthenticationError(code: Int, msg: CharSequence) {
                when (code) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED -> done(Result.Cancelled)
                    BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> done(Result.Failed(BioCore.TEXT_LOCKOUT))
                    BiometricPrompt.ERROR_NO_BIOMETRICS -> done(Result.Failed(BioCore.availText(BioCore.Avail.NONE_ENROLLED)))
                    else -> done(Result.Failed("無法完成刷臉／指紋：$msg"))
                }
            }
            // onAuthenticationFailed（沒認出來）時系統畫面會自己提示再試，不用處理
        })
        bp.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun hasKey(): Boolean = try { keyStore().containsAlias(ALIAS) } catch (_: Exception) { false }

    private fun createKey(): SecretKey {
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(b.build())
        return g.generateKey()
    }

    companion object {
        private const val ALIAS = "geelo_bio_login_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

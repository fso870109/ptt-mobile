package app.ptt.mobile.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import app.ptt.mobile.engine.PttEngine

/**
 * Catches OEM walkie-talkie PTT button broadcasts when the app / service is alive.
 * 只在使用者開啟「實體對講鍵」時由 PttService 動態註冊（Manifest 裡 exported=false、沒有 intent-filter）。
 * 只接受明確的「按下／放開」；不明格式不再當成切換，避免被其他 App 遠端開麥克風。
 */
class PttButtonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val engine = PttEngine.get(context)
        val action = intent.action ?: return
        val downActions = setOf(
            "android.intent.action.PTT_BUTTON_DOWN",
            "com.sonim.intent.action.PTT_KEY_DOWN",
        )
        val upActions = setOf(
            "android.intent.action.PTT_BUTTON_UP",
            "com.sonim.intent.action.PTT_KEY_UP",
        )
        when (action) {
            in downActions -> engine.pttDown("hw")
            in upActions -> engine.pttUp("hw")
            else -> {
                val ke = key(intent)
                if (ke != null) {
                    if (ke.action == KeyEvent.ACTION_DOWN && ke.repeatCount == 0) engine.pttDown("hw")
                    else if (ke.action == KeyEvent.ACTION_UP) engine.pttUp("hw")
                    return
                }
                val state = intent.getIntExtra("state", -1)
                when (state) {
                    1 -> engine.pttDown("hw")
                    0 -> engine.pttUp("hw")
                    else -> {
                        // 看不懂的廣播一律忽略：以前會當成「切換鎖定講話」，
                        // 等於任何 App 都能送一個廣播讓麥克風一直開著。
                    }
                }
            }
        }
    }

    companion object {
        /** 各家工業對講手機的側鍵廣播 */
        val ACTIONS = listOf(
            "android.intent.action.PTT_BUTTON",
            "android.intent.action.PTT_BUTTON_DOWN",
            "android.intent.action.PTT_BUTTON_UP",
            "com.android.action.PTT_BUTTON",
            "com.kodiak.intent.action.PTT_BUTTON",
            "com.sonim.intent.action.PTT_KEY_DOWN",
            "com.sonim.intent.action.PTT_KEY_UP",
            "com.sonim.action.PTT_BUTTON",
            "com.cta.intent.action.PTT_BUTTON",
            "android.intent.action.ACTION_PTT",
        )
    }

    private fun key(intent: Intent): KeyEvent? = if (Build.VERSION.SDK_INT >= 33) {
        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
    }
}

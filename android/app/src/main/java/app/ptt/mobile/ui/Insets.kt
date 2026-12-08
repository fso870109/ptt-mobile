package app.ptt.mobile.ui

import android.app.Activity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Android 15 起（targetSdk 35+）畫面一律延伸到狀態列與導覽列底下。
 * 這裡把系統列、瀏海、鍵盤的空間加成內距，內容不會被蓋住；鍵盤跳出時輸入框也會往上推。
 */
object Insets {
    fun apply(a: Activity) {
        WindowCompat.setDecorFitsSystemWindows(a.window, false)
        val root = a.findViewById<android.view.View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        // 淺色主題用深色狀態列圖示，深色主題用淺色圖示
        val night = (a.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }
}

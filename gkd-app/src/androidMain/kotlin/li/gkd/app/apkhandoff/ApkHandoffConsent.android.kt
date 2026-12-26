package li.gkd.app.apkhandoff

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import li.gkd.app.app

actual object ApkHandoffConsent {
    private val preferences by lazy { app.getSharedPreferences("apk_handoff_consent", Context.MODE_PRIVATE) }
    private val state by lazy { MutableStateFlow(preferences.getBoolean("enabled", false)) }

    actual val available: Boolean
        get() = app.packageManager.getLaunchIntentForPackage("com.openai.chatgpt") != null &&
            app.packageManager.getLaunchIntentForPackage("com.sec.android.app.myfiles") != null

    actual val enabled: StateFlow<Boolean>
        get() = state

    actual fun setEnabled(enabled: Boolean) {
        if (enabled && !available) return
        state.value = enabled
        preferences.edit().putBoolean("enabled", enabled).apply()
    }
}

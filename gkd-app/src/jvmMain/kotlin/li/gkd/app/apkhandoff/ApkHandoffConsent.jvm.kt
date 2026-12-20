package li.gkd.app.apkhandoff

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

actual object ApkHandoffConsent {
    actual val available: Boolean = false
    actual val enabled: StateFlow<Boolean> = MutableStateFlow(false)
    actual fun setEnabled(enabled: Boolean) { }
}

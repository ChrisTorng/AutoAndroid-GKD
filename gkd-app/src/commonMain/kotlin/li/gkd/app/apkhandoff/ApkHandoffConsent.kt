package li.gkd.app.apkhandoff

import kotlinx.coroutines.flow.StateFlow

/** A per-device opt-in, intentionally not imported with automation rules or backups. */
expect object ApkHandoffConsent {
    val available: Boolean
    val enabled: StateFlow<Boolean>
    fun setEnabled(enabled: Boolean)
}

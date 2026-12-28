package li.gkd.app.notificationrules

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class InstalledNotificationRule(val rule: NotificationOpenRule, val enabled: Boolean = false)

object NotificationRuleStore {
    private fun prefs(context: Context) = context.getSharedPreferences("notification_open_rules", Context.MODE_PRIVATE)

    fun list(context: Context): List<InstalledNotificationRule> =
        Json.decodeFromString(prefs(context).getString("rules", "[]") ?: "[]")

    private fun save(context: Context, rules: List<InstalledNotificationRule>) {
        prefs(context).edit().putString("rules", Json.encodeToString(rules)).apply()
    }

    fun install(context: Context, rule: NotificationOpenRule) {
        // A new or changed rule is disabled until the user explicitly enables it.
        save(context, list(context).filterNot { it.rule.id == rule.id } + InstalledNotificationRule(rule))
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) =
        save(context, list(context).map { if (it.rule.id == id) it.copy(enabled = enabled) else it })

    fun remove(context: Context, id: String) =
        save(context, list(context).filterNot { it.rule.id == id })

    fun recordResult(context: Context, result: String) {
        prefs(context).edit().putString("lastResult", result).apply()
    }

    fun lastResult(context: Context): String = prefs(context).getString("lastResult", "").orEmpty()
}

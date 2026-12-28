package li.gkd.app.notificationrules

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Local, explicit notification-opening rule; notification action buttons are never invoked. */
@Serializable
data class NotificationOpenRule(
    val version: Int,
    val id: String,
    val name: String,
    val appId: String,
    val title: String,
    val text: String,
    val action: String,
) {
    fun validate(): NotificationOpenRule = apply {
        require(version == 1 && action == "openNotification")
        require(id.matches(Regex("[a-zA-Z0-9._-]{1,80}")))
        require(name.isNotBlank() && name.length <= 120)
        require(appId.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")))
        require(title.isNotBlank() && title.length <= 256)
        require(text.isNotBlank() && text.length <= 512)
    }

    fun matches(packageName: String, notificationTitle: String?, notificationText: String?): Boolean =
        appId == packageName && title == notificationTitle && text == notificationText

    companion object {
        fun parse(source: String): NotificationOpenRule {
            require(source.length <= 8192)
            return Json.decodeFromString<NotificationOpenRule>(source).validate()
        }
    }
}

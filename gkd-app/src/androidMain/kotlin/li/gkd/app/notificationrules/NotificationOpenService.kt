package li.gkd.app.notificationrules

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import li.gkd.app.service.A11yService

class NotificationOpenService : NotificationListenerService() {
    private val handled = mutableSetOf<String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (Build.VERSION.SDK_INT < 31) return
        val notification = sbn.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val rules = NotificationRuleStore.list(this)
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val rule = rules.firstOrNull { it.enabled && it.rule.matches(sbn.packageName, title, text) }?.rule ?: return

        if (sbn.key in handled) return
        // Never operate the lock screen or wake the phone. Never invoke an action button.
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
            getSystemService(PowerManager::class.java)?.isInteractive != true) return
        val accessibility = A11yService.instance ?: return
        val intent = notification.contentIntent ?: return
        if (!intent.isActivity || intent.creatorPackage != sbn.packageName) return
        handled.add(sbn.key)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                ).toBundle()
                intent.send(accessibility, 0, null, null, null, null, options)
            } else {
                intent.send()
            }
            NotificationRuleStore.recordResult(this, "${rule.name}: open requested")
        } catch (e: Exception) {
            NotificationRuleStore.recordResult(this, "${rule.name}: ${e.javaClass.simpleName}")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        handled.remove(sbn.key)
    }
}

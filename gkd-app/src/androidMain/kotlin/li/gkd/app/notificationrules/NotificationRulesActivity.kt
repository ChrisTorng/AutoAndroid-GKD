package li.gkd.app.notificationrules

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import li.gkd.app.service.A11yService

class NotificationRulesActivity : Activity() {
    private lateinit var panel: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { addView(panel) })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun label(value: String, size: Float = 16f) {
        panel.addView(TextView(this).apply { text = value; textSize = size; setPadding(0, 8, 0, 8) })
    }

    private fun button(title: String, action: () -> Unit) {
        panel.addView(Button(this).apply { text = title; isAllCaps = false; setOnClickListener { action() } })
    }

    private fun render() {
        panel.removeAllViews()
        label("Notification rules", 25f)
        val granted = getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(this, NotificationOpenService::class.java)) == true
        label("Notification access: " + if (granted) "Enabled" else "Disabled")
        label("Accessibility: " + if (A11yService.instance != null) "Enabled" else "Disabled")
        label("Open only the notification itself, on an unlocked, active screen (Android 12+).")
        button("Notification access settings") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        button("Import notification rule file") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }, 1)
        }
        button("Import rule from clipboard") {
            importRule(getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty())
        }
        for (installed in NotificationRuleStore.list(this)) {
            val rule = installed.rule
            panel.addView(CheckBox(this).apply {
                text = rule.name
                isChecked = installed.enabled
                setOnCheckedChangeListener { _, checked -> NotificationRuleStore.setEnabled(this@NotificationRulesActivity, rule.id, checked) }
            })
            label("${rule.appId}\n${rule.title}\n${rule.text}", 14f)
            button("Remove rule") {
                NotificationRuleStore.remove(this, rule.id)
                render()
            }
        }
        val result = NotificationRuleStore.lastResult(this)
        if (result.isNotBlank()) label(result, 14f)
    }

    @Deprecated("Activity result is scoped to this native settings activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK) return
        try {
            val source = data?.data?.let { uri ->
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    val chars = CharArray(8193)
                    var count = 0
                    while (count < chars.size) {
                        val read = reader.read(chars, count, chars.size - count)
                        if (read < 0) break
                        count += read
                    }
                    String(chars, 0, count)
                }
            }.orEmpty()
            importRule(source)
        } catch (e: Exception) {
            Toast.makeText(this, "Cannot read rule file", Toast.LENGTH_LONG).show()
        }
    }

    private fun importRule(source: String) {
        val rule = try { NotificationOpenRule.parse(source) } catch (e: Exception) {
            Toast.makeText(this, "Invalid notification rule", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Import notification rule")
            .setMessage("${rule.name}\n${rule.appId}\n${rule.title}\n${rule.text}\n\nEnable the rule after importing it.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Import") { _, _ -> NotificationRuleStore.install(this, rule); render() }.show()
    }
}

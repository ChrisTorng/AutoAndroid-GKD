package li.gkd.app.notificationrules

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFails

class NotificationOpenRuleTest {
    private val json = """{"version":1,"id":"test","name":"Open","appId":"com.azure.authenticator","title":"Approve sign-in?","text":"user@example.com","action":"openNotification"}"""

    @Test fun exactPackageTitleAndTextAreRequired() {
        val rule = NotificationOpenRule.parse(json)
        assertTrue(rule.matches("com.azure.authenticator", "Approve sign-in?", "user@example.com"))
        assertFalse(rule.matches("com.other.app", "Approve sign-in?", "user@example.com"))
        assertFalse(rule.matches("com.azure.authenticator", "Approve sign-in?", "another@example.com"))
        assertFalse(rule.matches("com.azure.authenticator", "Approve sign-in", "user@example.com"))
        assertFalse(rule.matches("com.azure.authenticator", null, null))
    }

    @Test fun rejectOtherActionsAndEmptyFilters() {
        assertFails { NotificationOpenRule.parse(json.replace("openNotification", "approve")) }
        assertFails { NotificationOpenRule.parse(json.replace("user@example.com", "")) }
        assertFails { NotificationOpenRule.parse(json.replace("com.azure.authenticator", "*")) }
        assertFails { NotificationOpenRule.parse(json.replace("\"version\":1", "\"version\":2")) }
    }
}

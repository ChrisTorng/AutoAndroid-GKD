package li.gkd.app.subscription

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import li.gkd.db.SubscriptionIds

class ClipboardRuleReplacementTest {
    private val appId = "com.example.app"
    private val original = "{key: 7, name: 'Original', enable: false, rules: [{matches: \"[text='old']\"}]}"
    private val replacement = "{key: 20, name: 'Replacement', enable: true, rules: [{matches: \"[text='new']\"}]}"
    private val appGroup = assertIs<SubscriptionEditResult.Success<RawSubscription.RawAppGroup>>(
        parse(original).parseAppGroup(appId),
    ).value
    private val globalGroup = assertIs<SubscriptionEditResult.Success<RawSubscription.RawGlobalGroup>>(
        parse(original).parseGlobalGroup(),
    ).value
    private val local = RawSubscription(
        id = SubscriptionIds.LOCAL,
        name = "Local",
        version = 1,
        apps = listOf(RawSubscription.RawApp(appId, name = null, groups = listOf(appGroup))),
        globalGroups = listOf(globalGroup),
    )

    @Test
    fun replacesAppOrGlobalWithoutImportingThePastedKeyOrEnableState() {
        val appResult = assertIs<SubscriptionEditResult.Success<RawSubscription>>(
            local.replaceGroupFromClipboard(appId, appGroup, replacement),
        ).value
        assertEquals(7, appResult.getAppGroups(appId).single().key)
        assertEquals(false, appResult.getAppGroups(appId).single().enable)
        assertEquals("Replacement", appResult.getAppGroups(appId).single().name)
        assertEquals(listOf(globalGroup), appResult.globalGroups)

        val globalResult = assertIs<SubscriptionEditResult.Success<RawSubscription>>(
            local.replaceGroupFromClipboard(null, globalGroup, replacement),
        ).value
        assertEquals(7, globalResult.globalGroups.single().key)
        assertEquals(false, globalResult.globalGroups.single().enable)
        assertEquals("Replacement", globalResult.globalGroups.single().name)
        assertEquals(local.apps, globalResult.apps)
    }

    @Test
    fun invalidClipboardOrConcurrentChangeDoesNotYieldAReplacement() {
        for (source in listOf(
            " ", "{", "{name: 'Broken', rules: [{matches: '['}]}",
            "{id: 'other', groups: [$replacement]}",
            "{id: '$appId', groups: [$original, $replacement]}",
        )) {
            assertIs<SubscriptionEditResult.Rejected>(local.replaceGroupFromClipboard(appId, appGroup, source))
        }
        assertIs<SubscriptionEditResult.Rejected>(
            local.replaceGroupFromClipboard(appId, appGroup.copy(name = "Stale"), replacement),
        )
        assertIs<SubscriptionEditResult.Rejected>(
            local.copy(apps = emptyList()).replaceGroupFromClipboard(appId, appGroup, replacement),
        )
        assertIs<SubscriptionEditResult.Rejected>(
            local.copy(id = 42).replaceGroupFromClipboard(null, globalGroup, replacement),
        )
        assertEquals("Original", local.getAppGroups(appId).single().name)
    }

    private fun parse(source: String) =
        assertIs<SubscriptionEditResult.Success<SubscriptionInputParser>>(SubscriptionInputParser.parse(source)).value
}

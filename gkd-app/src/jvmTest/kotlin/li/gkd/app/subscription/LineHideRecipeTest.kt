package li.gkd.app.subscription

import li.gkd.app.rule.RuleExecutionParameters
import org.junit.Assert.*
import org.junit.Test

class LineHideRecipeTest {
    private fun legacy() = RawSubscriptionParser.parse(
        """{id:1,name:'Test',version:1,apps:[{id:'jp.naver.line.android',groups:[{
            key:1001,name:'Auto-hide selected chat',enable:true,matchRoot:true,
            activityIds:['jp.naver.line.android.activity.main.MainActivity'],
            rules:[
                {key:0,action:'longClick',matches:'@[longClickable=true] > TextView[index=1][text="Example A"]'},
                {key:1,preKeys:[0],action:'click',matches:['[text="Example A"]','[text="Mark as read"]','@[clickable=true] > TextView[text="Hide"]']},
                {key:2,preKeys:[1],matches:'[text="Hide"]'},
                {key:3,action:'longClick',matches:'@[longClickable=true] > TextView[index=1][text="Example B"]'},
                {key:4,preKeys:[3],action:'click',matches:['[text="Example B"]','[text="Mark as read"]','@[clickable=true] > TextView[text="Hide"]']},
                {key:5,preKeys:[4],matches:'[text="Hide"]'}
            ]
        }]}]}"""
    )

    @Test
    fun migrationPreservesNamesAndProducesThreeValidatedRules() {
        val original = legacy()
        val group = original.apps.single().groups.single()
        assertEquals(listOf("Example A", "Example B"), group.hiddenChatNames)
        assertEquals(3, group.rules.size)
        assertTrue(group.activityIds.isNullOrEmpty())
        assertTrue(group.valid)
        assertTrue(group.rules.all { it.getAllSelectorStrings().none { source -> source.contains("Example A") || source.contains("Example B") } })
        val expanded = RuleExecutionParameters.resolve(group.rules.first(), group).matches.last()
        assertTrue(expanded.contains("text=\"Example A\"||text=\"Example B\""))
        assertNotNull(group.compilation.selector(expanded))
        assertEquals(group, AutoAndroidRuleFormat.decode(AutoAndroidRuleFormat.encode(original)).apps.single().groups.single())
    }

    @Test
    fun changingNamesDoesNotRewriteTemplatesAndUsesExactEscaping() {
        val group = legacy().apps.single().groups.single()
        val edited = group.copy(hiddenChatNames = listOf("A\"B", "C\\D"))
        assertEquals(group.rules, edited.rules)
        assertTrue(edited.valid)
        val originalSource = edited.rules.first().matches!!.last()
        val expanded = LineHideRecipe.expand(edited, originalSource)
        assertTrue(expanded.contains("text=\"A\\\"B\""))
        assertTrue(expanded.contains("text=\"C\\\\D\""))
        assertNotNull(edited.compilation.selector(originalSource))
        assertNotNull(edited.compilation.selector(expanded))
    }
}

package li.gkd.app.subscription

import li.gkd.app.rule.RuleContinuationGate
import li.gkd.app.rule.RuleExecutionParameters
import org.junit.Assert.*
import org.junit.Test

class ParameterizedRulesTest {
    private fun group(source: String) = RawSubscriptionParser.parse(
        """{id:1,name:'Test',version:1,apps:[{id:'example.app',groups:[$source]}]}"""
    ).apps.single().groups.single()

    private fun generic() = group("""{
        key:10,name:'Any app recipe',matchRoot:true,
        parameters:{names:{type:'stringList',label:'Names',values:['A','B']},button:{type:'string',value:'OK'}},
        continuations:[{from:1,to:2,timeoutMs:5000}],
        rules:[
            {key:0,action:'longClick',matches:'@[longClickable=true] > TextView[{{in:text:names}}]'},
            {key:1,action:'clickNode',matches:'@[clickable=true] > TextView[text={{value:button}}]'},
            {key:2,action:'clickNode',matches:'@[clickable=true] > TextView[text="Confirm"]'}
        ]
    }""")

    @Test fun genericParametersAreCompiledAndRulesRemainUnchanged() {
        val g = generic()
        assertTrue(g.validationError.toString(), g.valid)
        assertEquals(3,g.rules.size)
        val raw = g.rules.first().matches!!.single()
        val expanded = RuleExecutionParameters.resolve(g.rules.first(),g).matches.single()
        assertTrue(expanded.contains("text=\"A\"||text=\"B\""))
        assertNotNull(g.compilation.selector(raw))
        assertNotNull(g.compilation.selector(expanded))
        val changed = g.copy(parameters=g.parameters!! + ("names" to RuleParameter("stringList",values=listOf("C\"D","E\\F"))))
        assertEquals(g.rules,changed.rules)
        assertTrue(changed.validationError.toString(),changed.valid)
        assertNotEquals(expanded,RuleExecutionParameters.resolve(changed.rules.first(),changed).matches.single())
        assertTrue(g.copy(parameters=g.parameters!! + ("names" to RuleParameter("stringList"))).valid)
        assertFalse(g.copy(parameters=emptyMap()).valid)
        assertFalse(g.copy(continuations=listOf(RuleContinuation(0,2))).valid)
    }

    @Test fun continuationReceiptCannotCrossGroupAppEpochOrTimeout() {
        val g=generic(); val link=g.continuations!!.single(); val gate=RuleContinuationGate()
        assertFalse(gate.permits("example.app",1,g,link,10,100))
        gate.record("example.app",1,g,1,10,100)
        assertTrue(gate.permits("example.app",1,g,link,10,200))
        assertFalse(gate.permits("other.app",1,g,link,10,200))
        assertFalse(gate.permits("example.app",2,g,link,10,200))
        assertFalse(gate.permits("example.app",1,g.copy(name="Changed"),link,10,200))
        assertFalse(gate.permits("example.app",1,g,link,11,200))
        assertFalse(gate.permits("example.app",1,g,link,10,5101))
        gate.clear()
        assertFalse(gate.permits("example.app",1,g,link,10,200))
    }

    @Test fun legacyMigrationPreservesNamesWithoutLiveRecipe() {
        val g=group("""{key:1001,name:'Auto-hide selected chat',hiddenChatNames:['Example A','Example B'],matchRoot:true,
            rules:[{key:0,action:'longClick',matches:['@[longClickable=true] > TextView[{{hiddenChatNames}}]']},
            {key:1,action:'clickNode',matches:['[text="Hide"]']},
            {key:2,action:'clickNode',matches:['[text="Confirm"]']}]}""")
        assertEquals(listOf("Example A","Example B"),g.parameters!!["hiddenChatNames"]!!.values)
        assertTrue(g.validationError.toString(),g.valid)
        assertTrue(g.rules.first().matches!!.single().contains("{{in:text:hiddenChatNames}}"))
        assertEquals(listOf(RuleContinuation(1,2,5000)),g.continuations)
        val subscription = RawSubscription(1,"Test",1,apps=listOf(RawSubscription.RawApp("example.app",null,listOf(g))))
        assertEquals(g,AutoAndroidRuleFormat.decode(AutoAndroidRuleFormat.encode(subscription)).apps.single().groups.single())
    }
}

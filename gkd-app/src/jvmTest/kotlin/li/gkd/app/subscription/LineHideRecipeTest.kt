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

    @Test fun switchAppRequiresValidTerminalContinuation() {
        val g = generic()
        val switched = g.copy(rules = g.rules.map { rule ->
            if (rule.key == 2) rule.copy(action = "switchApp:example.target") else rule
        })
        assertTrue(switched.validationError.toString(), switched.valid)
        assertEquals("example.target", ParameterizedRules.switchAppPackage(switched.rules.last().action))
        assertFalse(switched.copy(continuations = emptyList()).valid)
        assertFalse(switched.copy(continuations = listOf(RuleContinuation(2, 1))).valid)
        assertFalse(switched.copy(rules = switched.rules.map { r ->
            if (r.key == 2) r.copy(action = "switchApp:bad/target") else r
        }).valid)
    }

    @Test fun multiStageInstallationRulesCompile() {
        val edge = group("""{"key":1218,"name":"Tampermonkey - 安裝、更新及關閉安裝頁籤","desc":"Edge Dev：僅自動安裝 ExampleOwner/ExampleScripts；以 Reinstall 確認安裝完成，不按 Reinstall。 完成後以套件名稱切換回 ChatGPT（需新版 APK）。","matchRoot":true,"actionCd":500,"rules":[{"key":1,"name":"Custom Tab 開啟選單","activityIds":["org.chromium.chrome.browser.customtabs.CustomTabActivity"],"action":"clickNode","matches":["[vid=\"url_bar\"][text=\"raw.githubusercontent.com\"][visibleToUser=true]","[vid=\"menu_button\"][desc=\"Customize and control Microsoft Edge\"][clickable=true][visibleToUser=true]"],"actionMaximum":1},{"key":2,"name":"Open in Edge Dev browser","activityIds":["org.chromium.chrome.browser.customtabs.CustomTabActivity"],"action":"clickNode","matches":["[text=\"Open in Edge Dev browser\"][visibleToUser=true]","[vid=\"open_in_browser_id\"][clickable=true][visibleToUser=true]"]},{"key":3,"name":"Install 或 Update","activityIds":["org.chromium.chrome.browser.ChromeTabbedActivity"],"action":"clickNode","matches":["[name=\"android.view.View\"][text*=\"SOURCE https://raw.githubusercontent.com/ExampleOwner/ExampleScripts/\"][text*=\".user.js\"][text*=\"Userscript installation\" || text*=\"Userscript update\"]","[name=\"android.widget.Button\"][text=\"Cancel\"][visibleToUser=true]","[name=\"android.widget.Button\"][text=\"Update\" || text=\"Install\"][clickable=true][visibleToUser=true]"],"actionCd":2500},{"key":4,"name":"Reinstall 已出現：開啟頁籤列表","activityIds":["org.chromium.chrome.browser.ChromeTabbedActivity"],"action":"clickNode","matches":["[name=\"android.view.View\"][text*=\"SOURCE https://raw.githubusercontent.com/ExampleOwner/ExampleScripts/\"][text*=\".user.js\"][text*=\"Userscript re-installation\"]","[name=\"android.widget.Button\"][text=\"Reinstall\"][clickable=true][visibleToUser=true]","[vid=\"tab_center_button\"][desc=\"Switch or close tabs\"][clickable=true][visibleToUser=true]"],"actionCd":1500},{"key":5,"name":"關閉 Userscript re-installation","action":"clickNode","matches":["[vid=\"menu_button\"][desc=\"Manage open tabs\"][visibleToUser=true]","[vid=\"action_button\"][desc=\"Close Userscript re-installation tab\"][clickable=true][visibleToUser=true]"]},{"key":6,"name":"關閉剩餘 Script Installation","action":"clickNode","matches":["[vid=\"menu_button\"][desc=\"Manage open tabs\"][visibleToUser=true]","[vid=\"action_button\"][desc=\"Close Script Installation | Tampermonkey tab\"][clickable=true][visibleToUser=true]"],"excludeMatches":["[vid=\"action_button\"][desc=\"Close Userscript re-installation tab\"][clickable=true][visibleToUser=true]"]},{"key":7,"name":"只有 Script Installation 時關閉","action":"clickNode","matches":["[vid=\"menu_button\"][desc=\"Manage open tabs\"][visibleToUser=true]","[vid=\"action_button\"][desc=\"Close Script Installation | Tampermonkey tab\"][clickable=true][visibleToUser=true]"],"excludeMatches":["[vid=\"action_button\"][desc=\"Close Userscript re-installation tab\"][clickable=true][visibleToUser=true]"]},{"key":8,"name":"完成：切換回 ChatGPT","action":"switchApp:example.target","matches":["[vid=\"menu_button\"][desc=\"Manage open tabs\"][visibleToUser=true]"],"excludeMatches":["[vid=\"tab_title\"][text=\"Userscript re-installation\"]","[vid=\"tab_title\"][text=\"Script Installation | Tampermonkey\"]"]},{"key":9,"name":"完成：切換回 ChatGPT","action":"switchApp:example.target","matches":["[vid=\"menu_button\"][desc=\"Manage open tabs\"][visibleToUser=true]"],"excludeMatches":["[vid=\"tab_title\"][text=\"Userscript re-installation\"]","[vid=\"tab_title\"][text=\"Script Installation | Tampermonkey\"]"]},{"key":10,"name":"完成：切換回 ChatGPT","action":"switchApp:example.target","matches":["[vid=\"menu_button\"][desc=\"Manage open tabs\"][visibleToUser=true]"],"excludeMatches":["[vid=\"tab_title\"][text=\"Userscript re-installation\"]","[vid=\"tab_title\"][text=\"Script Installation | Tampermonkey\"]"]}],"continuations":[{"from":1,"to":2,"timeoutMs":10000},{"from":4,"to":5,"timeoutMs":10000},{"from":5,"to":6,"timeoutMs":10000},{"from":4,"to":7,"timeoutMs":10000},{"from":5,"to":8,"timeoutMs":10000},{"from":6,"to":9,"timeoutMs":10000},{"from":7,"to":10,"timeoutMs":10000}]}""")
        assertTrue(edge.validationError.toString(), edge.valid)
        val chat = group("""{"key":1218,"name":"Tampermonkey - 信任自己的 userscript 連結","matchRoot":true,"actionCd":1000,"rules":[{"key":1,"name":"Open Link：僅自己的 TampermonkeyScripts","activityIds":["com.openai.chatgpt.MainActivity"],"action":"clickNode","matches":["[text=\"Check this link is safe\"][visibleToUser=true]","[text~=\"^https://raw\\\\.githubusercontent\\\\.com/ExampleOwner/ExampleScripts/[^\\\\s?#]+\\\\.user\\\\.js(?:\\\\?[^\\\\s]*)?$\"][visibleToUser=true]","@[name=\"android.view.View\"][clickable=true][visibleToUser=true] >4 [text=\"Open Link\"][visibleToUser=true]"]}]}""")
        assertTrue(chat.validationError.toString(), chat.valid)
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

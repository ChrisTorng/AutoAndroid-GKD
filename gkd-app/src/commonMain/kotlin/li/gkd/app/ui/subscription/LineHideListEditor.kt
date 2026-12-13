package li.gkd.app.ui.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import li.gkd.app.subscription.RawSubscription

/** Local name-list editor for the existing LINE Hide recipe; no new rule-engine syntax. */
internal object LineHideListEditor {
    data class Managed(val group: RawSubscription.RawAppGroup, val names: List<String>)

    fun names(source: String): List<String> =
        source.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun recognize(appId: String?, raw: RawSubscription.RawGroupProps?): Managed? {
        if (appId != "jp.naver.line.android") return null
        val group = raw as? RawSubscription.RawAppGroup ?: return null
        if (group.name != "Auto-hide selected chat") return null
        // Migrate the original three-step rule, or a previously generated list.
        val menuRules = group.rules.filter { rule -> rule.matches?.any { it == "[text=\"Mark as read\"]" || it == "TextView[text=\"Delete\"][visibleToUser=true]" } == true }
        if (menuRules.isEmpty() || group.rules.size != menuRules.size * 3) return null
        val names = menuRules.map { rule ->
            val selector = rule.matches?.firstOrNull() ?: return null
            if (!selector.startsWith("[text=") || !selector.endsWith("]")) return null
            val literal = selector.removePrefix("[text=").removeSuffix("]")
            val value = runCatching { Json.parseToJsonElement(literal) as? JsonPrimitive }.getOrNull()
                ?: return null
            if (!value.isString || value.content.isBlank()) return null
            value.content
        }.distinct()
        return Managed(group, names)
    }

    private fun quoted(value: String): String = JsonPrimitive(value).toString()
    private fun texts(vararg values: String): JsonArray = JsonArray(values.map { JsonPrimitive(it) })
    private fun predecessor(key: Int): JsonArray = JsonArray(listOf(JsonPrimitive(key)))

    fun generate(group: RawSubscription.RawAppGroup, names: List<String>): String {
        val rules = names.flatMapIndexed { index, name ->
            val key = index * 3
            val nameLiteral = quoted(name)
            listOf(
                buildJsonObject {
                    put("key", key)
                    put("action", "longClick")
                    put("actionCd", 2000)
                    put("order", 20)
                    put("matches", texts("@[longClickable=true][visibleToUser=true] > TextView[index=1][text=$nameLiteral]"))
                    put("excludeMatches", texts("[text=\"Hide\"]"))
                },
                buildJsonObject {
                    put("key", key + 1)
                    // A popup can invalidate the long-press execution before its receipt is committed.
                    // The exact popup title and structure below identify the selected chat instead.
                    put("action", "clickNode")
                    put("order", 10)
                    put("actionCd", 300)
                    put("matches", texts(
                        "[text=$nameLiteral]",
                        "TextView[text=\"Delete\"][visibleToUser=true]",
                        "[childCount=2] > TextView[text=$nameLiteral][index=0]",
                        "@[clickable=true][visibleToUser=true] > TextView[text=\"Hide\"][index=0]",
                    ))
                },
                buildJsonObject {
                    put("key", key + 2)
                    put("preKeys", predecessor(key + 1))
                    put("action", "clickNode")
                    put("order", 0)
                    put("actionCd", 300)
                    put("matches", texts(
                        "[text=\"Hiding chats doesn't delete their messages.\"]",
                        "[text=\"Cancel\"]",
                        "@[clickable=true][visibleToUser=true] > TextView[text=\"Hide\"][index=0]",
                    ))
                },
            )
        }
        return JsonObject(group.cacheJsonObject.toMutableMap().apply {
            put("rules", JsonArray(rules))
        }).toString()
    }
}

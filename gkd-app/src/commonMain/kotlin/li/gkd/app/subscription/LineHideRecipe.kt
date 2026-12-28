package li.gkd.app.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One-way migration of the retired LINE-specific format. New rules never use this recipe. */
internal object LegacyLineRuleMigration {
    private fun strings(vararg values: String) = JsonArray(values.map { JsonPrimitive(it) })
    private fun text(element: kotlinx.serialization.json.JsonElement?) = (element as? JsonPrimitive)?.content
    private fun matches(rule: JsonObject): List<String> = when(val m = rule["matches"]) {
        is JsonArray -> m.mapNotNull(::text)
        is JsonPrimitive -> listOf(m.content)
        else -> emptyList()
    }

    fun upgrade(source: JsonObject): JsonObject {
        if (source["parameters"] != null || text(source["name"]) != "Auto-hide selected chat") return source
        val oldRules = (source["rules"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return source
        val oldNames = source["hiddenChatNames"] as? JsonArray
        val names = if (oldNames != null) oldNames.mapNotNull(::text) else {
            val menus = oldRules.filter { rule -> matches(rule).any { it == "[text=\"Mark as read\"]" || it == "TextView[text=\"Delete\"][visibleToUser=true]" } }
            if (menus.isEmpty() || oldRules.size != menus.size * 3) return source
            menus.map { rule ->
                val first = matches(rule).firstOrNull() ?: return source
                if (!first.startsWith("[text=") || !first.endsWith("]")) return source
                val literal = runCatching { Json.parseToJsonElement(first.removePrefix("[text=").removeSuffix("]")) as? JsonPrimitive }.getOrNull() ?: return source
                if (!literal.isString) return source
                literal.content
            }
        }
        if (names.isEmpty()) return source
        // The legacy three-step template is used only to import the old representation.
        val token = "{{in:text:hiddenChatNames}}"
        val rules = if (oldNames != null && oldRules.size == 3) {
            oldRules.map { rule -> JsonObject(rule.toMutableMap().apply {
                for (key in listOf("matches","anyMatches","excludeMatches","excludeAllMatches")) {
                    val list = this[key] as? JsonArray ?: continue
                    put(key, JsonArray(list.map { item -> JsonPrimitive(text(item).orEmpty().replace("{{hiddenChatNames}}",token)) }))
                }
            }) }
        } else listOf(
            buildJsonObject {
                put("key",0); put("action","longClick"); put("order",20); put("actionCd",2000)
                put("matches",strings("@[longClickable=true][visibleToUser=true] > TextView[index=1][$token]"))
                put("excludeMatches",strings("[text=\"Hide\"]"))
            },
            buildJsonObject {
                put("key",1); put("action","clickNode"); put("order",10); put("actionCd",300)
                put("matches",strings("[childCount=2] > TextView[index=0][$token]","TextView[text=\"Delete\"][visibleToUser=true]","@[clickable=true][visibleToUser=true] > TextView[text=\"Hide\"][index=0]"))
            },
            buildJsonObject {
                put("key",2); put("action","clickNode"); put("order",0); put("actionCd",300)
                put("matches",strings("[text=\"Hiding chats doesn't delete their messages.\"]","[text=\"Cancel\"]","@[clickable=true][visibleToUser=true] > TextView[text=\"Hide\"][index=0]"))
            }
        )
        return JsonObject(source.toMutableMap().apply {
            remove("hiddenChatNames"); remove("activityIds")
            put("matchRoot",JsonPrimitive(true)); put("resetMatch",JsonPrimitive("app"))
            put("parameters",buildJsonObject {
                put("hiddenChatNames",buildJsonObject { put("type","stringList"); put("label","Hidden chats"); put("values",JsonArray(names.distinct().map { JsonPrimitive(it) })) })
            })
            put("rules",JsonArray(rules))
            put("continuations",JsonArray(listOf(buildJsonObject { put("from",1); put("to",2); put("timeoutMs",5000) })))
        })
    }
}

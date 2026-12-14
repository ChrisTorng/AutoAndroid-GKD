package li.gkd.app.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A local, explicitly selected LINE recipe. Names are data, not repeated rule source. */
object LineHideRecipe {
    const val APP_ID = "jp.naver.line.android"
    const val GROUP_NAME = "Auto-hide selected chat"
    const val MENU_KEY = 1
    const val CONFIRM_KEY = 2
    private const val TOKEN = "{{hiddenChatNames}}"

    fun names(group: RawSubscription.RawAppGroup): List<String>? {
        if (group.name != GROUP_NAME) return null
        group.hiddenChatNames?.let { return it.filter { name -> name.isNotBlank() }.distinct() }
        val menus = group.rules.filter { rule ->
            rule.matches?.any { it == "[text=\"Mark as read\"]" || it == "TextView[text=\"Delete\"][visibleToUser=true]" } == true
        }
        if (menus.isEmpty() || group.rules.size != menus.size * 3) return null
        return menus.map { rule ->
            val selector = rule.matches?.firstOrNull() ?: return null
            if (!selector.startsWith("[text=") || !selector.endsWith("]")) return null
            val literal = selector.removePrefix("[text=").removeSuffix("]")
            val value = runCatching { Json.parseToJsonElement(literal) as? JsonPrimitive }.getOrNull()
                ?: return null
            if (!value.isString || value.content.isBlank()) return null
            value.content
        }.distinct()
    }

    fun expand(group: RawSubscription.RawGroupProps, source: String): String {
        if (!source.contains(TOKEN)) return source
        val names = (group as? RawSubscription.RawAppGroup)?.hiddenChatNames ?: return source
        val expression = names.distinct().filter { it.isNotBlank() }
            .joinToString("||") { "text=" + JsonPrimitive(it).toString() }
            .ifEmpty { "text=null&&text!=null" }
        return source.replace(TOKEN, expression)
    }

    private fun selectors(vararg values: String) = JsonArray(values.map { JsonPrimitive(it) })

    fun generate(group: RawSubscription.RawAppGroup, names: List<String>): String {
        val rules = listOf(
            buildJsonObject {
                put("key", 0)
                put("action", "longClick")
                put("order", 20)
                put("actionCd", 2000)
                put("matches", selectors(
                    "[vid=\"app_main_root\"]",
                    "@[longClickable=true][visibleToUser=true] > TextView[index=1][$TOKEN]",
                ))
                put("excludeMatches", selectors("[text=\"Hide\"]"))
            },
            buildJsonObject {
                put("key", MENU_KEY)
                put("action", "clickNode")
                put("order", 10)
                put("actionCd", 300)
                put("matches", selectors(
                    "[childCount=2] > TextView[index=0][$TOKEN]",
                    "TextView[text=\"Delete\"][visibleToUser=true]",
                    "@[clickable=true][visibleToUser=true] > TextView[text=\"Hide\"][index=0]",
                ))
            },
            buildJsonObject {
                put("key", CONFIRM_KEY)
                put("action", "clickNode")
                put("order", 0)
                put("actionCd", 300)
                put("matches", selectors(
                    "[text=\"Hiding chats doesn't delete their messages.\"]",
                    "[text=\"Cancel\"]",
                    "@[clickable=true][visibleToUser=true] > TextView[text=\"Hide\"][index=0]",
                ))
            },
        )
        return JsonObject(group.cacheJsonObject.toMutableMap().apply {
            put("hiddenChatNames", JsonArray(names.distinct().map { JsonPrimitive(it) }))
            put("rules", JsonArray(rules))
            // The popup may not have an Activity class; selectors scope it to the exact LINE UI.
            remove("activityIds")
            put("matchRoot", JsonPrimitive(true))
            put("resetMatch", JsonPrimitive("app"))
        }).toString()
    }

    /** Upgrade the old name-per-rule representation when a LINE app rule set is loaded. */
    fun migrate(group: RawSubscription.RawAppGroup): RawSubscription.RawAppGroup {
        if (group.hiddenChatNames != null) return group
        val names = names(group) ?: return group
        return RawSubscriptionParser.parseAppGroup(Json.parseToJsonElement(generate(group, names)) as JsonObject)
    }
}

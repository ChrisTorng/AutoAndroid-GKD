package li.gkd.app.subscription

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

@Serializable
data class RuleParameter(
    val type: String,
    val label: String? = null,
    val values: List<String> = emptyList(),
    val value: String? = null,
)

@Serializable
data class RuleContinuation(val from: Int, val to: Int, val timeoutMs: Long = 5000L)

/** AutoAndroid extension; the selector grammar and upstream rule definitions remain unchanged. */
object ParameterizedRules {
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]{0,63}")
    private val token = Regex("""\{\{(?:in:(text|desc|id|vid):([A-Za-z_][A-Za-z0-9_]*)|value:([A-Za-z_][A-Za-z0-9_]*))\}\}""")

    const val switchAppPrefix = "switchApp:"
    private val appPackage = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    fun switchAppPackage(action: String?): String? =
        action?.takeIf { it.startsWith(switchAppPrefix) }
            ?.removePrefix(switchAppPrefix)?.takeIf { it.length <= 255 && appPackage.matches(it) }

    fun readParameters(element: JsonElement?): Map<String, RuleParameter>? =
        element?.let { SubscriptionJson.json.decodeFromJsonElement<Map<String, RuleParameter>>(it) }

    fun readContinuations(element: JsonElement?): List<RuleContinuation>? =
        element?.let { SubscriptionJson.json.decodeFromJsonElement<List<RuleContinuation>>(it) }

    fun validate(group: RawSubscription.RawAppGroup) {
        val parameters = group.parameters.orEmpty()
        require(parameters.size <= 32) { "At most 32 parameters" }
        parameters.forEach { (key, p) ->
            require(identifier.matches(key)) { "Invalid parameter identifier: $key" }
            require(p.label.orEmpty().length <= 100) { "Parameter label too long: $key" }
            when (p.type) {
                "stringList" -> {
                    require(p.value == null && p.values.size <= 200) { "Invalid string list: $key" }
                    require(p.values.all { it.isNotBlank() && it.length <= 512 && '\n' !in it && '\r' !in it }) { "Invalid list item: $key" }
                }
                "string" -> require(p.values.isEmpty() && p.value != null && p.value.length <= 512) { "Invalid string: $key" }
                else -> error("Unsupported parameter type: ${p.type}")
            }
        }
        val links = group.continuations.orEmpty()
        require(links.size <= 32 && links.map { it.to }.distinct().size == links.size) { "Invalid continuation targets" }
        group.rules.filter { it.action?.startsWith(switchAppPrefix) == true }.forEach { rule ->
            require(switchAppPackage(rule.action) != null) { "Invalid switchApp package name" }
            require(rule.key != null && links.any { it.to == rule.key } && links.none { it.from == rule.key }) {
                "switchApp requires a terminal local continuation"
            }
            require(rule.position == null && rule.swipeArg == null) { "switchApp does not accept coordinates" }
        }
        links.forEach { link ->
            require(link.from != link.to && link.timeoutMs in 100L..10000L) { "Invalid continuation duration or keys" }
            val from = group.rules.singleOrNull { it.key == link.from }
            val to = group.rules.singleOrNull { it.key == link.to }
            require(from != null && to != null && from.action == "clickNode" &&
                (to.action == "clickNode" || switchAppPackage(to.action) != null)) {
                "Continuations require a clickNode source and clickNode or terminal switchApp target"
            }
            require(to.preKeys.isNullOrEmpty()) { "Use continuations or preKeys for a target, not both" }
            require(!from.matches.isNullOrEmpty() && !to.matches.isNullOrEmpty()) { "Continuation steps require match selectors" }
        }
    }

    fun expand(group: RawSubscription.RawGroupProps, source: String): String {
        val params = (group as? RawSubscription.RawAppGroup)?.parameters.orEmpty()
        return token.replace(source) { match ->
            val attribute = match.groupValues[1]
            val key = match.groupValues[2].ifEmpty { match.groupValues[3] }
            val p = requireNotNull(params[key]) { "Undefined parameter: $key" }
            if (attribute.isNotEmpty()) {
                require(p.type == "stringList") { "Membership requires a stringList: $key" }
                p.values.distinct().joinToString("||") { "$attribute=" + JsonPrimitive(it).toString() }
                    .ifEmpty { "$attribute=null&&$attribute!=null" }.let { "($it)" }
            } else {
                require(p.type == "string") { "Value requires a string: $key" }
                JsonPrimitive(requireNotNull(p.value)).toString()
            }
        }
    }

    fun update(source: JsonObject, key: String, parameter: RuleParameter): String {
        val parameters = readParameters(source["parameters"]).orEmpty().toMutableMap()
        require(key in parameters)
        parameters[key] = parameter
        return SubscriptionJson.toJson5String(JsonObject(source + ("parameters" to SubscriptionJson.json.encodeToJsonElement(parameters))))
    }
}

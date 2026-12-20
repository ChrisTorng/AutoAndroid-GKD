package li.gkd.app.subscription

import kotlinx.serialization.json.JsonArray

fun RawSubscription.replaceGroupFromClipboard(
    appId: String?,
    expected: RawSubscription.RawGroupProps,
    text: String,
): SubscriptionEditResult<RawSubscription> {
    if (!isLocal) return SubscriptionEditResult.Rejected(SubscriptionFailureReason.RuleEditConflict)
    if (text.isBlank()) return SubscriptionEditResult.Rejected(SubscriptionFailureReason.RuleInputRequired)
    val parsed = when (val result = SubscriptionInputParser.parse(text, expected.key)) {
        is SubscriptionEditResult.Rejected -> return result
        is SubscriptionEditResult.Success -> result.value
    }
    val wrappedGroups = parsed.jsonObject["groups"] as? JsonArray
    if (wrappedGroups != null && (appId == null || wrappedGroups.size != 1)) {
        return SubscriptionEditResult.Rejected(SubscriptionFailureReason.RuleObjectRequired)
    }
    return when (expected) {
        is RawSubscription.RawAppGroup -> {
            val app = apps.find { it.id == appId }
                ?: return SubscriptionEditResult.Rejected(SubscriptionFailureReason.RuleMissing)
            when (val result = parsed.parseAppGroup(app.id)) {
                is SubscriptionEditResult.Rejected -> result
                is SubscriptionEditResult.Success -> editResult {
                    replaceAppGroup(
                        app, expected.key, expected,
                        result.value.copy(key = expected.key, enable = expected.enable),
                    )
                }
            }
        }
        is RawSubscription.RawGlobalGroup -> when (val result = parsed.parseGlobalGroup()) {
            is SubscriptionEditResult.Rejected -> result
            is SubscriptionEditResult.Success -> editResult {
                replaceGlobalGroup(
                    expected.key, expected,
                    result.value.copy(key = expected.key, enable = expected.enable),
                )
            }
        }
        else -> SubscriptionEditResult.Rejected(SubscriptionFailureReason.RuleObjectRequired)
    }
}

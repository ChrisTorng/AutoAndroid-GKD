package li.gkd.app.ui.subscription

import li.gkd.app.subscription.LineHideRecipe
import li.gkd.app.subscription.RawSubscription

internal object LineHideListEditor {
    data class Managed(val group: RawSubscription.RawAppGroup, val names: List<String>)

    fun names(source: String): List<String> =
        source.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun recognize(appId: String?, raw: RawSubscription.RawGroupProps?): Managed? {
        if (appId != LineHideRecipe.APP_ID) return null
        val group = raw as? RawSubscription.RawAppGroup ?: return null
        return LineHideRecipe.names(group)?.let { Managed(group, it) }
    }

    fun generate(group: RawSubscription.RawAppGroup, names: List<String>): String =
        LineHideRecipe.generate(group, names)
}

package li.gkd.app.rule

import li.gkd.app.subscription.RawSubscription
import li.gkd.app.subscription.RuleContinuation

/** A short-lived, single-use receipt, scoped to the local rule group and foreground app epoch. */
class RuleContinuationGate {
    private data class Receipt(
        val app: String, val subscription: Long, val group: RawSubscription.RawAppGroup,
        val from: Int, val epoch: Long, val at: Long,
    )
    private var receipt: Receipt? = null

    fun permits(app: String, subscription: Long, group: RawSubscription.RawAppGroup, link: RuleContinuation, epoch: Long, now: Long): Boolean {
        val r = receipt ?: return false
        return r.app == app && r.subscription == subscription && r.group == group &&
            r.from == link.from && r.epoch == epoch && now >= r.at && now-r.at <= link.timeoutMs
    }

    fun clear() { receipt = null }

    fun record(app: String, subscription: Long, group: RawSubscription.RawAppGroup, from: Int, epoch: Long, now: Long) {
        receipt = Receipt(app, subscription, group, from, epoch, now)
    }
}

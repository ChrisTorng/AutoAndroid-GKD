package li.gkd.app.matching.action

import android.content.ActivityNotFoundException
import android.content.Intent
import li.gkd.app.model.ActionResult
import li.gkd.app.service.A11yService

/** Bring the target's existing launcher task forward; never clear its task or open a URI. */
fun performSwitchApp(action: String, packageName: String): ActionResult {
    val service = A11yService.instance ?: return ActionResult(action, false)
    val launch = service.packageManager.getLaunchIntentForPackage(packageName)
        ?: return ActionResult(action, false)
    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        service.startActivity(launch)
        ActionResult(action, true)
    } catch (_: ActivityNotFoundException) {
        ActionResult(action, false)
    } catch (_: SecurityException) {
        ActionResult(action, false)
    }
}

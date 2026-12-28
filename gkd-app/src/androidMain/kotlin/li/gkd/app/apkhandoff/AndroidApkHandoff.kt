package li.gkd.app.apkhandoff

import android.app.KeyguardManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.time.LocalDateTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import li.gkd.app.matching.AndroidAutomationSessions
import li.gkd.app.matching.action.performSwitchApp
import li.gkd.app.resources.*
import li.gkd.app.service.A11yService
import li.gkd.app.settings.SettingsRepository
import li.gkd.app.util.ToastUtils
import org.jetbrains.compose.resources.getString

private const val chatgpt = "com.openai.chatgpt"
private const val myFiles = "com.sec.android.app.myfiles"
private const val previewMessage = "Preview unavailable. Download this file to open it in another app."

/** One foreground-only, opt-in transaction. No installer/system package is ever an action target. */
class AndroidApkHandoff(private val service: A11yService) {
    private var session: Job? = null
    private var inspection: Job? = null
    private var lastAttempt: String? = null

    fun observe(event: AccessibilityEvent) {
        if (!canRun() ||
            event.packageName?.toString() != chatgpt ||
            (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) ||
            session?.isActive == true || inspection?.isActive == true
        ) return
        inspection = service.scope.launch {
            delay(200)
            val root = activeRoot()?.takeIf { it.packageName?.toString() == chatgpt } ?: return@launch
            val tree = UiTree.capture(root) ?: return@launch
            val preview = tree.preview(completed = false)
            if (preview == null) {
                if (!tree.hasAttachmentPreview()) lastAttempt = null
                return@launch
            }
            if (!canRun() || preview.name == lastAttempt) return@launch
            lastAttempt = preview.name
            session = service.scope.launch {
                val completed = runHandoff(preview.name)
                if (ApkHandoffConsent.enabled.value) {
                    ToastUtils.show(getString(if (completed) Res.string.apk_handoff_opened else Res.string.apk_handoff_stopped))
                }
            }
        }
    }

    private suspend fun runHandoff(name: String): Boolean {
        val root = activeRoot()?.takeIf { it.packageName?.toString() == chatgpt } ?: return false
        if (UiTree.capture(root)?.preview(completed = false)?.name != name) return false
        val preflightStart = LocalDateTime.now()
        if (!switchTo(myFiles)) return false
        val start = loadFiles(previousApp = chatgpt) ?: return false
        if (!ApkHandoffPolicy.mayDownload(name, start.listing, preflightStart, LocalDateTime.now())) return false
        if (!switchTo(chatgpt)) return false
        val samePreview = waitFor(chatgpt, myFiles) { tree ->
            tree.preview(completed = false)?.takeIf { it.name == name }
        } ?: return false
        val downloadStart = LocalDateTime.now()
        val downloadButton = samePreview.button ?: return false
        if (!click(chatgpt, downloadButton) { tree ->
                tree.preview(completed = false)?.takeIf { it.name == name }?.button
            }
        ) return false
        waitFor(chatgpt, timeout = 35_000) { tree ->
            tree.preview(completed = true)?.takeIf { tree.windowId == downloadButton.windowId && it.name == name }
        } ?: return false
        if (!switchTo(myFiles)) return false
        loadFiles(previousApp = chatgpt) ?: return false
        val row = waitFor(myFiles) { tree ->
            val files = tree.fileList() ?: return@waitFor null
            val index = ApkHandoffPolicy.findNewRow(name, files.listing, downloadStart, LocalDateTime.now())
            index?.let(files.nodes::get)
        } ?: return false
        // The package installer owns every following step, including any permission/confirm prompt.
        return click(myFiles, row) { tree ->
            val files = tree.fileList() ?: return@click null
            val index = ApkHandoffPolicy.findNewRow(name, files.listing, downloadStart, LocalDateTime.now())
            index?.let(files.nodes::get)
        }
    }

    private suspend fun loadFiles(previousApp: String): FileList? {
        val screen = waitFor(myFiles, previousApp) { tree ->
            tree.fileList()?.let { FilesScreen(list = it) } ?: tree.installFilesButton()?.let { FilesScreen(open = it) }
        } ?: return null
        screen.list?.let { return it }
        if (!click(myFiles, screen.open ?: return null, UiTree::installFilesButton)) return null
        return waitFor(myFiles) { it.fileList() }
    }

    private suspend fun <T> waitFor(
        pkg: String,
        previousApp: String? = null,
        timeout: Long = 10_000,
        read: (UiTree) -> T?,
    ): T? {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline && canRun()) {
            val root = activeRoot()
            if (root != null) {
                val foreground = root.packageName?.toString()
                if (foreground == pkg) {
                    val tree = UiTree.capture(root)
                    if (tree != null) read(tree)?.let { return it }
                } else if (foreground != previousApp) {
                    return null
                }
            }
            delay(250)
        }
        return null
    }

    private fun canRun(): Boolean =
        ApkHandoffConsent.enabled.value && AndroidAutomationSessions.isEffective(service) &&
            SettingsRepository.settings.value.enableMatch &&
            service.getSystemService(PowerManager::class.java)?.isInteractive == true &&
            service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

    private fun activeRoot(): AccessibilityNodeInfo? {
        val window = service.windows.singleOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive && it.isFocused
        } ?: return null
        return service.rootInActiveWindow?.takeIf { it.windowId == window.id }
    }

    private fun click(
        pkg: String,
        node: AccessibilityNodeInfo,
        recheck: (UiTree) -> AccessibilityNodeInfo?,
    ): Boolean {
        if (!canRun() || (pkg != chatgpt && pkg != myFiles)) return false
        val root = activeRoot() ?: return false
        if (root.packageName?.toString() != pkg || root.windowId != node.windowId) return false
        val refreshed = UiTree.capture(root)?.let(recheck) ?: return false
        return refreshed == node &&
            refreshed.packageName?.toString() == pkg &&
            refreshed.isVisibleToUser && refreshed.isEnabled && refreshed.isClickable &&
            refreshed.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun switchTo(pkg: String): Boolean =
        canRun() && (pkg == chatgpt || pkg == myFiles) &&
            performSwitchApp("apk-handoff", pkg).result
}

private data class FilesScreen(val list: FileList? = null, val open: AccessibilityNodeInfo? = null)
private data class FileList(val listing: ApkHandoffPolicy.Listing, val nodes: List<AccessibilityNodeInfo>)
private data class Preview(val name: String, val button: AccessibilityNodeInfo? = null)

private class UiTree private constructor(private val nodes: List<Item>) {
    val windowId: Int get() = nodes.first().node.windowId

    private data class Item(val node: AccessibilityNodeInfo, val parent: Int, val depth: Int) {
        val id get() = node.viewIdResourceName?.substringAfterLast('/')
        val text get() = node.text?.toString()
        val desc get() = node.contentDescription?.toString()
        val visible get() = node.isVisibleToUser
        val button get() = visible && node.isEnabled && node.isClickable
    }

    private fun findUnique(test: (Item) -> Boolean): Int? = nodes.indices.filter { test(nodes[it]) }.singleOrNull()

    private fun isUnder(index: Int, ancestor: Int): Boolean {
        var parent = nodes[index].parent
        while (parent >= 0) {
            if (parent == ancestor) return true
            parent = nodes[parent].parent
        }
        return false
    }

    fun hasAttachmentPreview(): Boolean = nodes.any { it.visible && it.text == previewMessage }

    fun preview(completed: Boolean): Preview? {
        val marker = findUnique { it.visible && it.text == previewMessage } ?: return null
        val title = findUnique { it.visible && it.text?.let(ApkHandoffPolicy::isApkName) == true } ?: return null
        val common = commonAncestor(marker, title) ?: return null
        // Verified native attachment sheet: filename has its own container immediately under
        // the shared sheet, while preview placeholder is several levels below a sibling.
        val titleContainer = nodes[title].parent
        if (nodes[common].depth < 2 || nodes[titleContainer].parent != common || nodes[marker].depth < nodes[common].depth + 4) {
            return null
        }
        val name = nodes[title].text ?: return null
        val complete = findUnique { it.visible && it.text == "Download complete" }
        if (completed) {
            // ChatGPT displays download status in a separate overlay in the same window.
            val open = findUnique { it.visible && it.text == "Open" } ?: return null
            val banner = commonAncestor(complete ?: return null, open) ?: return null
            return Preview(name).takeIf { nodes[banner].depth >= 2 && !isUnder(banner, common) }
        }
        if (complete != null) return null
        val status = findUnique { it.visible && it.text == "Download" } ?: return null
        var index = status
        repeat(4) {
            val item = nodes[index]
            if (item.button || item.parent < 0 || index == titleContainer) return null
            index = item.parent
        }
        val action = nodes[index]
        if (action.node.className?.toString() != "android.view.View" || !action.button || action.parent != titleContainer) return null
        return Preview(name, action.node)
    }

    private fun commonAncestor(vararg indices: Int): Int? {
        var current = nodes[indices.first()].parent
        while (current >= 0) {
            if (indices.all { isUnder(it, current) }) return current
            current = nodes[current].parent
        }
        return null
    }

    fun installFilesButton(): AccessibilityNodeInfo? {
        val label = findUnique { it.visible && it.id == "main_text" && it.text == "Install files" }
            ?: return null
        val parent = nodes.getOrNull(nodes[label].parent) ?: return null
        if (parent.button) return parent.node
        val section = nodes.getOrNull(parent.parent) ?: return null
        return section.node.takeIf { section.button }
    }

    fun fileList(): FileList? {
        val recyclerIndex = findUnique { it.visible && it.id == "recycler_view" } ?: return null
        if (findUnique { it.visible && it.desc == "Date, Sort by" } == null ||
            findUnique { it.visible && it.desc == "Descending" } == null
        ) return null
        val recycler = nodes[recyclerIndex].node
        val rows = nodes.indices.filter { nodes[it].visible && nodes[it].id == "contents_container" && isUnder(it, recyclerIndex) }
        if (rows.isEmpty() && recycler.childCount != 0) return null
        val data = rows.map { row ->
            if (!nodes[row].button) return null
            val title = nodes.indices.singleOrNull { nodes[it].visible && nodes[it].id == "main_text" && isUnder(it, row) }
                ?.let(nodes::get) ?: return null
            val fileName = title.text ?: return null
            if (title.desc != "Installation file, $fileName") return null
            val time = nodes.indices.singleOrNull { nodes[it].visible && nodes[it].id == "sub_text_start" && isUnder(it, row) }
                ?.let { nodes[it].text } ?: return null
            ApkHandoffPolicy.Row(fileName, time)
        }
        return FileList(
            ApkHandoffPolicy.Listing(
                data,
                atTop = recycler.actionList.none {
                    it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ||
                        it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id
                },
                hasMore = recycler.isScrollable || recycler.actionList.any {
                    it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                        it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                },
            ),
            rows.map { nodes[it].node },
        )
    }

    companion object {
        fun capture(root: AccessibilityNodeInfo): UiTree? {
            val nodes = mutableListOf<Item>()
            fun read(node: AccessibilityNodeInfo, parent: Int, depth: Int): Boolean {
                if (nodes.size >= 750 || depth >= 40) return false
                val index = nodes.size
                nodes += Item(node, parent, depth)
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    if (!read(child, index, depth + 1)) return false
                }
                return true
            }
            return if (read(root, -1, 0)) UiTree(nodes) else null
        }
    }
}

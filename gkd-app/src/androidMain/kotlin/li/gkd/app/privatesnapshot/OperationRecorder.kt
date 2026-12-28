package li.gkd.app.privatesnapshot

import android.app.KeyguardManager
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.Toast
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import li.gkd.app.appScope
import li.gkd.app.data.captureNodeInfoList
import li.gkd.app.matching.input.currentTopActivity
import li.gkd.app.service.A11yService
import org.json.JSONArray
import org.json.JSONObject

// State and event ordering belong to the accessibility service's main thread.
internal class OperationRecorder(private val service: A11yService) {
    private class Session(val button: Button, val originalMask: Int) {
        val start = SystemClock.elapsedRealtime()
        val date = System.currentTimeMillis()
        val events = JSONArray()
        val parts = mutableListOf(JSONArray())
        val nodes get() = parts.last()
        var bytes = 0
        var dirty = true
        var lastScroll = -1000L
        var previous = ""
        var worker: Job? = null
        fun elapsed() = SystemClock.elapsedRealtime() - start
    }

    private var active: Session? = null
    val running get() = active != null
    private val wm get() = requireNotNull(service.getSystemService(WindowManager::class.java))
    private fun locked() = service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
    private fun allowed(pkg: String) = pkg.isNotBlank() && pkg != service.packageName && pkg != "com.android.systemui" && pkg != "com.azure.authenticator"

    fun start(): Boolean {
        if (running || locked()) return false
        val info = service.serviceInfo ?: return false
        val button = Button(service).apply {
            text = "● Stop"
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xDD9D1729.toInt())
            setOnClickListener { stop() }
            setOnLongClickListener {
                val params = layoutParams as WindowManager.LayoutParams
                params.gravity = if (params.gravity == (Gravity.END or Gravity.CENTER_VERTICAL))
                    Gravity.START or Gravity.CENTER_VERTICAL else Gravity.END or Gravity.CENTER_VERTICAL
                wm.updateViewLayout(this, params)
                true
            }
        }
        val s = Session(button, info.eventTypes)
        active = s
        try {
            wm.addView(button, WindowManager.LayoutParams(-2, -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL })
            info.eventTypes = info.eventTypes or AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or AccessibilityEvent.TYPE_VIEW_SCROLLED
            service.serviceInfo = info
        } catch (_: Exception) {
            stop()
            return false
        }
        s.worker = appScope.launch(Dispatchers.Main) {
            while (active === s) {
                delay(300)
                if (locked() || s.elapsed() >= 600000) { stop(); break }
                if (!s.dirty) continue
                s.dirty = false
                val at = s.elapsed()
                val activity = currentTopActivity.activityId
                try {
                    val frame = withContext(Dispatchers.IO) {
                        val root = service.rootInActiveWindow ?: return@withContext null
                        val pkg = root.packageName?.toString() ?: return@withContext null
                        if (!allowed(pkg) || root.isPassword) return@withContext null
                        val nodes = captureNodeInfoList(root)
                        if (nodes.isEmpty() || service.rootInActiveWindow?.packageName?.toString() != pkg)
                            return@withContext null
                        val array = JSONArray(Json.encodeToString(nodes.take(600)))
                        for (i in 0 until array.length()) {
                            val a = array.getJSONObject(i).getJSONObject("attr")
                            if (a.optBoolean("editable") || a.optBoolean("password")) {
                                a.put("text", JSONObject.NULL).put("desc", JSONObject.NULL)
                            }
                        }
                        Triple(pkg, array, nodes.size)
                    } ?: continue
                    if (active !== s || locked()) continue
                    val (pkg, array, total) = frame
                    val encoded = array.toString()
                    if (encoded == s.previous) continue
                    val size = encoded.toByteArray().size
                    val event = JSONObject().put("ms", at).put("kind","screen").put("pkg",pkg)
                        .put("activity",activity).put("offset",s.nodes.length()).put("total",total)
                    if ((s.nodes.length()+array.length() > 5000 || s.bytes+size > 3000000) && s.parts.size < 4) {
                        s.parts.add(JSONArray())
                        s.bytes = 0
                    }
                    event.put("part",s.parts.size).put("offset",s.nodes.length())
                    if (s.nodes.length()+array.length() <= 5000 && s.bytes+size <= 3000000) {
                        for (i in 0 until array.length()) s.nodes.put(array.get(i))
                        s.bytes += size
                        event.put("count",array.length())
                    } else event.put("count",0)
                    s.previous = encoded
                    s.events.put(event)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { s.dirty = true }
            }
        }
        return true
    }

    fun observe(event: AccessibilityEvent) {
        val s = active ?: return
        if (locked() || s.events.length() >= 1000) { stop(); return }
        val pkg = event.packageName?.toString() ?: return
        if (!allowed(pkg) || event.isPassword) return
        val ms = s.elapsed()
        val kind = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> { s.dirty = true; return }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "window"
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "click"
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "longClick"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (ms - s.lastScroll < 350) return
                s.lastScroll = ms
                "scroll"
            }
            else -> return
        }
        s.dirty = true
        val item = JSONObject().put("ms",ms).put("kind",kind).put("pkg",pkg)
            .put("class",event.className?.toString()?.take(200))
        runCatching {
            val node = event.source ?: return@runCatching
            if (!node.isPassword) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                item.put("id",node.viewIdResourceName?.take(256)).put("bounds",bounds.flattenToString())
            }
        }
        s.events.put(item)
        s.button.text = "● Stop " + s.events.length()
    }

    fun stop() {
        val s = active ?: return
        active = null
        s.worker?.cancel()
        runCatching { wm.removeViewImmediate(s.button) }
        runCatching { service.serviceInfo = service.serviceInfo!!.apply { eventTypes = s.originalMask } }
        val context = service.applicationContext
        val duration = s.elapsed()
        appScope.launch(Dispatchers.Main) {
            val result = if (s.events.length() == 0) "No actions recorded." else try {
                withContext(Dispatchers.IO) {
                    val ordered = JSONArray()
                    (0 until s.events.length()).map { s.events.getJSONObject(it) }
                        .sortedBy { it.getLong("ms") }.forEach { ordered.put(it) }
                    val session = UUID.randomUUID().toString()
                    s.parts.forEachIndexed { index, nodes ->
                    val data = JSONObject().put("format","AutoAndroid.PrivateSnapshot/1")
                        .put("appId","Recording "+session.take(6)+" "+(index+1)+"/"+s.parts.size)
                        .put("recordingId",session).put("part",index+1).put("parts",s.parts.size).put("capturedAt",s.date).put("durationMs",duration)
                        .put("events",ordered).put("nodes",nodes)
                    val record = File(PrivateSnapshotStorage.dir(context),UUID.randomUUID().toString()+".json")
                    val tmp = File(record.parentFile,record.name+".tmp")
                    try { tmp.writeText(data.toString()); check(tmp.renameTo(record)) }
                    finally { tmp.delete() }
                    }
                }
                "Recording saved. Review in Private Snapshots."
            } catch (_: Exception) { "Could not save recording." }
            PrivateSnapshotStorage.setCaptureStatus(context,result)
            Toast.makeText(context,result,Toast.LENGTH_LONG).show()
        }
    }
}

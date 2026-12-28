package li.gkd.app.privatesnapshot

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.core.net.toUri
import li.gkd.app.MainActivity
import li.gkd.app.resources.*
import android.os.PersistableBundle
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
import android.view.View
import android.view.Gravity
import android.os.Bundle
import android.util.Base64
import android.widget.*
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class PrivateSnapshotActivity : Activity() {
    private val scope=MainScope()
    private lateinit var panel: LinearLayout
    private lateinit var pairingPanel: LinearLayout
    private lateinit var pairingSummary: TextView
    private lateinit var queueTitle: TextView
    private lateinit var detailPanel: LinearLayout
    private lateinit var uploadButton: Button
    private lateinit var uploadProgress: ProgressBar
    private var uploading = false
    private lateinit var previewPanel: LinearLayout
    private var paired = false
    private var pairingChecked = false
    private var checkingPairing = false
    private lateinit var captureStatus: TextView
    private var queueObserver: Job? = null
    private var pairingExpanded = false
    private val pairingPrefs get() = getSharedPreferences("private_snapshot_ui", MODE_PRIVATE)
    private val dark get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val surface get() = if (dark) Color.rgb(35,39,46) else Color.WHITE
    private val textForeground get() = if (dark) Color.rgb(238,241,246) else Color.rgb(27,36,47)
    private val muted get() = if (dark) Color.rgb(170,181,196) else Color.rgb(86,101,118)
    private val accent get() = if (dark) Color.rgb(148,187,255) else Color.rgb(30,91,181)
    private fun dp(n:Int) = (n*resources.displayMetrics.density+0.5f).toInt()
    private fun rounded(color:Int, radius:Int=12) = GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
    private fun label(value:String, size:Float=14f, color:Int=textForeground, bold:Boolean=false) = TextView(this).apply { text=value; textSize=size; setTextColor(color); if(bold)setTypeface(null,Typeface.BOLD); setPadding(0,dp(3),0,dp(3)) }
    private fun section(): LinearLayout = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(10),dp(14),dp(10)); background=rounded(surface); panel.addView(this, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) }) }
    private fun action(parent:LinearLayout, title:String, primary:Boolean=false, invoke:()->Unit): Button = Button(this).apply { text=title; isAllCaps=false; minHeight=dp(44); minimumHeight=dp(44); setTextColor(if(primary) (if(dark) Color.rgb(19,35,58) else Color.WHITE) else accent); background=rounded(if(primary) accent else if(dark) Color.rgb(46,53,64) else Color.rgb(232,239,250),8); setPadding(dp(10),dp(6),dp(10),dp(6)); setOnClickListener { if(!busy)invoke() }; parent.addView(this,LinearLayout.LayoutParams(-1,dp(44)).apply { topMargin=dp(6) }) }

    private lateinit var status: TextView
    private lateinit var pairingCodeView: TextView
    private lateinit var copyPairingButton: Button
    private var pairingCode: String? = null
    private var pairingExpiry = 0L
    private lateinit var selection: Spinner
    private lateinit var preview: TextView
    private lateinit var image: ImageView
    private lateinit var includeImage: CheckBox
    private lateinit var includeText: CheckBox
    private lateinit var redact: EditText
    private lateinit var transport: PrivateSnapshotTransport
    private var records=emptyList<File>()
    private var current: File?=null
    private var data: JSONObject?=null
    private var busy=false
    private var previewPage=0
    private val pageSize=100
    private val uploads get()=getSharedPreferences("private_snapshot_uploads",MODE_PRIVATE)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        transport=PrivateSnapshotTransport(this)
        paired = pairingPrefs.getBoolean("paired",false)
        panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(12),dp(12),dp(12),dp(16)); setBackgroundColor(if(dark) Color.rgb(20,23,28) else Color.rgb(242,245,249)) }
        val scroll=ScrollView(this).apply { addView(panel); isFillViewport=true }
        setContentView(scroll)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("Private Snapshots", 25f, textForeground, true), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Button(this).apply {
            text = Res.string.private_snapshots_home.getSync()
            isAllCaps = false
            minimumHeight = dp(48)
            setTextColor(accent)
            setOnClickListener {
                if (uploading) {
                    Toast.makeText(this@PrivateSnapshotActivity, Res.string.private_snapshots_home_uploading.getSync(), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                startActivity(Intent(Intent.ACTION_VIEW, "gkd://page?tab=0".toUri(), this@PrivateSnapshotActivity, MainActivity::class.java))
                finish()
            }
        }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(header)
        panel.addView(label("AutoAndroid  •  Private Cloudflare storage",12f,muted))
        status=label(pairingPrefs.getString("lastUploadStatus","").orEmpty(),13f,muted).apply { setTextIsSelectable(true) }
        panel.addView(status,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        captureStatus=label("",12f,muted)
        panel.addView(captureStatus,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        uploadProgress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { visibility=View.GONE }
        panel.addView(uploadProgress,LinearLayout.LayoutParams(-1,dp(8)).apply { bottomMargin=dp(8) })
        val recording=section()
        recording.addView(label("Records actions and visible UI text across apps locally. Tap Stop to finish, hold it to switch sides. Stops on lock or after 10 minutes. Review before uploading.",12f,muted))
        action(recording,"Record actions / Stop") {
            val recorder=li.gkd.app.service.A11yService.instance?.operationRecorder
            if(recorder==null) status.text="Enable AutoAndroid accessibility first."
            else if(recorder.running) recorder.stop()
            else if(recorder.start()) finish()
            else status.text="Unable to start recording."
        }
        val notificationRules = section()
        action(notificationRules, "Notification rules") {
            startActivity(Intent(this, li.gkd.app.notificationrules.NotificationRulesActivity::class.java))
        }
        val deviceCard=section()
        pairingSummary=label("",14f,accent,true)
        deviceCard.addView(pairingSummary)
        pairingSummary.setOnClickListener { pairingExpanded=!pairingExpanded; refreshPairing() }
        pairingPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        deviceCard.addView(pairingPanel)
        action(pairingPanel,"Pair this device",true) {
            task({ transport.request("pair").getString("pairingCode") }) { code ->
                pairingCode=code; pairingExpiry=System.currentTimeMillis()+3600000L
                pairingExpanded=true; refreshPairing()
                status.text="Copy the pairing code and send it to your account operator."
            }
        }
        pairingCodeView=label("",18f,textForeground,true).apply { setTextIsSelectable(true) }
        pairingPanel.addView(pairingCodeView)
        copyPairingButton=action(pairingPanel,"Copy pairing code") { copyPairingCode() }
        action(pairingPanel,"Check pairing") { checkPairing(true) }
        pairingCode=savedInstanceState?.getString("pairingCode")
        pairingExpiry=savedInstanceState?.getLong("pairingExpiry") ?: 0L
        refreshPairing()
        val queue=section()
        queueTitle=label("Pending snapshots",18f,textForeground,true)
        queue.addView(queueTitle)
        selection=Spinner(this); queue.addView(selection)
        detailPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }; queue.addView(detailPanel)
        uploadButton=action(detailPanel,"Upload all snapshots",true) { uploadAll() }
        includeText=CheckBox(this).apply { text="Include node text in all uploads"; setTextColor(textForeground); isChecked=true }; detailPanel.addView(includeText)
        includeImage=CheckBox(this).apply { text="Include available screenshots in all uploads"; setTextColor(textForeground); isChecked=false }; detailPanel.addView(includeImage)
        redact=EditText(this).apply { hint="Redact text in all uploads (optional)"; setTextColor(textForeground); setHintTextColor(muted); textSize=14f; maxLines=3 }; detailPanel.addView(redact)
        action(detailPanel,"Delete local snapshot") {
            val f=current ?: return@action
            AlertDialog.Builder(this).setMessage("Delete this pending snapshot?").setNegativeButton("Cancel",null).setPositiveButton("Delete"){_,_->
                PrivateSnapshotStorage.delete(f); reload()
            }.show()
        }
        val previewToggle=label("Show node preview  ›",14f,accent,true); detailPanel.addView(previewToggle)
        previewPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }; detailPanel.addView(previewPanel)
        previewToggle.setOnClickListener {
            val open=previewPanel.visibility!=View.VISIBLE
            previewPanel.visibility=if(open)View.VISIBLE else View.GONE
            previewToggle.text=if(open)"Hide node preview  ⌄" else "Show node preview  ›"
        }
        image=ImageView(this).apply { adjustViewBounds=true; maxHeight=dp(400) }; previewPanel.addView(image)
        val pages=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        pages.addView(Button(this).apply { text="Previous";isAllCaps=false;setOnClickListener{if(previewPage>0){previewPage--;renderPreview()}} },LinearLayout.LayoutParams(0,-2,1f))
        pages.addView(Button(this).apply { text="Next";isAllCaps=false;setOnClickListener{if((previewPage+1)*pageSize<(data?.optJSONArray("nodes")?.length()?:0)){previewPage++;renderPreview()}} },LinearLayout.LayoutParams(0,-2,1f))
        previewPanel.addView(pages)
        preview=label("",12f,textForeground).apply { setTextIsSelectable(true) }; previewPanel.addView(preview)
        val history=section()
        history.addView(label("Uploaded snapshots",16f,textForeground,true))
        history.addView(label("Local files are removed after confirmed upload. Cloud copies expire after 24 hours.",12f,muted))
        action(history,"Upload history / delete cloud copy") { showHistory() }
        action(history,"Refresh") { reload(); checkPairing(false) }
        selection.onItemSelectedListener=object: android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) { show(null) }
            override fun onItemSelected(parent: AdapterView<*>?,view: android.view.View?,position:Int,id:Long) { show(records.getOrNull(position)) }
        }
        reload()
    }
    override fun onResume(){
        super.onResume()
        if(!busy){ reload(); checkPairing(false) }
        queueObserver?.cancel()
        queueObserver=scope.launch {
            while(isActive){
                captureStatus.text=PrivateSnapshotStorage.captureStatus(this@PrivateSnapshotActivity)
                if(!busy && PrivateSnapshotStorage.records(this@PrivateSnapshotActivity).map { it.name } != records.map { it.name }) reload()
                delay(500)
            }
        }
    }
    override fun onPause(){ queueObserver?.cancel(); queueObserver=null; super.onPause() }
    private fun refreshPairing(){
        pairingSummary.text=when { checkingPairing -> "Checking device pairing…"; paired && pairingChecked -> "● Device paired  ·  Manage ›"; paired -> "○ Pairing not verified  ·  Retry ›"; else -> "○ Device not paired  ·  Set up ›" }
        pairingPanel.visibility=if(!paired||!pairingChecked||pairingExpanded) View.VISIBLE else View.GONE
        refreshPairingCode()
        if(::uploadButton.isInitialized) {
            uploadButton.isEnabled=paired && pairingChecked && records.isNotEmpty() && !busy
            uploadButton.text=if(uploading) "Uploading…" else "Upload all snapshots ("+records.size+")"
        }
    }
    private fun checkPairing(showMessage:Boolean){
        if(busy)return
        busy=true
        checkingPairing=true
        refreshPairing()
        scope.launch {
            try {
                val authorized=withContext(Dispatchers.IO){transport.request("status").optBoolean("authorized")}
                paired=authorized; pairingChecked=true
                pairingPrefs.edit().putBoolean("paired",authorized).apply()
                if(authorized){pairingExpanded=false;pairingCode=null;pairingExpiry=0}
                if(authorized && (status.text.toString().startsWith("Copy the pairing code") || status.text.toString().startsWith("Could not verify pairing"))) status.text=pairingPrefs.getString("lastUploadStatus","").orEmpty()
            } catch(e:CancellationException){throw e} catch(_:Exception){ pairingChecked=false; if(showMessage)status.text="Could not verify pairing. Check network and retry." }
            finally{checkingPairing=false;busy=false;refreshPairing()}
        }
    }
    private fun showHistory(){
        val entries=uploads.all.entries.mapNotNull { (key,value) -> (value as? String)?.let { key to it } }.sortedByDescending { it.first }
        if(entries.isEmpty()){status.text="No upload receipts.";return}
        AlertDialog.Builder(this).setTitle("Upload receipts").setItems(entries.map { it.second }.toTypedArray()){_,i ->
            val (key,id)=entries[i]
            AlertDialog.Builder(this).setTitle("Cloud snapshot").setMessage(id+"\nCloud copies expire after 24 hours.").setNeutralButton("Copy ID"){_,_->getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Snapshot ID",id))}.setNegativeButton("Close",null).setPositiveButton("Delete"){_,_->
                task({check(transport.request("delete",JSONObject().put("snapshotId",id)).optBoolean("ok"));uploads.edit().remove(key).apply();"Cloud copy deleted."}){ message -> status.text=message }
            }.show()
        }.setNegativeButton("Close",null).show()
    }
    private fun reload(){
        PrivateSnapshotStorage.prune(this)
        // Receipts from previous versions mean the server acknowledged the upload.
        PrivateSnapshotStorage.records(this).filter { uploads.getString(it.name,null)!=null }.forEach { PrivateSnapshotStorage.delete(it) }
        records=PrivateSnapshotStorage.records(this)
        queueTitle.text="Pending snapshots  ·  "+records.size
        selection.visibility=if(records.isEmpty())View.GONE else View.VISIBLE
        detailPanel.visibility=if(records.isEmpty())View.GONE else View.VISIBLE
        if(records.isEmpty())queueTitle.text="No pending snapshots"
        selection.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,records.map{f->
            val pkg=runCatching{JSONObject(f.readText()).optString("appId")}.getOrDefault("Unknown")
            pkg+" — "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(f.lastModified()))
        })
        show(records.firstOrNull())
        refreshPairing()
    }
    private fun show(f:File?){
        current=f; data=f?.let{runCatching{JSONObject(it.readText())}.getOrNull()}
        image.setImageDrawable(null)
        val img=f?.let{PrivateSnapshotStorage.image(it)}
        includeImage.isEnabled=records.any { PrivateSnapshotStorage.image(it).isFile }
        if(img?.isFile==true) image.setImageBitmap(BitmapFactory.decodeFile(img.absolutePath))
        previewPage=0
        refreshPairing()
        renderPreview()
    }
    private fun renderPreview(){
        val f=current
        val d=data
        preview.text=if(d==null) "No snapshots. Add the Capture Private Snapshot tile and tap it while viewing an app." else {
            val nodes=d.optJSONArray("nodes")?:JSONArray()
            buildString {
                append(d.optString("appId")).append(" — ").append(nodes.length()).append(" nodes; page ").append(previewPage+1).append("/").append(maxOf(1,(nodes.length()+pageSize-1)/pageSize)).append("\n")
                d.optJSONArray("events")?.let { events ->
                    for(j in 0 until events.length()){
                        val e=events.getJSONObject(j)
                        append(e.optLong("ms")).append(" ms ").append(e.optString("kind")).append(" ").append(e.optString("pkg")).append(" ").append(e.optString("id")).append(" ").append(e.optString("bounds"))
                        if(e.has("offset")) append(" part ").append(e.optInt("part")).append(" nodes @").append(e.optInt("offset")).append(" ").append(e.optInt("count")).append("/").append(e.optInt("total"))
                        append("\n")
                    }
                }
                val uploaded=f?.let{uploads.getString(it.name,null)}
                if(uploaded!=null)append("Remote snapshot: ").append(uploaded).append("\n")
                for(i in previewPage*pageSize until minOf(nodes.length(),(previewPage+1)*pageSize)){
                    val n=nodes.optJSONObject(i)?:continue; val a=n.optJSONObject("attr")?:continue
                    append(" ".repeat(a.optInt("depth").coerceIn(0,16))).append("#").append(n.optInt("id")).append(" ").append(a.optString("name")).append(" ").append(a.optString("vid")).append(" ").append(a.optString("text")).append(" ").append(a.optString("desc")).append("\n")
                }
                append("Use Previous/Next nodes to review the entire tree.")
            }
        }
    }
    private fun uploadAll(){
        if(busy)return
        if(!paired||!pairingChecked){status.text="Verify device pairing before uploading.";return}
        val batch=PrivateSnapshotStorage.records(this).filterNot { uploads.contains(it.name) }.sortedBy { it.lastModified() }
        if(batch.isEmpty()){reload();status.text="No pending snapshots.";return}
        val terms=redact.text.toString().lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
        val wantImage=includeImage.isChecked
        val wantText=includeText.isChecked
        if(wantImage&&(terms.isNotEmpty()||!wantText)){
            status.text="Screenshots may contain unredacted text. Uncheck screenshots first."
            return
        }
        busy=true
        uploading=true
        uploadProgress.max=batch.size
        uploadProgress.progress=0
        uploadProgress.visibility=View.VISIBLE
        refreshPairing()
        status.setTextColor(muted)
        status.text="Uploading 1 of "+batch.size+"…"
        scope.launch {
            var succeeded=0
            var failed=0
            try {
                for((index,file) in batch.withIndex()){
                    status.text="Uploading "+(index+1)+" of "+batch.size+"… ("+succeeded+" sent, "+failed+" failed)"
                    try {
                        withContext(Dispatchers.IO){
                            val copy=JSONObject(file.readText())
                            val nodes=copy.getJSONArray("nodes")
                            for(i in 0 until nodes.length()){
                                val a=nodes.getJSONObject(i).getJSONObject("attr")
                                for(field in listOf("text","desc")){
                                    if(!wantText)a.put(field,JSONObject.NULL)
                                    else if(!a.isNull(field)){
                                        var value=a.optString(field)
                                        for(term in terms)value=value.replace(term,"[redacted]")
                                        a.put(field,value)
                                    }
                                }
                            }
                            val img=PrivateSnapshotStorage.image(file)
                            if(wantImage&&img.isFile)copy.put("screenshotJpegBase64",Base64.encodeToString(img.readBytes(),Base64.NO_WRAP))
                            val result=transport.request("upload",copy)
                            check(result.optBoolean("ok"))
                            val id=result.getString("snapshotId")
                            check(id.matches(Regex("[a-f0-9-]{36}")))
                            check(uploads.edit().putString(file.name,id).commit())
                            PrivateSnapshotStorage.delete(file)
                        }
                        succeeded++
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){failed++}
                    uploadProgress.progress=index+1
                }
                val message=if(failed==0) "Upload complete: "+succeeded+" of "+batch.size+" snapshots sent." else "Upload finished: "+succeeded+" sent, "+failed+" failed. Failed snapshots remain on this device."
                reload()
                status.text=message
                pairingPrefs.edit().putString("lastUploadStatus",message+" · "+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date())).apply()
                status.setTextColor(if(failed==0) (if(dark) Color.rgb(140,220,170) else Color.rgb(26,112,62)) else (if(dark) Color.rgb(255,195,116) else Color.rgb(146,76,10)))
            } finally {
                busy=false
                uploading=false
                uploadProgress.visibility=View.GONE
                refreshPairing()
            }
        }
    }
    private fun refreshPairingCode() {
        val code = pairingCode?.takeIf { System.currentTimeMillis() < pairingExpiry }
        pairingCodeView.text = code ?: ""
        pairingCodeView.visibility = if (code == null) android.view.View.GONE else android.view.View.VISIBLE
        copyPairingButton.isEnabled = code != null
        copyPairingButton.visibility = if(code==null)View.GONE else View.VISIBLE
    }
    private fun copyPairingCode() {
        val code = pairingCode?.takeIf { System.currentTimeMillis() < pairingExpiry }
        if (code == null) {
            refreshPairingCode()
            status.text = "Pairing code expired. Pair this device again."
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("AutoAndroid pairing code", code)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
        Toast.makeText(this, "Pairing code copied", Toast.LENGTH_SHORT).show()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pairingCode", pairingCode)
        outState.putLong("pairingExpiry", pairingExpiry)
    }
    private fun task(block:()->String) = task(block) { status.text = it }
    private fun task(block:()->String, onSuccess:(String)->Unit){
        if(busy)return
        busy=true;status.setTextColor(muted);status.text="Working…";refreshPairing()
        scope.launch{
            try{onSuccess(withContext(Dispatchers.IO){block()})}
            catch(e:CancellationException){throw e}
            catch(_:Exception){status.text="Request failed. Check pairing or network; local snapshots are unchanged."}
            finally{busy=false;refreshPairing()}
        }
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}

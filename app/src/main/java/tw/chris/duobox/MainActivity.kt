// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.content.Intent
import android.content.pm.CrossProfileApps
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withResumed
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File

class MainActivity : ComponentActivity() {
    val box by viewModels<Box>()
    private var pickMode = 0
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { result ->
        val mode = pickMode
        pickMode = 0
        if (result.isNotEmpty()) {
            if (result.size > 500 || mode!=0 && result.size > 150) box.notice = "選取過多，跨空間最多 150 個檔案"
            else if(mode==3) box.addShared(Incoming(result.distinct()))
            else if(mode==2) box.prepareMove(result.distinct())
            else box.import(Incoming(result.distinct()),mode==1)
        }
    }
    fun pick(direct: Boolean = false, move: Boolean=false) {
        box.page=null
        if(direct && !connected("pick")) return
        pickMode = if(move) 2 else if(direct) 1 else 0
        attempt("無法開啟系統選檔器") { picker.launch(arrayOf("*/*")) }
    }
    fun pickHub() {
        if(!connected("hub")) return
        pickMode=3
        attempt("無法開啟系統選檔器") { picker.launch(arrayOf("*/*")) }
    }
    fun showHub() {
        box.clearSelection()
        box.page=null
        box.spaces=spaces()
        box.folder=true
    }
    fun openShared(item:SharedItem) {
        val uri=android.net.Uri.Builder().scheme("content").authority("$packageName.hub")
            .appendPath(if(item.remote) "peer" else "here").appendPath(item.id)
            .appendPath(item.size.toString()).appendPath(item.name).build()
        val view=Intent(Intent.ACTION_VIEW).setDataAndType(uri,File(item.name).mime())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        attempt("無法開啟此檔案") { startActivity(Intent.createChooser(view,"開啟檔案")) }
    }
    fun attempt(failure: String, action: () -> Unit) {
        try { action() }
        catch (e: IllegalArgumentException) { box.notice = e.message?.takeIf { it.any { c -> c.code > 0x4e00 } } ?: failure }
        catch (_: Exception) { box.notice = failure }
    }
    fun connected(retry: String): Boolean {
        box.spaces=spaces()
        if (box.spaces.ready) return true
        box.problem=""
        box.retryAction=retry
        box.page=DialogPage.CONNECT
        return false
    }
    fun moveFiles() {
        box.sheet=false
        if(connected("move")) box.moveLocal()
    }
    fun guide() {
        box.spaces=spaces()
        box.problem=""
        box.retryAction=null
        box.page=DialogPage.CONNECT
    }
    fun retry() {
        val what=box.retryAction
        box.retryAction=null
        box.page=null
        when(what) {
            "send" -> if(box.picked.isNotEmpty()) send(true)
            "move" -> if(box.picked.isNotEmpty()) moveFiles()
            "pick" -> box.page=DialogPage.PICK
            "hub" -> box.page=DialogPage.HUB_ON
            "put" -> box.page=DialogPage.HUB_PUT
        }
    }
    fun hasShelter() = packageManager.getLaunchIntentForPackage("net.typeblog.shelter") != null
    fun shelter() {
        val intent=packageManager.getLaunchIntentForPackage("net.typeblog.shelter")
        if(intent==null) { box.problem="找不到可開啟的 Shelter。請在個人空間確認安裝與啟用狀態。"; return }
        attempt("請在個人空間開啟 Shelter") { startActivity(intent) }
    }
    fun send(direct: Boolean, files: List<File> = box.picked.map { it.file }) {
        box.sheet = false
        box.page = null
        if (direct && !connected("send")) {
            box.selected=files.toSet()
            return
        }
        try {
            sendItems(files,direct)
            box.clearSelection()
        } catch(e: IllegalArgumentException) { box.notice=e.message }
        catch (_: Exception) { box.permission("無法啟動分享。請檢查工作設定檔、天台版本與跨空間授權。") }
    }
    fun connect() {
        val cp = getSystemService(CrossProfileApps::class.java) ?: return
        attempt("此裝置未開放跨空間連接，請先在 Shelter 允許互動") {
            val intent = if (cp.canRequestInteractAcrossProfiles()) cp.createRequestInteractAcrossProfilesIntent()
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
            startActivity(intent)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pickMode = savedInstanceState?.getInt("pickMode") ?: 0
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) box.request(intent)
        setIntent(Intent(Intent.ACTION_MAIN))
        setContent { DuoScreen(this,box) }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pickMode",pickMode)
        super.onSaveInstanceState(outState)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        box.request(intent)
        setIntent(Intent(Intent.ACTION_MAIN))
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) box.spaces = spaces()
    }
    override fun onResume() {
        super.onResume()
        box.spaces = spaces()
    }
}

@Composable
private fun DuoScreen(activity: MainActivity, box: Box) {
    val dark = isSystemInDarkTheme()
    val palette = if (dark) darkColorScheme(
        primary=Color(0xffbec1ff),onPrimary=Color(0xff1e2478),primaryContainer=Color(0xff333976),onPrimaryContainer=Color(0xffe6e8ff),
        background=Color(0xff10121c),surface=Color(0xff191c28),surfaceVariant=Color(0xff282c3c),
        onSurface=Color(0xfff1f2ff),onSurfaceVariant=Color(0xffb8bfd4),secondary=Color(0xff82e7cf)
    ) else lightColorScheme(
        primary=Color(0xff454bc3),onPrimary=Color.White,primaryContainer=Color(0xffe7e9ff),onPrimaryContainer=Color(0xff30379c),
        background=Color(0xfff5f6fc),surface=Color.White,surfaceVariant=Color(0xffe9ecf6),
        onSurface=Color(0xff191d35),onSurfaceVariant=Color(0xff595f78),secondary=Color(0xff006b5d)
    )
    val messages = remember { SnackbarHostState() }
    LaunchedEffect(box.notice) {
        val text = box.notice ?: return@LaunchedEffect
        messages.currentSnackbarData?.dismiss()
        messages.showSnackbar(text,duration=SnackbarDuration.Short)
        box.notice=null
    }
    LaunchedEffect(box.pendingDelivery,activity) {
        val pending=box.pendingDelivery ?: return@LaunchedEffect
        activity.lifecycle.withResumed {
            if (box.pendingDelivery===pending && pending.sent.isActive && box.busy?.canCancel==true) {
                try {
                    activity.sendItems(pending.files,true,pending.move)
                    pending.sent.complete(Unit)
                } catch (_: Exception) {
                    pending.sent.completeExceptionally(SecurityException("無法連接目標空間"))
                }
            }
        }
    }
    LaunchedEffect(box.autoSend,box.busy) {
        if (box.autoSend && box.busy==null) {
            box.autoSend=false
            activity.send(true,box.lastReceived)
        }
    }
    DisposableEffect(box.busy!=null) {
        val view=activity.window.decorView
        view.keepScreenOn=box.busy!=null
        onDispose { view.keepScreenOn=false }
    }
    BackHandler(box.folder || box.selecting || box.searching || box.filter!=Kind.ALL || box.location!=box.root) {
        when {
            box.sharedSelection.isNotEmpty() -> box.clearSelection()
            box.folder -> { box.folder=false;box.refresh() }
            box.selecting -> box.clearSelection()
            box.searching || box.filter!=Kind.ALL -> box.resetFilter()
            else -> box.location.parentFile?.let(box::navigate)
        }
    }
    MaterialTheme(colorScheme = palette) {
        Surface(Modifier.fillMaxSize(),color=palette.background) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),contentAlignment=Alignment.TopCenter) {
                val wide=maxWidth>=680.dp
                val compact=maxHeight<460.dp
                if(box.folder) FolderScreen(activity,box) else Row(Modifier.widthIn(max=1100.dp).fillMaxSize().padding(horizontal=if(wide) 22.dp else 16.dp),
                    horizontalArrangement=Arrangement.spacedBy(22.dp)) {
                    if (wide) {
                        Column(Modifier.width(265.dp).verticalScroll(rememberScrollState())) {
                            Brand(box)
                            LinkCard(activity,box)
                            Spacer(Modifier.height(24.dp))
                            AddActions(activity,box)
                            Spacer(Modifier.height(14.dp))
                            if (box.selecting) SelectedBar(activity,box,true)
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (!wide && !compact && !box.searching && !box.selecting) {
                            Brand(box)
                            LinkCard(activity,box)
                        }
                        Header(activity,box,compact && !wide)
                        if (!compact || wide) FileFilters(box)
                        FileList(activity,box,Modifier.weight(1f).padding(bottom=if(wide || box.searching) 12.dp else 0.dp))
                        if (!wide && !box.searching) {
                            if (box.selecting) SelectedBar(activity,box,false) else AddActions(activity,box)
                        }
                    }
                }
                SnackbarHost(messages,Modifier.align(Alignment.BottomCenter).padding(bottom=if(wide) 4.dp else 76.dp))
            }
        }
        Dialogs(activity,box)
    }
}

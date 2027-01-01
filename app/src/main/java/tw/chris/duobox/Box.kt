// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.*

enum class Order(val label: String) { NEW("最新優先"), NAME("依檔名"), SIZE("大檔優先") }
enum class DialogPage { CONNECT, DELETE, NEW, RENAME, ZIP, MEDIA, COPY, MOVE, INFO, PICK, TRANSFER, PERMISSION, HUB_ON, HUB_OFF, HUB_PUT, EXPORT, RECLAIM, UPDATE }

class Box(app: Application) : AndroidViewModel(app) {
    val root = File(app.filesDir,"box").apply { mkdirs() }
    private val temp = File(app.filesDir,"staging")
    var location by mutableStateOf(root)
        private set
    var entries by mutableStateOf(listOf<Item>())
        private set
    var loaded by mutableStateOf(false)
    var spaces by mutableStateOf(app.spaces())
    var order by mutableStateOf(Order.NEW)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var filter by mutableStateOf(Kind.ALL)
    var selected by mutableStateOf(setOf<File>())
    var selecting by mutableStateOf(false)
    var sheet by mutableStateOf(false)
    internal val updates = Updates(app, viewModelScope)
    private var activePage by mutableStateOf<DialogPage?>(null)
    var page: DialogPage?
        get() = activePage
        set(value) {
            if (activePage == DialogPage.UPDATE && value != activePage) updates.close()
            activePage = value
        }
    fun checkUpdates() {
        page = DialogPage.UPDATE
        updates.check()
    }
    var busy by mutableStateOf<Status?>(null)
    var notice by mutableStateOf<String?>(null)
    var incoming by mutableStateOf<Incoming?>(null)
    var focus by mutableStateOf<File?>(null)
    var autoSend by mutableStateOf(false)
    var plan by mutableStateOf<MoveRequest?>(null)
    var result by mutableStateOf<MoveResult?>(null)
    var problem by mutableStateOf("")
    var retryAction by mutableStateOf<String?>(null)
    var pendingDelivery by mutableStateOf<Delivery?>(null)
    var folder by mutableStateOf(false)
    var hub by mutableStateOf(HubState(active=app.sharing()))
    var sharedSelection by mutableStateOf(setOf<String>())
    val sharedPicked get()=hub.items.filter { it.key in sharedSelection }
    private var exportProgress:Int?=null
    private var reader: Job? = null
    private var task: Job? = null
    private val cleanup = viewModelScope.launch(Dispatchers.IO) {
        temp.deleteRecursively()
        File(app.cacheDir, "updates").listFiles()?.forEach { file ->
            if (file.lastModified() < System.currentTimeMillis() - 24 * 60 * 60_000L) file.delete()
        }
    }

    val results by derivedStateOf {
        val sort = when(order) {
            Order.NAME -> compareBy<Item> { it.name.lowercase() }
            Order.NEW -> compareByDescending { it.modified }
            Order.SIZE -> compareByDescending { it.size }
        }
        entries.filter { (filter==Kind.ALL || it.kind==filter) && it.name.contains(query, true) }
            .sortedWith(compareByDescending<Item>{it.dir}.then(sort))
    }
    val picked get() = entries.filter { it.file in selected }
    val shortPath get() = if (location==root) "我的檔案" else location.name

    init { refresh() }
    fun refresh() {
        reader?.cancel()
        val dir = location
        reader = viewModelScope.launch {
            val next = withContext(Dispatchers.IO) { dir.listFiles().orEmpty().map { Item(it) } }
            entries = next
            selected = selected.intersect(next.map { it.file }.toSet())
            loaded = true
        }
    }

    fun clearSelection() {
        sharedSelection=emptySet()
        selected = emptySet()
        selecting = false
        sheet = false
    }
    fun resetFilter() {
        query = ""
        searching = false
        filter = Kind.ALL
    }
    fun navigate(dir: File) {
        if (busy!=null || !dir.isDirectory || !dir.toPath().startsWith(root.toPath())) return
        clearSelection()
        resetFilter()
        page = null
        focus = null
        loaded = false
        entries = listOf()
        location = dir
        refresh()
    }
    fun toggle(file: File) {
        selected = if (file in selected) selected-file else selected+file
        selecting = selected.isNotEmpty()
    }
    fun request(intent: Intent) {
        try {
            val request = intent.incoming(getApplication()) ?: return
            if (request.move!=null && (busy!=null || incoming!=null)) {
                request.move.decline()
                notice="請先完成目前的操作，再重新傳送"
                return
            }
            if (incoming != null) { notice = "請先處理上一筆分享，再重新傳送"; return }
            if (busy==null) { result=null; page = null; plan=null; retryAction=null; clearSelection() }
            incoming = request
        } catch (e: Exception) {
            permission("沒有取得有效的檔案讀取授權，或兩邊版本不同。請重新選檔，並確認兩邊的天台都已更新。")
        }
    }
    fun permission(text: String) {
        problem=text
        page=DialogPage.PERMISSION
    }
    fun reject() {
        incoming?.move?.let {
            it.decline()
            notice="已取消接收，來源原檔保留"
        }
        incoming=null
    }
    fun prepareMove(uris: List<Uri>) {
        if (busy!=null) return
        busy=Status("正在檢查刪除權限",canCancel=false)
        task=viewModelScope.launch {
            try {
                plan=withContext(Dispatchers.IO) { getApplication<Application>().inspectSelection(uris) }
                page=DialogPage.TRANSFER
            } finally { busy=null }
        }
    }
    fun moveLocal() {
        val files=picked.map { it.file }
        if(files.isEmpty()) { notice="請重新選取檔案";return }
        if(files.size>150) { notice="一次最多轉移 150 個檔案";return }
        plan=MoveRequest(files,emptyList(),files.map { it.name })
        page=DialogPage.TRANSFER
    }
    fun moveAcross() {
        val selection=plan ?: return
        plan=null
        runJob("準備轉移") {
            val status=sendMove(root,selection) { files,envelope ->
                val pending=Delivery(files,envelope)
                pendingDelivery=pending
                try {
                    withTimeout(60_000L) { pending.sent.await() }
                } finally { pendingDelivery=null }
            }
            if(status.help) result=status
            status.detail
        }
    }
    fun accept(request: Incoming) {
        folder=false
        if(request.move==null) { import(request); return }
        incoming=null
        val dest=location
        runJob("接收並核對") {
            result=acceptMove(request,dest) { focus=it }
            "已取得轉移結果"
        }
    }

    fun cancel() {
        if (busy?.canCancel == true) {
            busy = Status("正在取消", canCancel = false)
            task?.cancel()
        }
    }

    private fun runJob(title: String, cancellable: Boolean = true, action: suspend Transfer.() -> String) {
        if (busy != null) return
        busy = Status(title,canCancel = cancellable)
        page = null
        sheet = false
        notice = null
        focus = null
        task = viewModelScope.launch {
            try {
                cleanup.join()
                val completed = withContext(Dispatchers.IO) {
                    val current = currentCoroutineContext().job
                    val ops = Transfer(getApplication(),temp) { if (current.isActive) busy=it }
                    check(temp.deleteRecursively() && temp.mkdirs()) { "無法建立暫存資料夾" }
                    try { ops.action() } finally { temp.deleteRecursively() }
                }
                if(result==null) notice=completed
                clearSelection()
                resetFilter()
            } catch (e: CancellationException) {
                notice = exportProgress?.let { "匯出已停止，已完成 $it 個，請檢查下載資料夾" } ?: "已取消，原檔保留"
            } catch (_: SecurityException) {
                permission("未取得檔案授權，或來源已取消授權。請解鎖所在空間並重新選檔。")
            } catch (e: IllegalArgumentException) { notice=e.message ?: "無效的操作" }
            catch (e: IllegalStateException) { notice=e.message ?: "操作失敗" }
            catch (_: FileNotFoundException) { permission("來源已移動、分享已失效或檔案無法讀取。請從原始位置重新選取。") }
            catch (_: Exception) { notice="處理失敗，請檢查檔案格式、權限及可用空間" }
            finally { exportProgress=null; busy=null; refresh() }
        }
    }

    fun import(request: Incoming, send: Boolean = false) {
        require(request.move==null)
        incoming = null
        val dest = location
        runJob("接收檔案") {
            val staged=receive(request)
            currentCoroutineContext().ensureActive()
            val saved = publish(dest,ordered=staged)
            focus = saved.firstOrNull()
            if (send) { lastReceived = saved; autoSend=true }
            "已接收 ${saved.size} 項至「$shortPath」"
        }
    }
    var lastReceived: List<File> = emptyList()
        private set
    fun simple(page: DialogPage, raw: String) {
        val items = picked
        val dest = location
        runJob(when(page){DialogPage.ZIP -> "建立 ZIP"; DialogPage.RENAME -> "重新命名"; else -> "建立資料夾"}, page == DialogPage.ZIP) {
            val name=checkedName(raw)
            val file=File(dest,name)
            when(page) {
                DialogPage.NEW -> {
                    check(file.mkdirs()) { "無法建立，請確認名稱是否重複" }
                    focus=file
                    "已新增資料夾"
                }
                DialogPage.RENAME -> {
                    check(!file.exists() && items.single().file.renameTo(file)) { "無法更名，請確認名稱是否重複" }
                    focus=file
                    "已重新命名"
                }
                else -> {
                    val zip=File(stage, if(name.endsWith(".zip",true)) name else "$name.zip")
                    native(0,items.map{it.file},zip,"建立 ZIP")
                    currentCoroutineContext().ensureActive()
                    focus=publish(dest).single()
                    "已建立 ${focus?.name}  ·  ${bytes(focus?.length() ?: 0L)}"
                }
            }
        }
    }
    fun extract() {
        val zip=picked.single().file
        val dest=location
        runJob("解壓縮 ZIP") {
            val dir=File(stage,safeName(zip.nameWithoutExtension,"解壓縮"))
            native(2,listOf(zip),dir,"解壓縮 ZIP")
            currentCoroutineContext().ensureActive()
            focus=publish(dest).single()
            "已解壓縮到「${focus?.name}」"
        }
    }
    fun compress(compact: Boolean) {
        val items=picked
        val dest=location
        runJob("壓縮媒體") {
            val result=reduce(items,compact)
            currentCoroutineContext().ensureActive()
            focus=publish(dest).firstOrNull()
            result
        }
    }
    fun transfer(to: File, move: Boolean) {
        val files=picked.map { it.file }
        runJob(if(move) "移動檔案" else "複製檔案",!move) {
            check(to.isDirectory && to.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())) { "目的地不存在" }
            check(files.none { to.toPath().startsWith(it.toPath()) }) { "不能放進自己或子資料夾" }
            if (move) {
                check(to != location) { "已在此資料夾" }
                files.forEach { check(it.renameTo(unique(to,it.name,it.isDirectory))) { "部分檔案無法移動" } }
                "已移動 ${files.size} 項"
            } else {
                val copyDir=File(stage,"copy")
                native(1,files,copyDir,"複製檔案")
                currentCoroutineContext().ensureActive()
                val published=publish(to,copyDir)
                if (to==location) focus=published.firstOrNull()
                "已複製 ${files.size} 項"
            }
        }
    }
    fun setHub(on:Boolean,put:Boolean=false) {
        val files=if(put) picked.map { it.file } else emptyList()
        runJob(if(on) "啟用天台資料夾" else "停用天台資料夾",false) {
            if(on) {
                ctx.withHub { api ->
                    api.configure(true)
                    ctx.configureHub(true)
                }
                if(put) files.forEach { ctx.hubDisk.put(it) }
                folder=true
            } else {
                ctx.configureHub(false)
                if(ctx.spaces().ready) runCatching { ctx.withHub { it.configure(false) } }
            }
            hub=HubState(active=on,items=ctx.hubDisk.list())
            if(on) "已啟用，只有放入此資料夾的檔案會互通" else "已停用，檔案仍留在各自的來源空間"
        }
    }
    fun addShared(data:Incoming) {
        require(data.move==null)
        incoming=null
        runJob("加入天台資料夾") {
            val staged=receive(data)
            currentCoroutineContext().ensureActive()
            check(ctx.sharing() && ctx.withHub { it.enabled() }) { "連接已中斷，未加入檔案" }
            staged.forEach { ctx.hubDisk.put(it) }
            folder=true
            "已加入 ${staged.size} 個檔案，兩邊都能看到"
        }
    }
    fun reclaim() {
        val selected=sharedPicked
        runJob("移回我的檔案",false) {
            for(item in selected) check(!item.remote && ctx.hubDisk.take(item.id,root)) { "項目已移出，請重新整理" }
            "已收回 ${selected.size} 個檔案至「我的檔案」"
        }
    }
    fun download() {
        val files=if(folder) emptyList() else picked.map{it.file}
        val items=if(folder) sharedPicked else emptyList()
        exportProgress=0
        runJob("匯出到下載") {
            try { exportAll(files,items) { exportProgress=it } }
            catch (e:CancellationException) { throw e }
            catch (e:Exception) {
                val why=if(e is IllegalStateException) e.message else "請確認來源空間和下載權限。"
                result=MoveResult("匯出已停止","已完成 $exportProgress / ${files.size+items.size} 個。$why")
                "匯出已停止"
            }
        }
    }
    fun remove() {
        val files=picked.map{it.file}
        runJob("正在刪除",false) {
            val count=files.count { it.deleteRecursively() }
            if(count==files.size) "已刪除 $count 項" else "已刪除 $count 項，部分項目無法刪除"
        }
    }
}

data class Delivery(val files: List<File>, val move: MoveEnvelope, val sent: CompletableDeferred<Unit> = CompletableDeferred())

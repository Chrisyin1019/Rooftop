// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.app.Service
import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import kotlinx.coroutines.*
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

// One immutable object per directory. Never accept paths from a peer.
data class SharedItem(val id:String, val name:String, val size:Long, val time:Long, val remote:Boolean) {
    fun encode()="$id:$size:$time:$name"
    val key get() = "$remote:$id"
    companion object {
        fun decode(row:String):SharedItem {
            val fields=row.split(':',limit=4)
            return SharedItem(fields[0],fields[3],fields[1].toLong(),fields[2].toLong(),true)
        }
    }
}

class HubDisk(private val root:File) {
    private fun directory(id:String):File {
        require(id.length==36 && UUID.fromString(id).toString()==id)
        return File(root,id)
    }
    fun find(id:String):File = directory(id).listFiles()?.singleOrNull()?.takeIf {
        it.isFile && it.canonicalFile.parentFile==directory(id).canonicalFile
    } ?: throw FileNotFoundException("項目已移出")
    fun list():List<SharedItem> = root.listFiles().orEmpty().mapNotNull { dir ->
        runCatching {
            val f=find(dir.name)
            SharedItem(dir.name,f.name,f.length(),f.lastModified(),false)
        }.getOrNull()
    }.sortedBy { it.id }
    fun put(file:File) {
        require(file.isFile)
        val dir=directory(UUID.randomUUID().toString())
        check(dir.mkdirs()) { "無法建立天台資料夾" }
        val target=File(dir,file.name)
        if(!file.renameTo(target)) { dir.delete(); error("無法移入天台資料夾") }
    }
    fun take(id:String, dest:File?=null):Boolean = synchronized(lock) {
        val f=try { find(id) } catch (_:FileNotFoundException) { return@synchronized false }
        val ok=if(dest==null) f.delete() else f.renameTo(unique(dest,f.name))
        if(ok) f.parentFile?.delete()
        ok
    }
    companion object { private val lock=Any() }
}

val Context.hubDisk get()=HubDisk(File(filesDir,"hub"))
private val Context.options get()=getSharedPreferences("folder",Context.MODE_PRIVATE)
private fun Context.peerSerial(s:Spaces):Long =
    s.target?.let { getSystemService(UserManager::class.java)?.getSerialNumberForUser(it) } ?: -1
fun Context.sharing(s:Spaces=spaces()):Boolean {
    val saved=options.getLong("peer",-1)
    return saved>=0 && saved==peerSerial(s)
}
fun Context.configureHub(on:Boolean,s:Spaces=spaces()) {
    val serial=if(on) peerSerial(s) else -1L
    check(!on || s.ready && serial>=0) { "無法確認另一個空間，請重新連接" }
    check(options.edit().putLong("peer",serial).commit()) { "無法保存設定" }
}
private fun Context.localFd(id:String)=ParcelFileDescriptor.open(hubDisk.find(id),ParcelFileDescriptor.MODE_READ_ONLY)

class HubService:Service() {
    private fun <T> verified(needActive:Boolean=true, action:(Spaces)->T):T {
        val uid=Binder.getCallingUid()
        val token=Binder.clearCallingIdentity()
        try {
            val s=spaces()
            if(!s.ready || !isPeer(uid,android.os.Process.myUid(),UserHandle.getUserHandleForUid(uid)==s.target)
                || needActive && !sharing(s)) throw SecurityException("未開啟天台資料夾")
            return action(s)
        } finally { Binder.restoreCallingIdentity(token) }
    }
    private val api=object:IHub.Stub(){
        override fun enabled()=verified(false) { sharing(it) }
        override fun configure(active:Boolean)=verified(false) { configureHub(active,it) }
        override fun entries(after:String)=verified {
            hubDisk.list().asSequence().filter { it.id>after }.take(200).map { it.encode() }.toList().toTypedArray()
        }
        override fun read(id:String)=verified { localFd(id) }
        override fun consume(id:String)=verified { hubDisk.take(id) }
    }
    override fun onBind(intent:Intent)=api
}

suspend fun <T> Context.withHub(block:suspend (IHub)->T):T {
    val s=spaces()
    check(s.ready) { "請重新連接兩個空間" }
    val wait=CompletableDeferred<IHub>()
    val connection=object:ServiceConnection {
        override fun onServiceConnected(name:ComponentName,binder:IBinder) { wait.complete(IHub.Stub.asInterface(binder)) }
        override fun onServiceDisconnected(name:ComponentName) { wait.completeExceptionally(IllegalStateException("無法連接另一個空間")) }
        override fun onBindingDied(name:ComponentName) { wait.completeExceptionally(IllegalStateException("無法連接另一個空間")) }
        override fun onNullBinding(name:ComponentName) { wait.completeExceptionally(IllegalStateException("無法連接另一個空間")) }
    }
    val intent=Intent(this,HubService::class.java)
    val bound=bindServiceAsUser(intent,connection,Context.BIND_AUTO_CREATE,s.target!!)
    try {
        check(bound) { "請確認兩邊都已更新至天台 1.3.0 以上" }
        val other=withTimeoutOrNull(6000) { wait.await() } ?: error("連接逾時，請檢查工作空間")
        return block(other)
    } finally { runCatching { unbindService(connection) } }
}

data class HubState(val active:Boolean=false,val linked:Boolean=false,val items:List<SharedItem> = emptyList(),val warning:String="")
suspend fun Context.watchHub(publish:suspend (HubState)->Unit) {
    while(currentCoroutineContext().isActive) {
        val s=spaces()
        val active=sharing(s)
        if(!s.ready || !active) {
            publish(HubState(active,false,hubDisk.list()))
        } else try {
            withHub { api ->
                while(sharing() && api.enabled()) {
                    val other=mutableListOf<SharedItem>()
                    do {
                        val page=api.entries(other.lastOrNull()?.id.orEmpty())
                        other.addAll(page.map(SharedItem::decode))
                    } while(page.size==200)
                    publish(HubState(true,true,(hubDisk.list()+other).sortedByDescending { it.time }))
                    delay(1600)
                }
                publish(HubState(false,false,hubDisk.list()))
            }
        } catch (e:Exception) {
            currentCoroutineContext().ensureActive()
            publish(HubState(active,false,hubDisk.list(),"暫時無法連接，請確認兩邊版本與權限。"))
        }
        delay(1800)
    }
}

suspend fun Context.openHubFile(id:String,remote:Boolean):ParcelFileDescriptor {
    if(!remote) return localFd(id)
    check(sharing())
    return withHub { it.read(id) }
}

// A viewer receives a grant for a single read-only URI. No directory listing,
// filesystem path or write capability is exposed to the viewer.
class HubProvider:ContentProvider() {
    override fun onCreate()=true
    override fun getType(uri:Uri)=File(uri.lastPathSegment.orEmpty()).mime()
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,args:Array<out String>?,order:String?):MatrixCursor {
        val defaults=arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        val cols=projection?.filter { it in defaults }?.toTypedArray() ?: defaults
        return MatrixCursor(cols).apply {
            addRow(cols.map { if(it==OpenableColumns.SIZE) uri.pathSegments[2].toLong() else uri.lastPathSegment })
        }
    }
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
        val p=uri.pathSegments
        if(mode!="r" || p.size!=4 || Looper.myLooper()==Looper.getMainLooper()) throw FileNotFoundException()
        val token=Binder.clearCallingIdentity()
        try {
            return runBlocking(Dispatchers.IO) { context!!.openHubFile(p[1],p[0]=="peer") }
        } catch(_:Exception) { throw FileNotFoundException("檔案已移出或連接中斷") }
        finally { Binder.restoreCallingIdentity(token) }
    }
    override fun insert(uri:Uri,v:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun update(uri:Uri,v:ContentValues?,s:String?,args:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun delete(uri:Uri,s:String?,args:Array<out String>?):Int=throw UnsupportedOperationException()
}

// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.content.IntentCompat
import kotlinx.coroutines.*
import java.io.File

const val MOVE_PORT = "tw.chris.duobox.MOVE_PORT"
const val MOVE_DIGESTS = "tw.chris.duobox.MOVE_DIGESTS"
private const val ACCEPTED = 1
private const val REFUSED = 2
private const val SETTLED = 3
private const val UID_RANGE = 100_000

data class MoveRequest(
    val files: List<File>,
    val documents: List<Uri>,
    val names: List<String>,
    val snapshots: List<Stamp?> = emptyList(),
    val denied: Set<Int> = emptySet()
) {
    val blocked get() = denied.size
    val external get() = documents.isNotEmpty()
}
data class MoveResult(val title: String, val detail: String, val help: Boolean = false)

private fun Context.describe(uri: Uri): Pair<Stamp, Boolean> {
    require(uri.scheme == "content" && DocumentsContract.isDocumentUri(this,uri)) { "請使用系統選檔器選取檔案" }
    val projection=arrayOf(Document.COLUMN_DISPLAY_NAME,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED,Document.COLUMN_FLAGS, Document.COLUMN_DOCUMENT_ID)
    return contentResolver.query(uri,projection,null,null,null)?.use {
        check(it.moveToFirst()) { "檔案不存在" }
        val stamp=Stamp(safeName(it.getString(0).orEmpty()),if(it.isNull(1)) -1 else it.getLong(1),it.getLong(2),it.getString(4).orEmpty())
        val writable = checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        // Only locally picked writable documents can be deleted. Never remove
        // another profile's documents or rely on write access to a shared URI.
        val local = uri.userInfo == null || uri.userInfo == (android.os.Process.myUid()/UID_RANGE).toString()
        stamp to (local && writable && (it.getInt(3) and Document.FLAG_SUPPORTS_DELETE)!=0 && stamp.key.isNotBlank())
    } ?: error("讀取權限已失效")
}

fun Context.inspectSelection(uris: List<Uri>): MoveRequest {
    val rows = uris.map { uri -> runCatching { describe(uri) }.getOrNull() }
    return MoveRequest(emptyList(),uris,rows.mapIndexed { i,row ->
        row?.first?.name ?: safeName(uris[i].lastPathSegment.orEmpty(),"無法確認來源")
    },rows.map { it?.first },rows.indices.filter { rows[it]?.second!=true }.toSet())
}

private fun Context.externalOriginal(uri: Uri, selected: Stamp): Original {
    fun inspect(): Stamp? = describe(uri).takeIf { it.second && it.first==selected }?.first
    return Original(checkNotNull(inspect()) { "來源已變更或不允許刪除，請重新選檔" }, ::inspect,
        { checkNotNull(contentResolver.openInputStream(uri)) { "無法讀取來源" } },
        { DocumentsContract.deleteDocument(contentResolver,uri) })
}

// A fresh one-use Binder endpoint per transfer. Android supplies sendingUid
// for Messenger messages; neither Intent extras nor filenames identify a peer.
internal fun isPeer(uid: Int, mine: Int, target: Boolean) =
    uid >= 0 && uid != mine && uid % UID_RANGE == mine % UID_RANGE && target

private class Mailbox(target: UserHandle, vararg valid: Int) {
    private val result=CompletableDeferred<Message>()
    val port=Messenger(Handler(Looper.getMainLooper()) { msg ->
        val uid=msg.sendingUid
        if (msg.what in valid && isPeer(uid,android.os.Process.myUid(),
                UserHandle.getUserHandleForUid(uid)==target) && !result.isCompleted) {
            result.complete(Message.obtain(msg))
        }
        true
    })
    suspend fun await(ms: Long): Message? = try {
        withTimeoutOrNull(ms) { result.await() }
    } finally { result.cancel() }
}

private fun Messenger.post(code: Int, reply: Messenger? = null, count: Int = 0, explanation: String = ""): Boolean =
    runCatching {
        send(Message.obtain().also {
            it.what=code
            it.replyTo=reply
            it.arg1=count
            if(explanation.isNotEmpty()) it.data=Bundle().apply { putString("why",explanation) }
        })
    }.isSuccess

data class MoveEnvelope(val peer: UserHandle, val port: Messenger, val digests: ByteArray) {
    fun decline() { port.post(REFUSED) }
    fun addTo(intent: Intent) {
        intent.putExtra(MOVE_PORT,port)
        intent.putExtra(MOVE_DIGESTS,digests)
    }

    suspend fun acknowledge(count: Int): MoveResult {
        val result=Mailbox(peer,SETTLED)
        val status = if(port.post(ACCEPTED,result.port)) result.await(90_000) else null
        if(status==null) return MoveResult("檔案已儲存","已接收 $count 個檔案。尚未收到來源的刪除結果，請回到來源空間確認。")
        val clean=Cleanup(count,status.arg1.coerceIn(0,count),status.data.getString("why").orEmpty())
        return clean.result()
    }
}

fun Intent.moveEnvelope(ctx: Context, uris: List<Uri>): MoveEnvelope? {
    if(!hasExtra(MOVE_PORT) && !hasExtra(MOVE_DIGESTS)) return null
    val spaces=ctx.spaces()
    val port=IntentCompat.getParcelableExtra(this,MOVE_PORT,Messenger::class.java)
    val data=getByteArrayExtra(MOVE_DIGESTS)
    val valid=uris.size in 1..150 && uris.all { uri ->
        val id=uri.userInfo?.toIntOrNull()
        id!=null && id in 0..21473 && uri.authority=="$id@${ctx.packageName}.files" &&
            UserHandle.getUserHandleForUid(id*UID_RANGE)==spaces.target
    }
    check(spaces.ready && valid && port!=null && data!=null && data.size==uris.size*32) { "請重新連接兩個空間" }
    return MoveEnvelope(spaces.target!!,port,data)
}

private fun Cleanup.result() = MoveResult(if (deleted==total) "轉移完成" else "已接收，請確認來源",message,deleted!=total)

private suspend fun Transfer.proof(files: List<File>, title: String): List<ByteArray> =
    files.mapIndexed { i,file ->
        val length=file.length()
        fingerprint(file.inputStream()) { n -> update("$title ${i+1} / ${files.size}",file.name,n,length) }
    }

private fun Context.connected(target: UserHandle) = spaces().let { it.ready && it.target==target }

suspend fun Transfer.sendMove(root: File, plan: MoveRequest, deliver: suspend (List<File>, MoveEnvelope) -> Unit): MoveResult {
    check(plan.names.size in 1..150 && plan.blocked==0) { "請選取 1 至 150 個可刪除的檔案" }
    val space=ctx.spaces()
    check(space.ready) { "空間未連接，原檔保留" }
    val target=space.target!!
    val original = if(plan.external) plan.documents.mapIndexed { i,uri -> ctx.externalOriginal(uri,checkNotNull(plan.snapshots[i])) }
        else plan.files.map { localOriginal(root,it) }
    val files=if(plan.external) {
        // Temporary relay copies are never added to the source inbox.
        val temp=File(stage,"relay/${java.util.UUID.randomUUID()}")
        check(temp.mkdirs())
        receive(Incoming(plan.documents),temp)
    } else plan.files
    check(files.size==original.size && files.indices.all { i ->
        val size=original[i].stamp.size
        size<0 || files[i].length()==size
    }) { "來源大小變更，請重新選取。原檔已保留。" }
    val expected=proof(files,"核對來源")
    val receipt=Mailbox(target,ACCEPTED,REFUSED)
    val digests=ByteArray(expected.size*32)
    expected.forEachIndexed { i,digest -> digest.copyInto(digests,i*32) }
    val envelope=MoveEnvelope(target,receipt.port,digests)
    check(ctx.connected(target)) { "空間已中斷，原檔保留" }
    report(Status("等待${space.there}接收","接收端確認完整後才會刪除來源。取消後若已收到副本，該副本會保留。"))
    val started=SystemClock.elapsedRealtime()
    deliver(files,envelope)
    val ack=receipt.await(30*60_000L)
    if(ack?.what!=ACCEPTED || ack.replyTo==null || SystemClock.elapsedRealtime()-started>30*60_000L)
        return MoveResult("原檔已保留",if(ack?.what==REFUSED) "對方未接收或檔案核對失敗。" else "未取得有效回覆，請確認接收端後再試。")
    return try {
        // A late user cancellation can stop the operation up to this point.
        withContext(Dispatchers.Main.immediate) {
            currentCoroutineContext().ensureActive()
            report(Status("正在核對原檔","確認來源未變更後刪除",canCancel=false))
        }
        val clean=finishMove(original,expected,{ index,n ->
            update("核對原檔 ${index+1} / ${files.size}",original[index].stamp.name,n,original[index].stamp.size,false)
        },{ ctx.connected(target) })
        ack.replyTo.post(SETTLED,count=clean.deleted,explanation=clean.explanation)
        val status=clean.result()
        if(clean.deleted==clean.total) status else status.copy(
            detail=status.detail+"\n\n未完成刪除\n"+plan.names.drop(clean.deleted).joinToString("\n")
        )
    } catch (e: Exception) {
        ack.replyTo.post(SETTLED,explanation="請回到來源空間確認。")
        throw e
    }
}

suspend fun Transfer.acceptMove(data: Incoming,dest: File, focus: (File) -> Unit): MoveResult {
    val envelope=data.move!!
    var published=false
    try {
        check(ctx.connected(envelope.peer)) { "空間連接已中斷" }
        val staged=receive(data)
        val proof=proof(staged,"驗證接收內容")
        check(proof.size*32==envelope.digests.size && proof.indices.all {
            proof[it].contentEquals(envelope.digests.copyOfRange(it*32,it*32+32))
        }) { "檔案內容不符，已停止轉移，來源原檔保留" }
        check(ctx.connected(envelope.peer)) { "空間連接已中斷，來源原檔保留" }
        withContext(Dispatchers.Main.immediate) {
            currentCoroutineContext().ensureActive()
            report(Status("儲存並確認轉移","等待來源核對和刪除結果",canCancel=false))
        }
        val saved=publish(dest,ordered=staged)
        // Persist the destination directory entries before authorizing removal.
        val dir=android.system.Os.open(dest.path,android.system.OsConstants.O_RDONLY,0)
        try { android.system.Os.fsync(dir) } finally { android.system.Os.close(dir) }
        published=true
        focus(saved.first())
        return envelope.acknowledge(saved.size)
    } finally { if(!published) envelope.decline() }
}

// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Col
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.*

internal data class ExportItem(
    val name:String, val size:Long, val read:()->InputStream, val consume:()->Boolean
)

internal fun privateExport(root:File,file:File):ExportItem {
    val original=localOriginal(root,file)
    return ExportItem(file.name,original.stamp.size,original.open) {
        original.inspect()==original.stamp && original.erase()
    }
}

// MediaStore may allocate a numbered name when a different file already exists.
internal fun sameFamily(name:String,actual:String):Boolean {
    if(name==actual) return true
    val dot=name.lastIndexOf('.').takeIf { it>0 } ?: name.length
    val base=name.take(dot)
    val ext=name.drop(dot)
    return Regex(Regex.escape(base)+" \\([0-9]+\\)"+Regex.escape(ext)).matches(actual)
}

internal suspend fun checkDownload(
    item:ExportItem, expected:ByteArray, target:InputStream, progress:(Long)->Unit={}
):Boolean {
    var count=0L
    val actual=fingerprint(target) { count=it; progress(it) }
    return count==item.size && actual.contentEquals(expected)
}

private val downloads get()=MediaStore.Downloads.EXTERNAL_CONTENT_URI
private val path get()=Environment.DIRECTORY_DOWNLOADS+"/天台/"

private fun Transfer.candidates(item:ExportItem):List<Uri> {
    val matches=mutableListOf<Uri>()
    ctx.contentResolver.query(downloads,arrayOf(Col._ID,Col.DISPLAY_NAME),
        "${Col.RELATIVE_PATH}=? AND ${Col.SIZE}=? AND ${Col.IS_PENDING}=0",
        arrayOf(path,item.size.toString()),null)?.use { cursor ->
        while(cursor.moveToNext()) if(sameFamily(item.name,cursor.getString(1)))
            matches.add(ContentUris.withAppendedId(downloads,cursor.getLong(0)))
    }
    return matches
}

private suspend fun Transfer.exportOne(item:ExportItem, step:String) {
    val cr=ctx.contentResolver
    val matches=candidates(item)
    if(matches.isNotEmpty()) {
        val hash=fingerprint(item.read()) { update("檢查重複 $step",item.name,it,item.size) }
        for(uri in matches) {
            val input=cr.openInputStream(uri) ?: error("既有下載檔無法讀取")
            if(checkDownload(item,hash,input)) {
                currentCoroutineContext().ensureActive()
                check(item.consume()) { "已有相同下載檔，未能移除來源" }
                return
            }
        }
    }
    val values=ContentValues().apply {
        put(Col.DISPLAY_NAME,item.name)
        put(Col.MIME_TYPE,File(item.name).mime())
        put(Col.RELATIVE_PATH,path)
        put(Col.IS_PENDING,1)
    }
    val uri=cr.insert(downloads,values) ?: error("無法建立下載檔案")
    var discard=true
    try {
        val hash=MessageDigest.getInstance("SHA-256")
        val fd=cr.openFileDescriptor(uri,"w") ?: error("無法寫入下載")
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { out ->
            DigestInputStream(item.read(),hash).use { input ->
                val buffer=ByteArray(128*1024)
                var n=0L
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val len=input.read(buffer)
                    if(len<0) break
                    out.write(buffer,0,len)
                    n+=len
                    update("匯出 $step",item.name,n,item.size)
                }
                check(n==item.size) { "來源大小已變更" }
            }
            out.flush()
            out.fd.sync()
        }
        val input=cr.openInputStream(uri) ?: error("無法驗證下載檔案")
        check(checkDownload(item,hash.digest(),input) { update("核對下載 $step",item.name,it,item.size) }) {
            "下載內容不符，已保留來源"
        }
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            values.clear()
            values.put(Col.IS_PENDING,0)
            check(cr.update(uri,values,null,null)==1) { "下載檔案未能發布" }
            // A dead peer may already have consumed its object. If the reply is
            // lost retain the verified download rather than risk both copies.
            discard=false
            if(!item.consume()) {
                discard=true
                error("未移除來源，請重新整理")
            }
        }
    } finally {
        if(discard) runCatching { cr.delete(uri,null,null) }
    }
}

suspend fun Transfer.exportAll(files:List<File>,items:List<SharedItem>,progress:(Int)->Unit):String {
    val total=files.size+items.size
    var done=0
    suspend fun one(item:ExportItem) {
        currentCoroutineContext().ensureActive()
        try {
            exportOne(item,"${done+1} / $total")
            progress(++done)
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { error("${item.name} 未完成。請檢查下載與來源、可用空間及連接。") }
    }
    for(file in files) one(privateExport(File(ctx.filesDir,"box"),file))
    for(item in items) {
        if(item.remote) {
            check(ctx.sharing())
            ctx.withHub { api ->
                one(ExportItem(item.name,item.size,
                    { ParcelFileDescriptor.AutoCloseInputStream(api.read(item.id)) },
                    { ctx.sharing() && api.consume(item.id) }))
            }
        } else {
            val disk=ctx.hubDisk
            one(ExportItem(item.name,item.size,{ disk.find(item.id).inputStream() },{ disk.take(item.id) }))
        }
    }
    return "已移至「下載 / 天台」共 $done 個，天台內不留副本"
}

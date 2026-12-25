// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.*
import java.util.Locale
import kotlinx.coroutines.*

object Native {
    init { System.loadLibrary("duobox") }
    external fun run(mode: Int, base: String, names: String, output: String, available: Long, progress: Progress): String?
}
class Progress(private val callback: (Long, Long) -> Boolean) {
    fun update(done: Long, total: Long) = callback(done, total)
}
enum class Kind(val label: String) { ALL("全部"), FOLDER("資料夾"), PHOTO("照片"), VIDEO("影片"), DOC("文件"), ZIP("壓縮檔") }
fun File.kind() = when {
    isDirectory -> Kind.FOLDER
    extension.equals("zip", true) -> Kind.ZIP
    mime().startsWith("image/") -> Kind.PHOTO
    mime().startsWith("video/") -> Kind.VIDEO
    else -> Kind.DOC
}
data class Item(val file: File, val kind: Kind = file.kind(), val size: Long = file.length(),
                val modified: Long = file.lastModified()) {
    val name get() = file.name
    val media get() = kind == Kind.PHOTO || kind == Kind.VIDEO
    val dir get() = kind == Kind.FOLDER
}
fun bytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1L.shl(20) -> "%.1f KB".format(Locale.ROOT,n / 1024.0)
    n < 1L.shl(30) -> "%.1f MB".format(Locale.ROOT,n / 1048576.0)
    else -> "%.2f GB".format(Locale.ROOT,n / 1073741824.0)
}

private val forbidden = Regex("""[\p{Cc}/\\:\u202a-\u202e\u2066-\u2069]""")
private fun String.fit(limit: Int): String {
    val s = StringBuilder()
    var n = 0
    var pos = 0
    while (pos < length) {
        val code = codePointAt(pos)
        n += when { code < 128 -> 1; code < 2048 -> 2; code < 65536 -> 3; else -> 4 }
        if (n > limit) break
        s.appendCodePoint(code)
        pos += Character.charCount(code)
    }
    return s.toString()
}
fun checkedName(raw: String): String = raw.trim().also {
    require(it.isNotBlank() && it != "." && it != ".." && !forbidden.containsMatchIn(it)) { "請輸入有效的檔名，不可含斜線或冒號" }
    require(it.toByteArray().size <= 220) { "檔名太長" }
}
fun safeName(raw: String, fallback: String = "檔案"): String {
    val name = raw.replace(forbidden, "_").trim().trimStart('.').ifBlank { fallback }
    val suffix = name.substringAfterLast('.', "").takeIf { it.length in 1..18 }?.let { ".$it" } ?: ""
    return name.removeSuffix(suffix).fit(220 - suffix.toByteArray().size) + suffix
}
fun unique(folder: File, name: String, directory: Boolean = false): File {
    val ext = if (directory || name.lastIndexOf('.') <= 0) "" else "." + name.substringAfterLast('.')
    val base = name.removeSuffix(ext)
    var path = File(folder, name)
    var index = 1
    while (path.exists()) {
        val suffix = " (${index++})"
        path = File(folder, base.fit(255 - suffix.length - ext.toByteArray().size) + suffix + ext)
        require(index < 100000) { "同名檔案過多" }
    }
    return path
}

data class Status(val title: String, val detail: String = "", val percent: Int? = null, val canCancel: Boolean = true)
typealias Report = (Status) -> Unit

class Transfer(val ctx: Context, val stage: File, val report: Report) {
    private val cr = ctx.contentResolver
    private val reserve = 32L shl 20
    // Use currently free bytes only. Do not rely on eviction of other apps’ caches.
    private fun available() = (android.os.StatFs(stage.path).availableBytes - reserve).coerceAtLeast(0L)
    private var last = -1000L
    fun update(title: String, detail: String, count: Long, expected: Long, cancellable: Boolean=true) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - last < 100) return
        last = now
        report(Status(title,detail, if (expected > 0) (count.toDouble() / expected * 100).toInt().coerceIn(0,100) else null,cancellable))
    }

    suspend fun native(mode: Int, inputs: List<File>, output: File, title: String) {
        val job = currentCoroutineContext().job
        val message = Native.run(mode, inputs.first().parent!!, inputs.joinToString("\n") { it.name },
            output.path, available(), Progress { done, total ->
                update(title, if (total == 0L) "整理檔案中" else "${bytes(done)} / ${bytes(total)}", done,total)
                job.isActive
            })
        job.ensureActive()
        if (message != null) throw IllegalStateException(message)
    }

    private suspend fun copy(input: InputStream, output: OutputStream, length: Long, title: String, name: String) {
        val buffer = ByteArray(128 * 1024)
        var copied = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (copied % (8 shl 20) < buffer.size && available() <= 0) error("可用空間不足")
            output.write(buffer, 0, n)
            copied += n
            update(title, "$name  ·  ${bytes(copied)}", copied, length)
        }
        output.flush()
        if (length > 0 && copied != length) error("檔案大小不符，請重新分享")
    }

    private fun metadata(uri: Uri): Pair<String,Long> {
        var name = ""
        var size = -1L
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val ni = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = cursor.getString(ni).orEmpty()
                    if (si >= 0 && !cursor.isNull(si)) size = cursor.getLong(si)
                }
            }
        }
        name = safeName(name.take(1024))
        if (name.lastIndexOf('.') <= 0) {
            val mime = runCatching { cr.getType(uri) }.getOrNull()
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { name = safeName("$name.$it") }
        }
        return name to size
    }

    suspend fun receive(data: Incoming, folder: File = stage): List<File> {
        val ordered=mutableListOf<File>()
        data.text?.let { File(folder, "分享文字.txt").let { f -> f.writeText(it); ordered.add(f) } }
        data.items.forEachIndexed { i, uri ->
            currentCoroutineContext().ensureActive()
            require(uri.scheme == "content" && uri.authority != "${ctx.packageName}.files") { "請從其他空間或系統選檔器匯入" }
            val (name,size) = metadata(uri)
            val file = unique(folder,name)
            if (size > available()) error("可用空間不足")
            val stream = cr.openInputStream(uri) ?: error("未取得讀取權限，請重新分享")
            stream.use { input -> file.outputStream().use {
                copy(input,it,size,"接收 ${i+1} / ${data.items.size}",file.name)
                if (data.move!=null) it.fd.sync()
            } }
            ordered.add(file)
        }
        return ordered
    }

    suspend fun export(items: List<File>): String {
        var finished = 0
        for (file in items) {
            currentCoroutineContext().ensureActive()
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME,file.name)
                put(MediaStore.MediaColumns.MIME_TYPE,file.mime())
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/天台")
                put(MediaStore.MediaColumns.IS_PENDING,1)
            }
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("無法建立下載檔案")
            try {
                val stream = cr.openOutputStream(uri) ?: error("無法寫入下載資料夾")
                stream.use { out -> file.inputStream().use { copy(it,out,file.length(),"匯出 ${finished+1} / ${items.size}",file.name) } }
                currentCoroutineContext().ensureActive()
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING,0)
                check(cr.update(uri,values,null,null) == 1) { "匯出失敗" }
                finished++
            } catch (e: Exception) {
                runCatching { cr.delete(uri,null,null) }
                throw e
            }
        }
        return "已匯出 $finished 個檔案至「下載 / 天台」"
    }

    // Staging and box share a filesystem. Never replace an existing name.
    fun publish(folder: File, from: File = stage, ordered: List<File>? = null): List<File> {
        val published = mutableListOf<File>()
        for (item in ordered ?: from.listFiles()?.asList() ?: error("找不到暫存檔")) {
            val target = unique(folder, item.name, item.isDirectory)
            check(item.renameTo(target)) { "部分檔案無法儲存，請檢查可用空間" }
            published.add(target)
        }
        return published
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File

import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun Ask(title: String, detail: String, yes: String, close: () -> Unit, no: String="取消",
                danger: Boolean=false, accept: () -> Unit) {
    AlertDialog(onDismissRequest=close,title={Text(title,fontSize=21.sp,fontWeight=FontWeight.Bold)},
        text={Text(detail,Modifier.verticalScroll(rememberScrollState()),lineHeight=23.sp,fontSize=15.sp)},
        confirmButton={TextButton(onClick=accept){ Text(yes,color=if(danger) colors.error else colors.primary) }},
        dismissButton={if(no.isNotBlank()) TextButton(onClick=close){Text(no)}})
}

@Composable
private fun NameDialog(b: Box, page: DialogPage, close: () -> Unit) {
    val initial=when (page) {
        DialogPage.RENAME -> b.picked.singleOrNull()?.name.orEmpty()
        DialogPage.ZIP -> (b.picked.singleOrNull()?.file?.nameWithoutExtension ?: "封存") + ".zip"
        else -> ""
    }
    val title=when(page){
        DialogPage.NEW -> "新增資料夾"
        DialogPage.RENAME -> "重新命名"
        else -> "打包 ZIP"
    }
    var value by remember(page) { mutableStateOf(TextFieldValue(initial,TextRange(0,initial.lastIndexOf('.').takeIf{it>0} ?: initial.length))) }
    val valid=runCatching { checkedName(value.text) }.isSuccess && (page!=DialogPage.RENAME || initial!=value.text.trim())
    AlertDialog(onDismissRequest=close, title={Text(title)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(value,{value=it},singleLine=true,label={Text(if(page==DialogPage.NEW) "資料夾名稱" else "名稱")})
            if(page==DialogPage.ZIP) Text("共 ${b.selected.size} 項，保留原檔與資料夾結構。",Modifier.padding(top=12.dp))
        }
    },confirmButton={TextButton(enabled=valid,onClick={b.simple(page,value.text)}){Text("確定")}},
        dismissButton={TextButton(onClick=close){Text("取消")}})
}

@Composable
private fun Destination(b: Box, move: Boolean, close: () -> Unit) {
    var dest by remember { mutableStateOf(b.location) }
    val dirs by produceState(emptyList<File>(),dest) {
        value=withContext(Dispatchers.IO) { dest.listFiles().orEmpty().filter { it.isDirectory && it !in b.selected }.sortedBy { it.name } }
    }
    val verb=if (move) "移動" else "複製"
    AlertDialog(onDismissRequest=close,title={Text("$verb ${b.selected.size} 項")},text={
        Column {
            Text(if(dest==b.root) "我的檔案" else "我的檔案 / "+dest.relativeTo(b.root).path, fontWeight=FontWeight.Bold)
            LazyColumn(Modifier.heightIn(max=310.dp)) {
                if(dest!=b.root) item { Action(icons.ArrowUpward,"上一層") { dest=dest.parentFile!! } }
                items(dirs) { dir -> Action(icons.Folder,dir.name) { dest=dir } }
                if(dirs.isEmpty()) item{Text("沒有子資料夾",Modifier.padding(vertical=16.dp),color=colors.onSurfaceVariant)}
            }
        }
    },confirmButton={TextButton(enabled=!move || dest!=b.location,onClick={b.transfer(dest,move)}){Text("${verb}到這裡")}},
        dismissButton={TextButton(onClick=close){Text("取消")}})
}

@Composable
private fun Action(icon: ImageVector, name: String, danger: Boolean = false, action: () -> Unit) {
    val color=if(danger) colors.error else colors.onSurface
    Row(Modifier.fillMaxWidth().clickable(onClick=action).heightIn(min=51.dp).padding(horizontal=10.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Icon(icon,null,tint=if(danger) color else colors.primary)
        Text(name,fontSize=16.sp,color=color,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Actions(a: MainActivity,b: Box, close: () -> Unit) {
    val picked=b.picked
    val single=picked.singleOrNull()
    val files=picked.none{it.dir}
    fun page(p: DialogPage) { b.sheet=false; b.page=p }
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=colors.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=14.dp)) {
            Text(single?.name ?: "已選取 ${picked.size} 項",Modifier.padding(start=10.dp,bottom=10.dp),
                fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
            if (files) {
                Action(icons.ContentCopy,"複製到${b.spaces.there}") { a.send(true) }
                Action(icons.SwapHoriz,"轉移到${b.spaces.there}") { a.moveFiles() }
                Action(icons.Share,"系統分享") { a.send(false) }
                Action(icons.FolderShared,"移入天台資料夾") {
                    b.sheet=false
                    if(a.connected("put")) b.page=DialogPage.HUB_PUT
                }
                Action(icons.Download,"匯出到下載") { page(DialogPage.EXPORT) }
            }
            HorizontalDivider(color=colors.surfaceVariant)
            if(single?.kind==Kind.ZIP) Action(icons.Unarchive,"解壓縮到新資料夾"){b.extract()}
            if(picked.all{it.media}) Action(icons.Compress,"壓縮照片與影片"){page(DialogPage.MEDIA)}
            Action(icons.FolderZip,"打包 ZIP"){page(DialogPage.ZIP)}
            if(single!=null) Action(icons.Edit,"重新命名"){page(DialogPage.RENAME)}
            Action(Icons.AutoMirrored.Rounded.DriveFileMove,"在此空間移動"){page(DialogPage.MOVE)}
            Action(icons.ContentCopy,"在此空間複製"){page(DialogPage.COPY)}
            if(!b.selecting) Action(icons.Checklist,"多選"){b.selecting=true;b.sheet=false}
            Action(icons.DeleteOutline,"刪除",true){page(DialogPage.DELETE)}
        }
    }
}

@Composable
fun Dialogs(a: MainActivity,b: Box) {
    val space=b.spaces
    val close = { b.plan=null; b.retryAction=null; b.problem=""; b.page=null; b.sheet=false; if(!b.selecting) b.clearSelection() }
    val busy=b.busy
    val request=b.incoming
    if(busy!=null) {
        AlertDialog(onDismissRequest={},title={Text(busy.title)},text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(busy.detail,maxLines=3,overflow=TextOverflow.Ellipsis)
                if (busy.percent!=null) {
                    LinearProgressIndicator(progress={busy.percent / 100f},modifier=Modifier.fillMaxWidth())
                    Text("${busy.percent}%")
                } else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },confirmButton={if(busy.canCancel) TextButton(onClick=b::cancel){Text("取消")}},
            properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false))
        return
    }
    if(request!=null) {
        val moving=request.move!=null
        val location="存到${space.here}的「${b.shortPath}」，同名檔案會自動加上序號。"
        val text=if(moving) {
            val names=request.items.joinToString("\n") { safeName(it.lastPathSegment.orEmpty()) }
            "$location\n\n全部驗證通過後，${space.there}會刪除這批原檔。\n\n$names"
        } else "$location\n\n分享只會建立副本，來源檔案會保留。"
        if(!moving && space.ready && a.sharing(space)) {
            AlertDialog(onDismissRequest=b::reject,title={ Text("接收 ${request.label}？") },
                text={ Text("接收至「${b.shortPath}」只限${space.here}使用。放入天台資料夾則允許兩邊讀取和移走。外部原檔會保留。") },
                dismissButton={ TextButton(b::reject){Text("取消")} },
                confirmButton={
                    TextButton({ b.addShared(request) }) { Text("放入天台資料夾") }
                    Button({ b.accept(request) }) { Text("接收") }
                })
            return
        }
        Ask(if(moving) "接收並轉移 ${request.label}？" else "接收 ${request.label}？",text,
            if(moving) "確認接收" else "接收",b::reject, danger=moving) { b.accept(request) }
        return
    }
    b.result?.let { result ->
        val done = { b.result=null }
        Ask(result.title,result.detail,if(result.help) "查看指引" else "完成",done,
            if(result.help) "關閉" else "") {
            done()
            if(result.help) b.permission("請到來源空間檢查未刪除的檔案。已接收的檔案會保留。")
        }
        return
    }
    if(b.sheet && b.picked.isNotEmpty()) { Actions(a,b,close); return }
    when(val page=b.page) {
        DialogPage.HUB_ON,DialogPage.HUB_PUT -> {
            val put=page==DialogPage.HUB_PUT
            val intro=if(put) "將選取的 ${b.picked.size} 個檔案移入，原位置不留副本。\n\n" else ""
            Ask(if(put) "移入天台資料夾？" else "啟用天台資料夾？",
                intro+"啟用後，個人與工作空間都能直接開啟、匯出這個資料夾的檔案，包含先前放入的項目。其他檔案仍是私有的。\n\n匯出到下載後，兩邊清單都會移除該項目。",
                if(put) "移入並互通" else "啟用互通",close) { b.setHub(true,put) }
        }
        DialogPage.HUB_OFF -> Ask("停用互通？","兩邊將無法查看彼此放入的檔案。你仍可在來源空間收回自己的檔案。","停用",close) { b.setHub(false) }
        DialogPage.RECLAIM -> Ask("移回我的檔案？","這 ${b.sharedPicked.size} 個項目會回到本機的「我的檔案」，另一邊將無法再存取。","收回",close) { b.reclaim() }
        DialogPage.EXPORT -> {
            val names=if(b.folder) b.sharedPicked.map { it.name } else b.picked.map { it.name }
            val message=if(b.folder) "兩邊的天台資料夾都會移除此項目。" else "會移除天台內的原檔，先前匯入的外部檔案不受影響。"
            Ask("移至下載 ${names.size} 個檔案？","存到${space.here}的「下載／天台」。每個檔案核對成功後，$message\n\n同名同內容只留一份，內容不同會另存新檔。取消不會回復已完成的項目。\n\n"+names.joinToString("\n"),
                "匯出到下載",close) { b.download() }
        }
        DialogPage.CONNECT -> ConnectionGuide(a,b,close)
        DialogPage.PICK -> PickMode(a,b,close)
        DialogPage.TRANSFER -> ConfirmTransfer(a,b,close)
        DialogPage.PERMISSION -> PermissionGuide(a,b,close)
        DialogPage.UPDATE -> UpdateDialog(a, b.updates, close)
        DialogPage.INFO -> Ask("${stringResource(R.string.app_name)}  ${BuildConfig.VERSION_NAME}",
            "名字取自港片的天台。黑白兩道在高處碰頭，兩個空間在這裡交接檔案。\n\n在相簿、檔案或其他 App 選「分享」→「天台」。系統分享會保留來源。長按可多選，點檔案選單可匯出或整理。\n\n如要刪除外部原檔，請在來源端天台首頁選「複製或轉移」→「選檔轉移」。從清單轉移只會刪除天台內的檔案。\n\n「打包 ZIP」保留原畫質。縮小照片與影片請選「壓縮照片與影片」。\n\n「我的檔案」只存在目前空間。「天台資料夾」啟用後，兩邊可直接讀取。匯出後天台不留副本。解除安裝、清除資料或刪除工作設定檔都會清除相應副本，重要檔案請先匯出到下載。",
            "檢查更新",close,"關閉",accept=b::checkUpdates)
        DialogPage.DELETE -> Ask("刪除 ${b.selected.size} 項？","將永久刪除天台內選取的檔案及資料夾內容，已匯出的副本會保留。","刪除",close,danger=true) { b.remove() }
        DialogPage.NEW, DialogPage.RENAME, DialogPage.ZIP -> NameDialog(b,page,close)
        DialogPage.COPY, DialogPage.MOVE -> Destination(b,page==DialogPage.MOVE,close)
        DialogPage.MEDIA -> {
            var compact by remember { mutableStateOf(false) }
            AlertDialog(onDismissRequest=close,title={Text("壓縮媒體副本")},text={
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("照片轉為靜態 WebP，影片轉為 MP4。保留原檔，只存下較小的副本。",lineHeight=22.sp)
                    listOf("標準" to "照片長邊 2048 · 影片長邊 1280","更小" to "照片長邊 1280 · 影片長邊 854").forEachIndexed { i, (title,detail) ->
                        Row(Modifier.fillMaxWidth().clickable{compact=i==1}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(compact==(i==1),null)
                            Spacer(Modifier.width(12.dp))
                            Column { Text(title,fontWeight=FontWeight.Bold);Text(detail,fontSize=12.sp) }
                        }
                    }
                }
            }, confirmButton={TextButton(onClick={b.compress(compact)}){Text("開始壓縮")}},dismissButton={TextButton(onClick=close){Text("取消")}})
        }
        else -> Unit
    }
}

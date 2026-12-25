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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File

import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.Size
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun FileIcon(item: Item, checked: Boolean = false) {
    val (icon,tint) = when(item.kind) {
        Kind.FOLDER -> icons.Folder to Color(0xffdb8c19)
        Kind.PHOTO -> icons.Image to Color(0xff158773)
        Kind.VIDEO -> icons.PlayCircle to Color(0xff8855c6)
        Kind.ZIP -> icons.FolderZip to Color(0xffce6829)
        else -> when(item.file.extension.lowercase()){
            "pdf" -> icons.PictureAsPdf to Color(0xffca4745)
            "mp3","aac","wav","ogg","flac","m4a" -> icons.MusicNote to Color(0xffb64584)
            else -> icons.Description to Color(0xff4275ca)
        }
    }
    val thumbnail by produceState<Bitmap?>(null,item) {
        if (item.media) value=withContext(Dispatchers.IO) {
            runCatching {
                if(item.kind==Kind.PHOTO) ThumbnailUtils.createImageThumbnail(item.file,Size(144,144),null)
                else ThumbnailUtils.createVideoThumbnail(item.file,Size(144,144),null)
            }.getOrNull()
        }
    }
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(if(checked) colors.primary else tint.copy(alpha=.12f)),
        contentAlignment=Alignment.Center) {
        val bitmap = thumbnail
        when {
            checked -> Icon(icons.Check,"已選取",tint=colors.onPrimary)
            bitmap!=null -> {
                Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                if(item.kind==Kind.VIDEO) Icon(icons.PlayArrow,null,Modifier.size(24.dp).background(Color.Black.copy(.5f),CircleShape),tint=Color.White)
            }
            else -> Icon(icon,null,Modifier.size(26.dp),tint=if(isSystemInDarkTheme()) lerp(tint,Color.White,.3f) else tint)
        }
    }
}

@Composable
fun FileList(a: MainActivity,b: Box,modifier: Modifier) {
    val state=rememberLazyListState()
    val results=b.results
    val formatter=remember { SimpleDateFormat("MM/dd  HH:mm", Locale.TAIWAN) }
    LaunchedEffect(b.location,b.query,b.order,b.filter) { state.scrollToItem(0) }
    LaunchedEffect(b.entries,b.focus) {
        val pos=results.indexOfFirst { it.file==b.focus }
        if (pos>=0) {
            state.scrollToItem(pos)
            kotlinx.coroutines.delay(2200)
            b.focus=null
        }
    }
    Surface(modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),color=colors.surface) {
        if (!b.loaded) Box(contentAlignment=Alignment.Center) { CircularProgressIndicator() }
        else if (results.isEmpty()) {
            val empty=b.entries.isEmpty()
            Box(contentAlignment=Alignment.Center) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(80.dp).clip(CircleShape).background(colors.primaryContainer),contentAlignment=Alignment.Center) {
                        Icon(if(empty) icons.MoveToInbox else icons.SearchOff,null,Modifier.size(38.dp),tint=colors.primary)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(if(empty) "還沒有檔案" else "找不到相符的檔案",fontSize=18.sp,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if(empty) Text("從其他 App 分享到「天台」\n或在這裡匯入照片、影片與文件",
                        fontSize=14.sp,lineHeight=23.sp,textAlign=TextAlign.Center,color=colors.onSurfaceVariant)
                    else TextButton(onClick=b::resetFilter){ Text("顯示全部") }
                }
            }
        } else LazyColumn(state=state, contentPadding=PaddingValues(vertical=5.dp)) {
            items(results,key={it.file.path}) { item ->
                val file=item.file
                val selected=file in b.selected
                val color by androidx.compose.animation.animateColorAsState(
                    if(selected) colors.primaryContainer else if(file==b.focus) colors.secondary.copy(alpha=.15f) else colors.surface,
                    animationSpec=androidx.compose.animation.core.tween(170), label="選取狀態")
                Row(Modifier.fillMaxWidth().background(color).combinedClickable(
                    onLongClick={b.toggle(file)},
                    onClick={
                        when {
                            b.selecting -> b.toggle(file)
                            item.dir -> b.navigate(file)
                            item.kind==Kind.ZIP -> { b.selected=setOf(file); b.sheet=true }
                            else -> a.attempt("沒有可開啟的應用程式，請匯出或分享") { a.openItem(file) }
                        }
                    }
                ).padding(start=13.dp,end=3.dp,top=11.dp,bottom=11.dp),verticalAlignment=Alignment.CenterVertically) {
                    FileIcon(item,selected)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,fontSize=15.sp,lineHeight=21.sp)
                        Spacer(Modifier.height(4.dp))
                        Text((if(item.dir) "資料夾" else bytes(item.size))+"   ·   "+formatter.format(Date(item.modified)),
                            fontSize=12.sp,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if (!b.selecting) Tool(icons.MoreVert,"${item.name} 的操作") { b.selected=setOf(file); b.sheet=true }
                    else Checkbox(selected,{b.toggle(file)})
                }
            }
        }
    }
}

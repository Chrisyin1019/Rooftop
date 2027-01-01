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

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction

val colors @Composable get() = MaterialTheme.colorScheme
val icons get() = Icons.Rounded

@Composable
fun Tool(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label) }
}

@Composable
fun Brand(b: Box) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val twoLines = maxWidth < 153.dp + 110.dp * scale
        val showLabel = maxWidth >= 137.dp + 168.dp * scale
        Row(Modifier.fillMaxWidth().heightIn(min=68.dp), verticalAlignment=Alignment.CenterVertically) {
            if (twoLines) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), fontWeight=FontWeight.Bold, fontSize=22.sp)
                    Text(b.spaces.here, color=colors.primary, fontSize=13.sp)
                }
            } else {
                Text(stringResource(R.string.app_name),fontWeight=FontWeight.Bold,fontSize=26.sp,letterSpacing=1.sp)
                Spacer(Modifier.width(10.dp))
                Row(Modifier.clip(CircleShape).background(colors.primaryContainer).padding(horizontal=11.dp,vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Icon(if(b.spaces.work) icons.Work else icons.Person,null,Modifier.size(16.dp),tint=colors.primary)
                    Text(b.spaces.here,color=colors.onPrimaryContainer,fontSize=13.sp,fontWeight=FontWeight.Medium)
                }
                Spacer(Modifier.weight(1f))
            }
            if (showLabel) {
                TextButton(onClick=b::checkUpdates) { Text("檢查更新", fontSize=14.sp) }
            } else Tool(icons.SystemUpdate,"檢查更新", b::checkUpdates)
            Tool(icons.Info,"使用說明") { b.page=DialogPage.INFO }
        }
    }
}

@Composable
fun LinkCard(a: MainActivity,b: Box) {
    val connected=b.spaces.ready
    val accent=Color(0xff9af2d9)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(
        Brush.linearGradient(listOf(Color(0xff373caa),Color(0xff5556d4))))
        .clickable { if (connected) b.page=DialogPage.PICK else a.guide() }) {
        Canvas(Modifier.matchParentSize()) {
            val x=size.width
            val y=size.height
            drawCircle(Color.White.copy(alpha=.055f),150.dp.toPx(),androidx.compose.ui.geometry.Offset(x+12.dp.toPx(),y+12.dp.toPx()))
            drawCircle(Color.White.copy(alpha=.06f),96.dp.toPx(),androidx.compose.ui.geometry.Offset(x+5.dp.toPx(),y-8.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().padding(start=18.dp,top=17.dp,bottom=17.dp,end=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { a.guide() }.padding(vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Icon(if(connected) icons.Link else icons.SwapHoriz,null,Modifier.size(18.dp),tint=accent)
                    Text(if(connected) "已連接" else "跨空間互傳",color=accent,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                    if(connected) Icon(icons.Settings,"連接設定",Modifier.size(15.dp),tint=accent)
                }
                Spacer(Modifier.height(3.dp))
                Text(when {
                    b.spaces.paused -> "工作空間已暫停"
                    b.spaces.locked -> "請解鎖${b.spaces.there}"
                    connected -> "複製或轉移到${b.spaces.there}"
                    else -> "連接${b.spaces.there}"
                },
                    color=Color.White,fontWeight=FontWeight.Bold,fontSize=19.sp,lineHeight=26.sp)
            }
            Box(Modifier.size(48.dp).background(Color.White.copy(alpha=.17f),CircleShape),contentAlignment=Alignment.Center) {
                Icon(if(connected) Icons.AutoMirrored.Rounded.Send else icons.AddLink,null,tint=Color.White)
            }
        }
    }
    Surface(onClick=a::showHub,modifier=Modifier.fillMaxWidth().padding(top=8.dp),
        shape=RoundedCornerShape(16.dp),color=colors.primaryContainer) {
        Row(Modifier.padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(icons.FolderShared,null,tint=colors.primary)
            Text("天台資料夾",Modifier.weight(1f).padding(horizontal=10.dp),fontSize=16.sp,fontWeight=FontWeight.Bold)
            Icon(icons.SwapHoriz,"雙向互通",tint=colors.primary)
        }
    }
}

@Composable
fun Header(a:MainActivity,b: Box, compact: Boolean) {
    var sorting by remember { mutableStateOf(false) }
    val focusManager=LocalFocusManager.current
    Row(Modifier.fillMaxWidth().heightIn(min=if(compact) 48.dp else 62.dp), verticalAlignment=Alignment.CenterVertically) {
        when {
            b.selecting -> {
                Tool(icons.Close,"取消選取") { b.clearSelection() }
                Text("已選 ${b.selected.size} 項",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=18.sp)
                TextButton(onClick={b.selected=if(b.selected.size==b.results.size) emptySet() else b.results.map { it.file }.toSet()}) {
                    Text(if(b.selected.size==b.results.size) "取消全選" else "全選")
                }
            }
            b.searching -> {
                val focus=remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                OutlinedTextField(b.query, { b.query=it },Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine=true,shape=RoundedCornerShape(18.dp),placeholder={Text("在此資料夾搜尋")},
                    leadingIcon={Icon(icons.Search,null)}, trailingIcon={Tool(icons.Close,"結束搜尋"){b.resetFilter()}},
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                    keyboardActions=KeyboardActions(onSearch={focusManager.clearFocus()}))
            }
            else -> {
                if (b.location!=b.root) Tool(Icons.AutoMirrored.Rounded.ArrowBack,"上一層"){b.navigate(b.location.parentFile!!)}
                if (compact) Tool(icons.FolderShared,"天台資料夾"){a.showHub()}
                Text(b.shortPath,Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                if (compact && b.location == b.root) Tool(icons.SystemUpdate,"檢查更新",b::checkUpdates)
                Tool(icons.Search,"搜尋"){b.searching=true}
                Box {
                    Tool(Icons.AutoMirrored.Rounded.Sort,"排序"){sorting=true}
                    DropdownMenu(sorting,{sorting=false}) {
                        Order.entries.forEach { mode ->
                            DropdownMenuItem(text={Text(mode.label)},onClick={b.order=mode;sorting=false},
                                trailingIcon={if(mode==b.order) Icon(icons.Check,null)})
                        }
                    }
                }
                Tool(icons.Checklist,"選取"){b.selecting=true}
            }
        }
    }
}

@Composable
fun FileFilters(b: Box) {
    if (b.selecting) return
    var showMore by remember { mutableStateOf(false) }
    val all = listOf(Kind.ALL,Kind.PHOTO,Kind.VIDEO,Kind.DOC,Kind.ZIP,Kind.FOLDER)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom=8.dp)) {
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val count = when {
            maxWidth >= 434.dp * scale -> 6
            maxWidth >= 250.dp * scale && maxWidth >= 280.dp -> 4
            maxWidth >= 190.dp * scale -> 3
            else -> 1
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            all.take(count).forEach { kind ->
                FilterButton(b.filter==kind,kind.label,Modifier.weight(if(kind.label.length>2) 1.25f else 1f)) { b.filter=kind }
            }
            if(count<all.size) {
                val extra=all.drop(count)
                val active=b.filter in extra
                Box(Modifier.weight(1.5f)) {
                    FilterButton(active,if(active) b.filter.label else "更多",Modifier.fillMaxWidth(),true){showMore=true}
                    DropdownMenu(showMore,{showMore=false}) {
                        extra.forEach { kind ->
                            DropdownMenuItem(text={Text(kind.label)},onClick={b.filter=kind;showMore=false},
                                trailingIcon={if(b.filter==kind) Icon(icons.Check,null)})
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterButton(active: Boolean,label: String,modifier: Modifier,arrow: Boolean=false,click: () -> Unit) {
    Surface(onClick=click,modifier=modifier,shape=CircleShape,color=if(active) colors.primary else colors.surface,
        contentColor=if(active) colors.onPrimary else colors.onSurfaceVariant) {
        Row(Modifier.heightIn(min=40.dp).padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.Center) {
            Text(label,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1)
            if(arrow) Icon(icons.ArrowDropDown,null,Modifier.size(17.dp))
        }
    }
}

@Composable
fun AddActions(a: MainActivity,b: Box) {
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(onClick={b.page=DialogPage.NEW},Modifier.size(52.dp),shape=RoundedCornerShape(17.dp),contentPadding=PaddingValues(0.dp)) {
            Icon(icons.CreateNewFolder,"新增資料夾")
        }
        Button(onClick={a.pick()},Modifier.weight(1f).heightIn(min=52.dp),shape=RoundedCornerShape(17.dp)) {
            Icon(icons.Add,null); Spacer(Modifier.width(8.dp)); Text("匯入檔案",fontSize=16.sp,fontWeight=FontWeight.Bold)
        }
    }
}

@Composable
fun SelectedBar(a: MainActivity,b: Box,wide: Boolean) {
    val enabled=b.selected.isNotEmpty()
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Button(onClick={if(b.picked.any{it.dir}) b.page=DialogPage.ZIP else b.page=DialogPage.PICK},
            modifier=Modifier.weight(1f).heightIn(min=50.dp),enabled=enabled,contentPadding=PaddingValues(8.dp),shape=RoundedCornerShape(16.dp)) {
            Text(if(b.picked.any{it.dir}) "打包 ZIP" else "複製或轉移",fontWeight=FontWeight.SemiBold)
        }
        if (!wide && b.picked.none{it.dir}) FilledTonalIconButton({a.send(false)},enabled=enabled,modifier=Modifier.size(48.dp)) {
            Icon(icons.Share,"系統分享")
        }
        FilledTonalIconButton({b.sheet=true},enabled=enabled,modifier=Modifier.size(48.dp)) {
            Icon(icons.MoreHoriz,"更多操作")
        }
    }
}

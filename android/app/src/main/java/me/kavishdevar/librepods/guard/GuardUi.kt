// SPDX-License-Identifier: GPL-3.0-or-later
// LibrePods Guard local additions, 2026-12-30.
package me.kavishdevar.librepods.guard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.services.ServiceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val pages = listOf("附近寻找","最后位置","单耳充电提醒","开盖弹窗")
private val location = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
private const val POST = Manifest.permission.POST_NOTIFICATIONS
private fun Context.can(permission:String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
private fun Context.launchPref(action:String) {
    runCatching { startActivity(Intent(action,Uri.parse("package:"+packageName))) }
        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}
private fun whenText(t:Long) = SimpleDateFormat("MM 月 dd 日  HH:mm:ss",Locale.CHINA).format(Date(t))

@Composable private fun OnVisible(action:()->Unit) {
    val owner=LocalLifecycleOwner.current
    val latest by rememberUpdatedState(action)
    DisposableEffect(owner) {
        val listener=LifecycleEventObserver { _, event -> if(event==Lifecycle.Event.ON_RESUME) latest() }
        owner.lifecycle.addObserver(listener)
        onDispose { owner.lifecycle.removeObserver(listener) }
    }
}

/** One row in the existing app settings. Available even without a live connection. */
@Composable
fun GuardSettings(setPopup: (Boolean) -> Unit) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    StyledListItem(name = "查找与提醒", onClick = { page = "查找与提醒" })
    Spacer(Modifier.height(16.dp))
    StyledListItem(name = "AI 助手", onClick = { page = "AI 助手" })
    Spacer(Modifier.height(16.dp))
    if(page.isNotEmpty()) {
        GuardSheet(page, { page=it }, setPopup) { page="" }
    }
}

@Composable private fun Info(s:String) {
    Text(s,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable private fun Toggle(name:String,on:Boolean,action:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(name,modifier=Modifier.weight(1f),fontWeight=FontWeight.Medium)
        Switch(checked=on,onCheckedChange=action)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuardSheet(page:String,go:(String)->Unit,setPopup:(Boolean)->Unit,close:()->Unit) {
    val ctx=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var rev by remember { mutableIntStateOf(0) }
    var tick by remember { mutableLongStateOf(Guard.now()) }
    val g=ServiceManager.getService()?.guard
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        rev++;g?.foreground()
    }
    OnVisible {rev++;g?.foreground()}
    LaunchedEffect(page) {
        if((page!=pages[3] && page in pages) || page=="AI 助手") while(true){delay(500);tick=Guard.now()}
    }
    val sheet=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    ModalBottomSheet(onDismissRequest=close,sheetState=sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=23.dp,end=23.dp,bottom=26.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(page,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                if(page in pages) TextButton(onClick={go("查找与提醒")}) { Text("返回") }
            }
            if(g==null||g.dead){
                Info("耳机服务已停止，请返回主页重新连接。")
            }else {
                val amber=MaterialTheme.colorScheme.error
                val primary=MaterialTheme.colorScheme.primary
                val last=tick
                val perm=remember(rev){Settings.canDrawOverlays(ctx)}
                when(page){
                    "AI 助手" -> {
                        val muse=ServiceManager.getService()?.muse
                        if(muse!=null) {
                            val problem=remember(rev,muse) { muse.unavailable() }
                            val on=remember(rev,muse) { muse.enabled }
                            Toggle("右耳长按唤醒 Muse",on) { muse.setRight(it); rev++ }
                            Info("左耳长按切换听音模式。关闭后，右耳恢复原操作。")
                            val hint=remember(last,rev,muse) { muse.status }
                            if(problem!=null) Info(problem)
                            else if(hint.isNotEmpty()) Info(hint)
                            else if(!g.online) Info("连接耳机后可用长按唤醒。")
                            Button(onClick={muse.trigger(fromStem=false); rev++},enabled=problem==null,
                                modifier=Modifier.fillMaxWidth()) { Text("试一下") }
                        }
                    }
                    "查找与提醒" -> {
                        StyledList {
                            for (label in pages) StyledListItem(name=label,onClick={go(label)})
                        }
                    }
                    pages[0] -> {
                        DisposableEffect(g,owner) {
                            val listener=LifecycleEventObserver { _,ev ->
                                if(ev==Lifecycle.Event.ON_STOP)g.stopSearch()
                            }
                            owner.lifecycle.addObserver(listener)
                            g.startSearch()
                            onDispose {owner.lifecycle.removeObserver(listener);g.stopSearch()}
                        }
                        val q=g.signal
                        val ok=g.search&&q.recent(last)
                        val count=if(ok)q.count else 0
                        val points=if(ok)q.points.copyOf(count) else intArrayOf()
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(18.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                            val ink=MaterialTheme.colorScheme.onPrimaryContainer
                            Text(if(ok)"${q.value} dBm" else if(g.search)"等待信号" else "寻找已停止",style=MaterialTheme.typography.headlineMedium,color=ink)
                            val hint=when {
                                !ok -> "仅匹配已配对的这副耳机"
                                !q.fresh(last) -> "${(last-q.last)/1000} 秒前的信号，等待更新"
                                else -> q.label()+"  ·  "+q.trend()
                            }
                            Text(hint,color=ink,style=MaterialTheme.typography.bodyMedium)
                            Canvas(Modifier.fillMaxWidth().height(78.dp)){
                                for(i in 0..2){val y=4f+i*(size.height-8f)/2
                                    drawLine(ink.copy(alpha=0.13f),Offset(0f,y),Offset(size.width,y),1.dp.toPx())}
                                fun pt(i:Int)=Offset(6+(size.width-12)*(31-count+1+i)/31f,
                                    5+(size.height-10)*(1-((points[i]+100)/70f).coerceIn(0f,1f)))
                                for(i in 1 until count)drawLine(ink,pt(i-1),pt(i),3.dp.toPx(),StrokeCap.Round)
                                if(count>0) drawCircle(ink,4.dp.toPx(),pt(count-1))
                            }
                        }
                        if(ok) Info(g.source+" · 走几步，等信号更新。数值越接近 0，通常离耳机越近。")
                        else Info("合盖或休眠时可能收不到广播。可以打开盒盖再试，或回到最后连接位置。")
                        Button(onClick={if(g.search)g.stopSearch() else g.startSearch();rev++},modifier=Modifier.fillMaxWidth()){
                            Text(if(g.search)"停止寻找 · "+((90000-(last-g.searchStart)+999).coerceAtLeast(0)/1000)+" 秒" else "重新寻找")
                        }
                    }
                    pages[1] -> {
                        val pin=remember(rev){g.pinOn()}
                        Toggle("记录最近位置",pin){
                            g.p.edit().putBoolean("pin",it).apply()
                            if(it&&!Guard.allowed(ctx))ask.launch(location)
                            g.foreground();rev++
                        }
                        if(pin&&!Guard.allowed(ctx))Button(onClick={ask.launch(location)}){Text("允许使用期间定位")}
                        else if(pin&&!ctx.getSystemService(LocationManager::class.java).isLocationEnabled)
                            TextButton(onClick={ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))}){Text("打开手机定位")}
                        val point=g.point
                        val status=g.placeState
                        if(point!=null) {
                            val previous=g.p.getLong("disconnected",0L)>point.`when`+5000
                            Text(if(previous)"上次成功记录" else if(point.atDrop)"断开时的手机位置" else "连接时的手机位置",fontWeight=FontWeight.SemiBold)
                            Text(whenText(point.pos.time)+"  ·  精度约 "+point.pos.accuracy.toInt()+" 米")
                            if(previous)Text("本次断开没有新定位，保留上次记录。",color=amber)
                            SavedLocation(g,point)
                        }else Info("还没有记录。连接或断开后会尝试获取手机位置。")
                        if(status.isNotEmpty())Text(status,color=primary)
                        if(pin&&g.online&&g.locOn&&!g.locator.active)TextButton(onClick={g.locator.begin(false);rev++}){Text("更新连接位置")}
                        Info("只在本机加密保存最近一个点。显示的是当时手机的位置，耳机无法回传实时坐标。")
                    }
                    pages[2] -> {
                        val on=remember(rev){g.alertOn()}
                        Toggle("仅一只耳机充电时提醒",on) {
                            g.p.edit().putBoolean("alert",it).apply()
                            if(!it)g.disableCheck() else if(!ctx.can(POST))ask.launch(arrayOf(POST))
                            rev++
                        }
                        if(g.watch.pending!=0) {
                            TextButton(onClick={g.watch.cancel();rev++}){Text("忽略这次")}
                        }
                        if(!ctx.can(POST)) Button(onClick={ask.launch(arrayOf(POST))}){Text("允许发送通知")}
                        else if(!g.notifications())Button(onClick={ctx.launchPref(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)}){Text("检查通知设置")}
                        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(onClick={g.alert(1,true)},enabled=on,modifier=Modifier.weight(1f)){Text("预览左耳")}
                            FilledTonalButton(onClick={g.alert(2,true)},enabled=on,modifier=Modifier.weight(1f)){Text("预览右耳")}
                        }
                    }
                    pages[3] -> {
                        val on=remember(rev){g.popOn()}
                        Toggle("开盖显示电量",on){
                            setPopup(it)
                            if(!it)g.bubble.closePower() else if(!perm)ctx.launchPref(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                            rev++
                        }
                        if(!perm)Button(onClick={ctx.launchPref(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)},modifier=Modifier.fillMaxWidth()){Text("允许悬浮窗")}
                        else Button(onClick={g.open(true)},enabled=on,modifier=Modifier.fillMaxWidth()){Text("预览电量弹窗")}
                    }
                }
            }
            TextButton(onClick=close,modifier=Modifier.align(Alignment.CenterHorizontally)){Text("完成")}
        }
    }
}

@Composable private fun SavedLocation(g:Guard,point:Point) {
    val ctx=LocalContext.current
    var clear by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    var progress by remember(point) { mutableStateOf("") }
    var request by remember(point) { mutableStateOf(0) }
    if(reveal) Text(String.format(Locale.CHINA,"%.6f,  %.6f",point.pos.latitude,point.pos.longitude))
    if(progress.isNotEmpty())Info(progress)
    if(request>0) LaunchedEffect(request,point) {
        val sig=CancellationSignal()
        progress="正在定位，当前位置不会保存…"
        try{
            val lm=ctx.getSystemService(LocationManager::class.java)
            listOf("fused","network","gps").forEach { provider ->
                runCatching {
                    if(lm.isProviderEnabled(provider)) lm.getCurrentLocation(provider,sig,ctx.mainExecutor) { fix ->
                        if(fix!=null&&!sig.isCanceled&&fix.hasAccuracy()&&
                            Logic.eligibleFix(Guard.now(),fix.elapsedRealtimeNanos/1000000,fix.accuracy)) {
                            val m=fix.distanceTo(point.pos)
                            val dir=listOf("北","东北","东","东南","南","西南","西","西北")[((fix.bearingTo(point.pos)+382.5)/45).toInt()%8]
                            progress=if(m<=fix.accuracy+point.pos.accuracy)"已在定位误差范围内，可试试附近寻找。" else "记录点在你"+dir+"方约 "+Logic.distance(m)+"，以地理正北为准。"
                            sig.cancel()
                        }
                    }
                }
            }
            delay(22000)
            if(!sig.isCanceled)progress="暂时无法获取当前位置。"
        }finally{sig.cancel()}
    }
    if(Guard.allowed(ctx)) FilledTonalButton(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("对照我现在的位置")}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        TextButton(onClick={reveal=!reveal}){Text(if(reveal)"隐藏坐标" else "查看坐标")}
        TextButton(onClick={clear=true}){Text("清除记录")}
    }
    if(clear) AlertDialog(onDismissRequest={clear=false},title={Text("清除这一个记录点？")},
        text={Text("若继续开启记录，下次连接或断开时会重新定位。")},
        confirmButton={TextButton(onClick={g.forget();clear=false}){Text("清除")}},
        dismissButton={TextButton(onClick={clear=false}){Text("取消")}})
}

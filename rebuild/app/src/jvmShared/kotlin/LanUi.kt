package yuedu.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

@Composable
private fun LanFrame(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val s = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(18.dp), color = s.surface, tonalElevation = 0.dp,
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = s.onSurface)
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}

@Composable
fun LanSendDialog(host: LanHost, rev: Int, onRestart: () -> Unit, onClose: () -> Unit) {
    val s = MaterialTheme.colorScheme
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = System.currentTimeMillis() } }
    val left = ((host.expiresAt - now) / 1000).coerceAtLeast(0)
    LanFrame("局域网发送", onClose) {
        when (host.phase) {
            "waiting" -> {
                Text("用另一台设备的「接收」扫这个二维码", fontSize = 13.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                QrCode(host.uri, Modifier.size(230.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.height(10.dp))
                Text("证书指纹 ${host.shortFp}", fontSize = 12.sp, color = s.onSurfaceVariant)
                Text("可发送 ${host.items.size} 本 · $left 秒后过期", fontSize = 12.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                val clip = LocalClipboardManager.current
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { clip.setText(AnnotatedString(host.uri)) }) { Text("复制配对码") }
                    Button(onClick = onClose) { Text("关闭") }
                }
            }
            "request" -> {
                Text("对方请求连接", fontSize = 15.sp, color = s.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(host.peerIp, fontSize = 13.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text("确认是同一局域网里你自己的另一台设备后再允许。", fontSize = 12.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { host.deny() }) { Text("拒绝") }
                    Button(onClick = { host.approve() }) { Text("允许") }
                }
            }
            "connected" -> {
                Text("已连接：${host.peerIp}", fontSize = 14.sp, color = s.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(if (host.lastSent.isEmpty()) "等待对方选择书籍" else "已发送：《${host.lastSent}》", fontSize = 13.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                Text("$left 秒后自动断开", fontSize = 12.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onClose) { Text("断开并关闭") }
            }
            else -> {
                Text("二维码已过期，会话已关闭", fontSize = 13.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onRestart) { Text("重新生成") }
                    TextButton(onClick = onClose) { Text("关闭") }
                }
            }
        }
    }
}

@Composable
fun LanReceiveDialog(r: LanReceiver, rev: Int, onPull: (LanItem) -> Unit, onClose: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val desktop = isDesktop()
    var scanning by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    if (scanning) {
        QrScanDialog(onResult = { text -> scanning = false; r.connect(text) }, onDismiss = { scanning = false })
    }
    val dismiss = { if (!r.pulling) onClose() }
    LanFrame("局域网接收", dismiss) {
        when (r.phase) {
            "connecting" -> {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Spacer(Modifier.height(10.dp))
                Text(r.message, fontSize = 13.sp, color = s.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { r.disconnect() }) { Text("取消") }
            }
            "connected" -> {
                Text("已连接：${r.hostName.ifEmpty { "对方设备" }} · 指纹 ${r.hostFp.take(8).uppercase().chunked(4).joinToString("-")}",
                    fontSize = 12.sp, color = s.onSurfaceVariant)
                if (r.pulling) {
                    Spacer(Modifier.height(14.dp))
                    Text("正在接收《${r.pullTitle}》${if (r.pullPercent >= 0) " ${r.pullPercent}%" else "…"}", fontSize = 13.sp, color = s.onSurface)
                    Spacer(Modifier.height(8.dp))
                    ProgressBar(if (r.pullPercent >= 0) r.pullPercent / 100f else 0f, Modifier.fillMaxWidth(), 4.dp)
                    Spacer(Modifier.height(12.dp))
                } else {
                    if (r.lastResult.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(r.lastResult, fontSize = 12.sp, color = if (r.lastResult.startsWith("接收失败")) s.error else s.primary)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (r.items.isEmpty()) {
                        Text("对方没有可发送的书籍", fontSize = 13.sp, color = s.onSurfaceVariant)
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(r.items, key = { it.edition }) { item ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.title, fontSize = 14.sp, color = s.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${(item.bytes + 1023) / 1024} KB · ${item.units} 单位", fontSize = 11.sp, color = s.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { onPull(item) }) { Text("接收") }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { r.disconnect() }) { Text("重新连接") }
                        Button(onClick = onClose) { Text("关闭") }
                    }
                }
            }
            else -> {
                if (r.phase == "error" && r.message.isNotEmpty()) {
                    Text(r.message, fontSize = 13.sp, color = s.error, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (!desktop) {
                    Button(onClick = { scanning = true }, modifier = Modifier.fillMaxWidth()) { Text("扫码连接") }
                    Spacer(Modifier.height(10.dp))
                } else {
                    Text("让对方先打开「发送」；可点下方发现列表，或用手机扫码后把配对码粘贴到下面。", fontSize = 12.sp, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                }
                if (r.found.isNotEmpty()) {
                    Text("附近的发送端", fontSize = 12.sp, color = s.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 140.dp)) {
                        items(r.found, key = { it.host + ":" + it.port + ":" + it.sid }) { f ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { r.connect(f.uri()) }
                                .padding(vertical = 6.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text((f.name.ifEmpty { "发送端" }) + " · " + f.host, fontSize = 13.sp, color = s.onSurface)
                                    Text("指纹 ${f.shortFp}", fontSize = 11.sp, color = s.onSurfaceVariant)
                                }
                                Text("连接", fontSize = 13.sp, color = s.primary, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    Text(if (desktop) "附近暂未发现发送端（同一局域网，对方先打开「发送」）" else "同一 Wi-Fi 下对方打开「发送」后可扫二维码或在下方看到",
                        fontSize = 12.sp, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(value = pasted, onValueChange = { pasted = it }, singleLine = true,
                    label = { Text("或粘贴配对码") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { r.connect(pasted) }, enabled = pasted.isNotBlank()) { Text("连接") }
                    TextButton(onClick = onClose) { Text("关闭") }
                }
            }
        }
    }
}

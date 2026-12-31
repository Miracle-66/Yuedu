package yuedu.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import yuedu.MigrationPreview
import yuedu.MigrationReport

data class MigrationUi(
    val path: String,
    val onPath: (String) -> Unit,
    val busy: Boolean,
    val preview: MigrationPreview?,
    val report: MigrationReport?,
    val pick: (() -> Unit)?,
    val onPreview: () -> Unit,
    val onExecute: () -> Unit
)

@Composable
fun SettingsScreen(
    prefs: Prefs,
    onPrefs: (Prefs) -> Unit,
    url: String,
    token: String,
    onSaveSync: (String,String) -> Unit,
    device: String,
    busy: Boolean,
    message: String,
    waiting: List<Pair<String, String>>,
    onVerify: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenRules: () -> Unit,
    dir: File,
    books: List<Triple<String, String, String>>,
    version: String,
    mig: MigrationUi,
    modifier: Modifier = Modifier
) {
    val m = LocalMetrics.current
    var diag by remember { mutableStateOf(false) }
    var draftUrl by remember(url){ mutableStateOf(url) }
    var draftToken by remember(token){ mutableStateOf(token) }
    val changed=draftUrl!=url || draftToken!=token
    val root=draftUrl.trim().trimEnd('/')
    val valid=root.isEmpty() && draftUrl.isBlank() || runCatching { yuedu.Endpoint(root,draftToken.trim(),"personal") }.isSuccess
    val theme = ReadTheme.of(prefs.theme)
    val fieldShape = RoundedCornerShape(10.dp)
    val buttonShape = RoundedCornerShape(10.dp)

    Column(
        modifier.fillMaxSize().padding(horizontal = m.screenPad)
            .verticalScroll(rememberScrollState()).padding(bottom = m.pad)
    ) {
        TopBar(title = "设置", subtitle = "阅读偏好只在本机保存")

        SectionCard(title = "阅读默认") {
            TypeControls(prefs, onPrefs)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("深色界面", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = prefs.dark, onCheckedChange = { onPrefs(prefs.copy(dark = it)) })
            }
            TextButton(onClick = {
                onPrefs(defaultPrefs(m.railW.value > 0).copy(url=url, token=token, grid=prefs.grid,
                    favorites=prefs.favorites, sort=prefs.sort, reverse=prefs.reverse, dark=prefs.dark))
            }) { Text("还原阅读默认") }
        }

        SectionCard(title = "TXT 规则", onClick = onOpenRules,
            action = { Text("管理 ›", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp)) }) {
            InlineHelp("分章规则、广告清洗、单书覆盖；保存前先在样章解析，失败保留旧快照。")
        }

        Spacer(Modifier.height(m.gap))
        SectionCard(title = "进度同步") {
            OutlinedTextField(
                value = draftUrl,
                onValueChange = { draftUrl=it },
                singleLine = true,
                shape = fieldShape,
                label = { Text("服务根地址（留空为本地 offline）") },
                modifier = Modifier.fillMaxWidth()
            )
            InlineHelp("不带 /v1；换地址即换同步空间，队列互不合并。")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draftToken,
                onValueChange = { draftToken=it },
                singleLine = true,
                shape = fieldShape,
                label = { Text("令牌（保存在本机）") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("设备名：", style = MaterialTheme.typography.bodySmall)
                Text(device, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(6.dp))
            if(changed) {
                if(!valid) InlineHelp("请填写有效的 HTTPS 根地址和令牌，或清空地址切回本机。")
                Button(enabled=!busy && valid,onClick={
                    val secret=draftToken.trim()
                    if(root!=url || secret!=token) onSaveSync(root,secret)
                    draftUrl=root;draftToken=secret
                }){Text("保存同步配置")}
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !changed && !busy && url.isNotBlank() && token.isNotBlank(), onClick = onVerify, shape = buttonShape) {
                    Text("验证连接")
                }
                Button(enabled = !changed && !busy, onClick = onSyncNow, shape = buttonShape) { Text("同步上次阅读") }
            }
            InlineHelp("验证连接不上传、不改变上次成功时间；只有落盘并确认无待传才算已同步。")
            if (message.isNotEmpty()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (message.contains("失败")) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("待处理列表", style = MaterialTheme.typography.labelMedium)
            if (waiting.isEmpty()) InlineHelp("没有待上传或待处理的进度。")
            waiting.forEach { (title, state) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    StatusBadge(state, if (state == "冲突") BadgeTone.Error else BadgeTone.Warn)
                }
            }
        }

        Spacer(Modifier.height(m.gap))
        SectionCard(
            title = "关于与诊断",
            action = {
                TextButton(onClick = { diag = !diag }) { Text(if (diag) "收起" else "展开") }
            }
        ) {
            Text("版本 $version · 书籍 ${books.size} 本", style = MaterialTheme.typography.bodySmall)
            InlineHelp("界面只保留必要信息，哈希与位置在此查看。")
            if (diag) {
                Spacer(Modifier.height(6.dp))
                Text("库目录：${dir.absolutePath}", style = MaterialTheme.typography.bodySmall)
                books.forEach { (title, edition, detail) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text("$edition · $detail", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("迁移旧库（只读副本）", style = MaterialTheme.typography.titleSmall)
                InlineHelp("只读旧库副本；不搬旧令牌、队列与 revision，也不会自动覆盖云端。")
                OutlinedTextField(
                    value = mig.path,
                    onValueChange = { mig.onPath(it) },
                    singleLine = true,
                    shape = fieldShape,
                    label = { Text("legado.db 副本路径") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mig.pick != null) TextButton(enabled = !mig.busy, onClick = mig.pick) { Text("选择文件") }
                    TextButton(enabled = !mig.busy, onClick = mig.onPreview) { Text("预览") }
                    Button(enabled = !mig.busy && mig.preview != null, onClick = mig.onExecute, shape = buttonShape) { Text("确认迁移") }
                }
                BusyBar(mig.busy)
                mig.preview?.let { pv ->
                    Spacer(Modifier.height(6.dp))
                    pv.books.forEach { b ->
                        Text(
                            "${b.title} · ${b.status}${b.reason?.let { r -> "（$r）" } ?: ""} · 书签${b.bookmarkCount} · 统计${b.statsMs / 1000}秒",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                mig.report?.let { rep ->
                    rep.skipped.forEach { Text("跳过：$it", fontSize = 11.sp) }
                    rep.pending.forEach { Text("待确认：$it", fontSize = 11.sp) }
                }
            }
        }
    }
}

private fun UiMetrics.columnsDefault(): Int = if (railW.value > 0) 2 else 1

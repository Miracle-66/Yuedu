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
    onUrl: (String) -> Unit,
    token: String,
    onToken: (String) -> Unit,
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
    val theme = ReadTheme.of(prefs.theme)

    Column(
        modifier.fillMaxSize().padding(horizontal = m.screenPad)
            .verticalScroll(rememberScrollState()).padding(bottom = m.pad)
    ) {
        TopBar(title = "设置", subtitle = "阅读偏好只在本机保存")

        SectionCard(title = "阅读默认") {
            SliderRow(
                "字号", prefs.fontSize.toFloat(), 12f..32f, valueText = "${prefs.fontSize}",
                onValueChange = { onPrefs(prefs.copy(fontSize = it.toInt())) }
            )
            SliderRow(
                "行距", prefs.lineSpacing, 1.1f..2.4f, valueText = String.format(java.util.Locale.ROOT, "%.2f", prefs.lineSpacing),
                onValueChange = { onPrefs(prefs.copy(lineSpacing = it)) }
            )
            SliderRow(
                "边距", prefs.marginDp.toFloat(), 8f..48f, valueText = "${prefs.marginDp} dp",
                onValueChange = { onPrefs(prefs.copy(marginDp = it.toInt())) }
            )
            Spacer(Modifier.height(8.dp))
            Text("正文主题", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadTheme.values().forEach { t ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(8.dp))
                                .background(t.bg)
                                .border(
                                    if (t == theme) 2.dp else 0.7.dp,
                                    if (t == theme) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onPrefs(prefs.copy(theme = t.name, dark = t.night))
                                }
                        ) {
                            Text(
                                "文",
                                color = t.fg,
                                fontSize = 15.sp,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                        Text(
                            t.label,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChipToggle(
                    if (prefs.columns == 1) "单列" else "双列", prefs.columns == 2,
                    { onPrefs(prefs.copy(columns = if (prefs.columns == 1) 2 else 1)) })
                ChipToggle(
                    if (prefs.scroll) "滚动" else "翻页", prefs.scroll,
                    { onPrefs(prefs.copy(scroll = !prefs.scroll)) })
                ChipToggle("首行缩进", prefs.indent, { onPrefs(prefs.copy(indent = !prefs.indent)) })
                ChipToggle(
                    if (prefs.dark) "深色界面" else "浅色界面", prefs.dark,
                    { onPrefs(prefs.copy(dark = !prefs.dark)) })
            }
            Row {
                TextButton(onClick = {
                    onPrefs(Prefs(url = url, fontSize = 18, lineSpacing = 1.5f, columns = m.columnsDefault(),
                        marginDp = 24, scroll = false, dark = theme.night, indent = true, theme = theme.name,
                        grid = prefs.grid))
                }) { Text("还原默认") }
            }
        }

        SectionCard(title = "TXT 规则", onClick = onOpenRules) {
            InlineHelp("清洗广告、识别章节、单书覆盖；保存前先在样章解析，失败保留旧快照。")
        }

        Spacer(Modifier.height(m.gap))
        SectionCard(title = "进度同步") {
            OutlinedTextField(
                value = url,
                onValueChange = { onUrl(it.trim().trimEnd('/')) },
                singleLine = true,
                label = { Text("服务根地址（留空为本地 offline）") },
                modifier = Modifier.fillMaxWidth()
            )
            InlineHelp("不带 /v1；换地址即换同步空间，队列互不合并。")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = token,
                onValueChange = { onToken(it) },
                singleLine = true,
                label = { Text("令牌（仅内存）") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("设备名：", style = MaterialTheme.typography.bodySmall)
                Text(device, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && url.isNotBlank() && token.isNotBlank(), onClick = onVerify) {
                    Text("验证连接")
                }
                Button(enabled = !busy, onClick = onSyncNow) { Text("立即同步") }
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
                    label = { Text("legado.db 副本路径") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mig.pick != null) TextButton(enabled = !mig.busy, onClick = mig.pick) { Text("选择文件") }
                    TextButton(enabled = !mig.busy, onClick = mig.onPreview) { Text("预览") }
                    Button(enabled = !mig.busy && mig.preview != null, onClick = mig.onExecute) { Text("确认迁移") }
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

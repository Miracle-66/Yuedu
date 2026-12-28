package yuedu.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import yuedu.RuleStore
import yuedu.RawLine

// The rule doc stays JSON-owned by core; this screen only edits the same text through cards.
private val pretty = GsonBuilder().setPrettyPrinting().create()
private val plain = GsonBuilder().create()

private fun parseArray(json: String): JsonArray? = runCatching {
    plain.fromJson(json, JsonObject::class.java)?.getAsJsonArray("rules")
}.getOrNull()

private fun render(json: String, arr: JsonArray): String {
    val obj = runCatching { plain.fromJson(json, JsonObject::class.java) }.getOrNull() ?: JsonObject()
    obj.add("rules", arr)
    if (!obj.has("version")) obj.addProperty("version", 1)
    return pretty.toJson(obj)
}

private fun renumber(arr: JsonArray) {
    arr.forEachIndexed { i, el ->
        if (el is JsonObject) el.addProperty("order", (i + 1) * 10)
    }
}

private fun JsonObject.str(key: String): String? =
    if (has(key) && !get(key).isJsonNull) runCatching { get(key).asString }.getOrNull() else null

@Composable
fun RulesScreen(
    store: RuleStore,
    editionId: String?,
    sample: List<RawLine>,
    message: String,
    onMessage: (String) -> Unit,
    onCommit: (json: String, perBook: Boolean) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val m = LocalMetrics.current
    var text by remember(editionId) {
        mutableStateOf(store.export(editionId) ?: store.export() ?: RuleStore.DEFAULT)
    }
    var perBook by remember(editionId) { mutableStateOf(editionId != null) }
    var preview by remember { mutableStateOf<yuedu.RulePreview?>(null) }
    var showJson by remember { mutableStateOf(false) }
    val arr = parseArray(text)

    fun write(next: JsonArray) {
        text = render(text, next)
        preview = null
    }

    Column(
        modifier.fillMaxSize().padding(horizontal = m.screenPad)
            .verticalScroll(rememberScrollState()).padding(bottom = m.pad)
    ) {
        TopBar(
            title = "TXT 规则",
            subtitle = if (perBook && editionId != null) "本书覆盖" else "全局规则",
            onBack = onBack,
            actions = {
                if (editionId != null)
                    ChipToggle(if (perBook) "单书覆盖" else "全局", perBook, { perBook = !perBook })
            }
        )
        if (message.isNotEmpty()) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = if (message.contains("失败")) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (arr == null) {
            SectionCard(title = "规则 JSON 无法解析") {
                InlineHelp("修复前请保留旧快照；下方可直接编辑原文。")
            }
            showJson = true
        } else {
            SectionCard(title = "规则 ${arr.size()} 条", action = {
                TextButton(onClick = {
                    val next = JsonArray()
                    arr.forEach { next.add(it) }
                    val add = JsonObject()
                    add.addProperty("id", "new-${arr.size() + 1}")
                    add.addProperty("kind", "body")
                    add.addProperty("enabled", false)
                    add.addProperty("order", (arr.size() + 1) * 10)
                    add.addProperty("literal", true)
                    add.addProperty("pattern", "要隐藏的文本")
                    add.addProperty("replacement", "")
                    next.add(add)
                    write(next)
                }) { Text("新增") }
            }) {
                if (arr.size() == 0) InlineHelp("空数组代表按原文显示。")
                arr.forEachIndexed { i, el ->
                    if (el !is JsonObject) return@forEachIndexed
                    val id = el.str("id") ?: "规则 ${i + 1}"
                    val hit = preview?.hits?.firstOrNull { it.id == id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(id, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusBadge(el.str("kind") ?: "body", BadgeTone.Neutral)
                                if (el.str("book") != null) StatusBadge("单书", BadgeTone.Accent)
                                if (el.get("literal")?.asBoolean == true) StatusBadge("字面", BadgeTone.Muted)
                                if (hit != null) StatusBadge("命中 ${hit.hits}", BadgeTone.Warn)
                            }
                            Text(
                                el.str("pattern") ?: "",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (hit != null) {
                                Text("前：" + hit.before.take(48), fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text("后：" + hit.after.take(48), fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Switch(
                            checked = el.get("enabled")?.asBoolean ?: true,
                            onCheckedChange = { on ->
                                val next = JsonArray()
                                arr.forEach { next.add(it) }
                                next[i].asJsonObject.addProperty("enabled", on)
                                write(next)
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = i > 0,
                            onClick = {
                                val next = JsonArray()
                                arr.forEach { next.add(it) }
                                val a = next[i - 1]
                                next.set(i - 1, next[i])
                                next.set(i, a)
                                renumber(next)
                                write(next)
                            }
                        ) { Text("上移") }
                        TextButton(
                            enabled = i < arr.size() - 1,
                            onClick = {
                                val next = JsonArray()
                                arr.forEach { next.add(it) }
                                val a = next[i]
                                next.set(i, next[i + 1])
                                next.set(i + 1, a)
                                renumber(next)
                                write(next)
                            }
                        ) { Text("下移") }
                        TextButton(onClick = {
                            val next = JsonArray()
                            arr.forEachIndexed { j, e -> if (j != i) next.add(e) }
                            renumber(next)
                            write(next)
                        }) { Text("删除") }
                    }
                    if (i < arr.size() - 1)
                        androidx.compose.material3.HorizontalDivider(
                            thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant
                        )
                }
            }
        }
        Spacer(Modifier.height(m.gap))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                runCatching { preview = store.preview(text, sample, editionId ?: "") }
                    .onFailure { onMessage("解析失败：${it.message}") }
            }) { Text("预览样章") }
            Button(onClick = {
                runCatching {
                    onCommit(text, perBook)
                    preview = null
                }.onFailure { onMessage("保存失败：${it.message}") }
            }) { Text("保存") }
            TextButton(onClick = { showJson = !showJson }) {
                Text(if (showJson) "收起 JSON" else "高级 JSON")
            }
        }
        InlineHelp("保存前先在样章解析；失败保留旧快照。目录规则只重建派生目录，不改版本身份。")
        preview?.let { pv ->
            Spacer(Modifier.height(m.gap))
            SectionCard(title = "样章命中") {
                Text(
                    "样章 ${pv.sampleLines} 行，命中 ${pv.hits.size} 条规则",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (showJson) {
            Spacer(Modifier.height(m.gap))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; preview = null },
                modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                shape = RoundedCornerShape(m.radiusCard),
                label = { Text("规则 JSON") }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { text = RuleStore.DEFAULT }) { Text("载入内置默认") }
            }
        }
    }
}

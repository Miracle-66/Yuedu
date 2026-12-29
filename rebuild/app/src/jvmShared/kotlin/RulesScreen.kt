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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import yuedu.RawLine
import yuedu.RuleHit
import yuedu.RuleStore

internal data class RuleDraft(
    val id: String,
    val kind: String,
    val pattern: String,
    val replacement: String,
    val literal: Boolean
)

// Pure JSON-doc edits behind the rule cards; the screen only validates and commits the text.
internal object RuleDoc {
    private val pretty = GsonBuilder().setPrettyPrinting().create()
    private val plain = GsonBuilder().create()
    const val CHAPTER_PATTERN = "^[　 \\t]*第[零〇一二三四五六七八九十百千万两0-9]+[章节卷回篇].{0,36}$"
    const val TITLE_PATTERN = "^[　 \\t]+"
    const val BODY_PATTERN = "要隐藏的文本"

    fun parse(json: String): JsonArray? = runCatching {
        plain.fromJson(json, JsonObject::class.java)?.getAsJsonArray("rules")
    }.getOrNull()

    fun render(json: String, arr: JsonArray): String {
        val obj = runCatching { plain.fromJson(json, JsonObject::class.java) }.getOrNull() ?: JsonObject()
        obj.add("rules", arr)
        if (!obj.has("version")) obj.addProperty("version", 1)
        return pretty.toJson(obj)
    }

    fun renumber(arr: JsonArray) {
        arr.forEachIndexed { i, el ->
            if (el is JsonObject) el.addProperty("order", (i + 1) * 10)
        }
    }

    fun isChapter(el: Any?): Boolean = el is JsonObject && el.str("kind") == "chapter"

    fun copyArray(arr: JsonArray): JsonArray {
        val next = JsonArray()
        arr.forEach { next.add(it) }
        return next
    }

    // index < 0 appends a new rule (renumbered); otherwise replaces the rule at index.
    fun upsert(json: String, index: Int, draft: RuleDraft): String? {
        val base = parse(json) ?: return null
        val next = copyArray(base)
        val old = if (index in 0 until base.size()) base.get(index) as? JsonObject else null
        val obj = JsonObject()
        obj.addProperty("id", draft.id.trim())
        obj.addProperty("kind", draft.kind)
        obj.addProperty("enabled", old?.get("enabled")?.asBoolean ?: true)
        obj.addProperty("order", old?.get("order")?.asInt ?: (base.size() + 1) * 10)
        if (draft.literal) obj.addProperty("literal", true)
        obj.addProperty("pattern", draft.pattern)
        if (draft.kind != "chapter" && draft.replacement.isNotEmpty()) obj.addProperty("replacement", draft.replacement)
        old?.str("book")?.let { obj.addProperty("book", it) }
        if (old == null) {
            next.add(obj)
            renumber(next)
        } else {
            next.set(index, obj)
        }
        return render(json, next)
    }

    // Swaps the rule with its neighbour inside the same group (chapter rules / display rules).
    fun move(json: String, index: Int, dir: Int, chapter: Boolean): String? {
        val base = parse(json) ?: return null
        if (index !in 0 until base.size()) return null
        val idxs = (0 until base.size()).filter { isChapter(base[it]) == chapter }
        val pos = idxs.indexOf(index)
        if (pos < 0) return null
        val other = idxs.getOrNull(pos + dir) ?: return null
        val next = copyArray(base)
        val a = next[index]
        next.set(index, next[other])
        next.set(other, a)
        renumber(next)
        return render(json, next)
    }

    fun remove(json: String, index: Int): String? {
        val base = parse(json) ?: return null
        if (index !in 0 until base.size()) return null
        val out = JsonArray()
        (0 until base.size()).forEach { j -> if (j != index) out.add(base[j]) }
        renumber(out)
        return render(json, out)
    }
}

private fun JsonObject.str(key: String): String? =
    if (has(key) && !get(key).isJsonNull) runCatching { get(key).asString }.getOrNull() else null

private fun kindLabel(kind: String) = when (kind) {
    "chapter" -> "分章"
    "title" -> "标题"
    else -> "正文"
}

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
    val s = MaterialTheme.colorScheme
    var text by remember(editionId) {
        mutableStateOf(store.export(editionId) ?: store.export() ?: RuleStore.DEFAULT)
    }
    var perBook by remember(editionId) { mutableStateOf(editionId != null) }
    var preview by remember { mutableStateOf<yuedu.RulePreview?>(null) }
    var showJson by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(-1) }
    var adding by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf<String?>(null) }
    val arr = RuleDoc.parse(text)

    fun write(next: JsonArray) {
        text = RuleDoc.render(text, next)
        preview = null
    }

    // Validates a candidate snapshot before it replaces the editable text; null = ok.
    fun commitJson(json: String?): String? {
        if (json == null) return "规则 JSON 无法解析"
        val err = runCatching { store.parse(json) }.exceptionOrNull()
        if (err != null) return "规则无效：${err.message ?: err.javaClass.simpleName}"
        text = json
        preview = null
        return null
    }

    Column(
        modifier.fillMaxSize().padding(horizontal = m.screenPad)
            .verticalScroll(rememberScrollState()).padding(bottom = m.pad)
    ) {
        TopBar(
            title = "TXT 规则",
            subtitle = if (perBook && editionId != null) "本书覆盖 · 仅本机" else "全局规则 · 仅本机",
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
                color = if (message.contains("失败")) s.error else s.onSurfaceVariant
            )
        }
        InlineHelp("分章规则命中行作为目录章节标题；显示规则清洗标题和正文。保存前先在样章解析，失败保留旧快照。")
        if (arr == null) {
            Spacer(Modifier.height(m.gap))
            SectionCard(title = "规则 JSON 无法解析") {
                InlineHelp("修复前请保留旧快照；下方可直接编辑原文。")
            }
            showJson = true
        } else {
            val chapterIdx = (0 until arr.size()).filter { RuleDoc.isChapter(arr[it]) }
            val displayIdx = (0 until arr.size()).filter { !RuleDoc.isChapter(arr[it]) }
            val hits = preview?.hits?.associateBy { it.id } ?: emptyMap()

            Spacer(Modifier.height(m.gap))
            SectionCard(
                title = "分章规则 ${chapterIdx.size} 条",
                action = { TextButton(onClick = { dialogError = null; adding = "chapter" }) { Text("＋ 新增") } }
            ) {
                if (chapterIdx.isEmpty()) InlineHelp("没有分章规则：目录为空，正文按原文显示。")
                chapterIdx.forEachIndexed { n, i ->
                    if (n > 0) HorizontalDivider(color = s.outlineVariant.copy(alpha = .6f))
                    val el = arr[i] as JsonObject
                    RuleRow(
                        el = el, order = n, total = chapterIdx.size, hit = hits[el.str("id")],
                        onToggle = { on ->
                            val next = RuleDoc.copyArray(arr)
                            next[i].asJsonObject.addProperty("enabled", on)
                            write(next)
                        },
                        onEdit = { dialogError = null; editing = i },
                        onMoveUp = { commitJson(RuleDoc.move(text, i, -1, true))?.let(onMessage) },
                        onMoveDown = { commitJson(RuleDoc.move(text, i, 1, true))?.let(onMessage) },
                        onDelete = { commitJson(RuleDoc.remove(text, i))?.let(onMessage) }
                    )
                }
            }

            Spacer(Modifier.height(m.gap))
            SectionCard(
                title = "显示规则 ${displayIdx.size} 条",
                action = { TextButton(onClick = { dialogError = null; adding = "body" }) { Text("＋ 新增") } }
            ) {
                if (displayIdx.isEmpty()) InlineHelp("没有显示规则：不加删改，按原文显示。")
                displayIdx.forEachIndexed { n, i ->
                    if (n > 0) HorizontalDivider(color = s.outlineVariant.copy(alpha = .6f))
                    val el = arr[i] as JsonObject
                    RuleRow(
                        el = el, order = n, total = displayIdx.size, hit = hits[el.str("id")],
                        onToggle = { on ->
                            val next = RuleDoc.copyArray(arr)
                            next[i].asJsonObject.addProperty("enabled", on)
                            write(next)
                        },
                        onEdit = { dialogError = null; editing = i },
                        onMoveUp = { commitJson(RuleDoc.move(text, i, -1, false))?.let(onMessage) },
                        onMoveDown = { commitJson(RuleDoc.move(text, i, 1, false))?.let(onMessage) },
                        onDelete = { commitJson(RuleDoc.remove(text, i))?.let(onMessage) }
                    )
                }
            }
        }
        Spacer(Modifier.height(m.gap))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(shape = RoundedCornerShape(10.dp), onClick = {
                runCatching { preview = store.preview(text, sample, editionId ?: "") }
                    .onFailure { onMessage("解析失败：${it.message}") }
            }) { Text("预览样章") }
            Button(shape = RoundedCornerShape(10.dp), onClick = {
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
                pv.hits.forEach { h ->
                    Text("${h.id}（${kindLabel(h.kind)}）命中 ${h.hits} 次", fontSize = 12.sp,
                        color = s.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        if (showJson) {
            Spacer(Modifier.height(m.gap))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; preview = null },
                modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                shape = RoundedCornerShape(m.radiusCard),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                label = { Text("规则 JSON") }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { text = RuleStore.DEFAULT; preview = null }) { Text("载入内置默认") }
            }
        }
    }

    if (arr != null && editing >= 0 && editing < arr.size()) {
        val el = arr[editing] as JsonObject
        RuleEditorDialog(
            isNew = false,
            initial = RuleDraft(
                id = el.str("id") ?: "",
                kind = el.str("kind") ?: "body",
                pattern = el.str("pattern") ?: "",
                replacement = el.str("replacement") ?: "",
                literal = el.get("literal")?.asBoolean == true
            ),
            error = dialogError,
            onDismiss = { editing = -1; dialogError = null },
            onConfirm = { draft ->
                val err = commitJson(RuleDoc.upsert(text, editing, draft))
                if (err == null) { editing = -1; dialogError = null } else dialogError = err
            }
        )
    }
    if (arr != null && adding != "") {
        val k = adding
        var n = 1
        while (arr.any { (it as? JsonObject)?.str("id") == "$k-$n" }) n++
        RuleEditorDialog(
            isNew = true,
            initial = RuleDraft(
                "$k-$n", k,
                when (k) { "chapter" -> RuleDoc.CHAPTER_PATTERN; "title" -> RuleDoc.TITLE_PATTERN; else -> RuleDoc.BODY_PATTERN },
                "", k == "body"
            ),
            error = dialogError,
            onDismiss = { adding = ""; dialogError = null },
            onConfirm = { draft ->
                val err = commitJson(RuleDoc.upsert(text, -1, draft))
                if (err == null) { adding = ""; dialogError = null } else dialogError = err
            }
        )
    }
}

@Composable
private fun RuleRow(
    el: JsonObject,
    order: Int,
    total: Int,
    hit: RuleHit?,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    val s = MaterialTheme.colorScheme
    val kind = el.str("kind") ?: "body"
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        el.str("id") ?: "规则 ${order + 1}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StatusBadge(kindLabel(kind), if (kind == "chapter") BadgeTone.Accent else BadgeTone.Neutral)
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
                    color = s.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp)
                )
                val rep = el.str("replacement")
                if (!rep.isNullOrEmpty()) {
                    Text("→ ${rep.take(40)}", fontSize = 11.sp, color = s.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (hit != null) {
                    Text("前：" + hit.before.take(48), fontSize = 11.sp, color = s.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("后：" + hit.after.take(48), fontSize = 11.sp, color = s.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Switch(checked = el.get("enabled")?.asBoolean ?: true, onCheckedChange = onToggle)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onEdit) { Text("编辑") }
            TextButton(enabled = order > 0, onClick = onMoveUp) { Text("上移") }
            TextButton(enabled = order < total - 1, onClick = onMoveDown) { Text("下移") }
            TextButton(onClick = onDelete) { Text("删除") }
        }
    }
}

@Composable
private fun RuleEditorDialog(
    isNew: Boolean,
    initial: RuleDraft,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (RuleDraft) -> Unit
) {
    val s = MaterialTheme.colorScheme
    var id by remember(initial) { mutableStateOf(initial.id) }
    var kind by remember(initial) { mutableStateOf(initial.kind) }
    var pattern by remember(initial) { mutableStateOf(initial.pattern) }
    var replacement by remember(initial) { mutableStateOf(initial.replacement) }
    var literal by remember(initial) { mutableStateOf(initial.literal) }
    val fieldShape = RoundedCornerShape(10.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "新增规则" else "编辑规则") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("chapter" to "分章", "title" to "标题", "body" to "正文").forEach { (k, label) ->
                        ChipToggle(label, kind == k, {
                            if (kind != k) {
                                kind = k
                                if (pattern.isBlank() || pattern == RuleDoc.CHAPTER_PATTERN ||
                                    pattern == RuleDoc.TITLE_PATTERN || pattern == RuleDoc.BODY_PATTERN
                                ) {
                                    pattern = when (k) {
                                        "chapter" -> RuleDoc.CHAPTER_PATTERN
                                        "title" -> RuleDoc.TITLE_PATTERN
                                        else -> RuleDoc.BODY_PATTERN
                                    }
                                    if (k == "body") literal = true
                                }
                            }
                        })
                    }
                }
                OutlinedTextField(
                    value = id, onValueChange = { id = it }, singleLine = true, shape = fieldShape,
                    label = { Text("名称（唯一 id）") }, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pattern, onValueChange = { pattern = it }, shape = fieldShape,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    label = { Text(if (kind == "chapter") "分章正则（整行匹配）" else "正则 pattern") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (kind != "chapter") {
                    OutlinedTextField(
                        value = replacement, onValueChange = { replacement = it }, singleLine = true, shape = fieldShape,
                        label = { Text("替换为（可空）") }, modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("按字面匹配（不解析正则）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = literal, onCheckedChange = { literal = it })
                    }
                }
                if (kind == "chapter") {
                    InlineHelp("命中整行的行会被当作章节标题（不修改文字）。")
                }
                if (error != null) Text(error, color = s.error, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(RuleDraft(id = id, kind = kind, pattern = pattern, replacement = replacement, literal = literal))
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

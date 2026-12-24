package com.neon16.gx.game

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neon16.gx.data.GameSystem
import com.neon16.gx.data.MDir
import com.neon16.gx.data.Macro
import com.neon16.gx.data.MacroStep
import com.neon16.gx.data.MkLayout
import com.neon16.gx.data.Umk3Presets
import com.neon16.gx.ui.Neon

/** What the move-button panel needs from the game screen. */
interface MacroHost {
    val system: GameSystem
    val sixButtons: Boolean
    /** Buttons of this console's pad: label -> RetroPad key code. */
    val padKeys: List<Pair<String, Int>>
    fun test(m: Macro)
    fun startRecording()
    fun startBind(onKey: (Int) -> Unit)
    fun bindName(keyCode: Int): String
    fun save(list: List<Macro>)
    fun close()
    // Automatic facing
    val facing: com.neon16.gx.data.FacingProfile
    fun startFacingLearn()
    fun setAutoFacing(on: Boolean)
    fun setFlipKey(keyCode: Int)
}

private sealed class Page {
    object List : Page()
    object Presets : Page()
    data class Edit(val original: Macro?, val draft: Macro) : Page()
}

private val HOLD_CHOICES = listOf(17, 34, 50, 84, 150, 300, 500, 1000, 2000, 3000, 4000)

@Composable
fun MacroPanel(
    host: MacroHost, macros: List<Macro>, recorded: Macro?, onRecordedUsed: () -> Unit,
    active: String, onActive: (String) -> Unit, modifier: Modifier = Modifier,
) {
    var list by remember { mutableStateOf(macros) }
    var page by remember { mutableStateOf<Page>(Page.List) }
    LaunchedEffect(recorded) {
        if (recorded != null) { page = Page.Edit(null, recorded); onRecordedUsed() }
    }
    fun store(l: List<Macro>) { list = l; host.save(l) }

    Column(
        modifier.fillMaxHeight().widthIn(max = 440.dp).clip(RoundedCornerShape(18.dp))
            .background(Neon.Surface.copy(alpha = 0.96f)).border(1.5.dp, Neon.Magenta, RoundedCornerShape(18.dp))
            // Touches on the panel must not reach the game's touch buttons underneath.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final).changes.forEach { it.consume() } } }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (val p = page) {
            Page.List -> ListPage(host, list, active, onActive,
                onNew = { page = Page.Edit(null, Macro(name = "حركة ${list.count { it.fighter == active } + 1}", steps = emptyList(), fighter = active)) },
                onDeleteFighter = { f -> store(list.filterNot { it.fighter == f }); onActive("") },
                onEdit = { page = Page.Edit(it, it) },
                onDelete = { m -> store(list.filterNot { it.id == m.id }) },
                onPresets = { page = Page.Presets })
            Page.Presets -> PresetsPage(host, list, active, onBack = { page = Page.List }) { added, fighter ->
                store(list + added); onActive(fighter); page = Page.List
            }
            is Page.Edit -> EditPage(host, p.draft, isNew = p.original == null,
                onChange = { page = p.copy(draft = it) },
                onCancel = { page = Page.List },
                onSave = { m ->
                    store(if (list.any { it.id == m.id }) list.map { if (it.id == m.id) m else it } else list + m)
                    page = Page.List
                })
        }
    }
}

@Composable
private fun Header(title: String, onClose: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Neon.Magenta, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (onClose != null) TextButton(onClose) { Text("إغلاق", color = Neon.TextDim) }
    }
}

@Composable
private fun ColumnScope.ListPage(
    host: MacroHost, all: List<Macro>, active: String, onActive: (String) -> Unit,
    onDeleteFighter: (String) -> Unit,
    onNew: () -> Unit, onEdit: (Macro) -> Unit, onDelete: (Macro) -> Unit, onPresets: () -> Unit,
) {
    var confirm by remember { mutableStateOf<Macro?>(null) }
    var confirmFighter by remember { mutableStateOf(false) }
    val list = all.filter { it.fighter == active }
    val fighters = (listOf("") + all.map { it.fighter } + active).distinct()
    Header("أزرار الحركات", host::close)
    Text("كل زر يسوي حركة كاملة بضغطة وحدة. زر ⇄ على الشاشة يقلب الاتجاه لما شخصيتك تصير يمين الخصم.",
        color = Neon.TextDim, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onNew, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) { Text("＋ زر جديد", color = Neon.Bg, fontWeight = FontWeight.Bold) }
        Button(host::startRecording, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B3B))) { Text("⏺ تسجيل حركة", color = Color.White) }
        OutlinedButton(onPresets) { Text("📋 حركات MK3 جاهزة", color = Neon.Magenta) }
    }
    // Every fighter keeps its own buttons; only the chosen one's show on screen.
    Text("👤 الشخصية (أزرارها بس تطلع على الشاشة):", color = Neon.TextDim, fontSize = 11.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fighters.forEach { f ->
            val n = all.count { it.fighter == f }
            Chip((if (f.isEmpty()) "عام" else f) + " ($n)", f == active) { onActive(f) }
        }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FacingCard(host)
        if (list.isEmpty()) Text(
            if (active.isEmpty()) "ما عندك أزرار عامة. اختار «📋 حركات MK3 جاهزة» وحدد شخصية." else "ما عندك أزرار لـ $active بعد.",
            color = Neon.TextDim, modifier = Modifier.padding(8.dp))
        list.forEach { m ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Neon.SurfaceHi).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(m.name, color = Neon.Text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(summary(host, m.steps).take(60) + (if (m.bindKey >= 0) "  •  🎮 ${host.bindName(m.bindKey)}" else ""),
                        color = Neon.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton({ host.test(m) }) { Text("▶", color = Neon.Cyan, fontSize = 18.sp) }
                TextButton({ onEdit(m) }) { Text("تعديل", color = Neon.Cyan) }
                TextButton({ confirm = m }) { Text("حذف", color = Neon.TextDim) }
            }
        }
    }
    if (active.isNotEmpty() && list.isNotEmpty())
        TextButton({ confirmFighter = true }) { Text("🗑 حذف كل أزرار $active", color = Neon.TextDim, fontSize = 12.sp) }
    if (confirmFighter) AlertDialog(
        onDismissRequest = { confirmFighter = false }, containerColor = Neon.SurfaceHi,
        text = { Text("تحذف كل أزرار $active (${list.size})؟", color = Neon.Text) },
        confirmButton = { TextButton({ onDeleteFighter(active); confirmFighter = false }) { Text("حذف", color = Neon.Magenta) } },
        dismissButton = { TextButton({ confirmFighter = false }) { Text("إلغاء", color = Neon.TextDim) } },
    )
    confirm?.let { m ->
        AlertDialog(
            onDismissRequest = { confirm = null }, containerColor = Neon.SurfaceHi,
            text = { Text("تحذف زر «${m.name}»؟", color = Neon.Text) },
            confirmButton = { TextButton({ onDelete(m); confirm = null }) { Text("حذف", color = Neon.Magenta) } },
            dismissButton = { TextButton({ confirm = null }) { Text("إلغاء", color = Neon.TextDim) } },
        )
    }
}

@Composable
private fun FacingCard(host: MacroHost) {
    val f = host.facing
    var binding by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Neon.SurfaceHi)
            .border(1.dp, Neon.Cyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🤖 الاتجاه التلقائي", color = Neon.Cyan, fontWeight = FontWeight.Bold)
                Text(
                    if (f.learned) "متعلّم لهاي اللعبة — يقلب ⇄ بروحه" else "علّمه مرة وحدة لهاي اللعبة، وبعدها يقلب ⇄ بروحه",
                    color = Neon.TextDim, fontSize = 11.sp,
                )
            }
            if (f.learned) Switch(checked = f.auto, onCheckedChange = { host.setAutoFacing(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = Neon.Cyan))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ host.startFacingLearn() }) {
                Text(if (f.learned) "🎓 إعادة التعليم" else "🎓 تعليم الاتجاه", color = Neon.Cyan)
            }
            OutlinedButton({ binding = true; host.startBind { k -> binding = false; host.setFlipKey(k) } }) {
                Text(
                    when {
                        binding -> "اضغط زر باليد…"
                        f.flipKey >= 0 -> "🎮 ⇄ = ${host.bindName(f.flipKey)}"
                        else -> "🎮 ربط ⇄ بزر اليد"
                    },
                    color = Neon.Magenta,
                )
            }
            if (f.flipKey >= 0) TextButton({ host.setFlipKey(-1) }) { Text("إلغاء الربط", color = Neon.TextDim) }
        }
    }
}

/** "↓ ↘ → +A" style text for a list of steps. */
private fun summary(host: MacroHost, steps: List<MacroStep>): String = steps.joinToString("  ") { stepText(host, it) }

private fun stepText(host: MacroHost, s: MacroStep): String {
    val d = s.dirs
    val arrow = when {
        MDir.UP in d && MDir.FORWARD in d -> "↗"
        MDir.UP in d && MDir.BACK in d -> "↖"
        MDir.DOWN in d && MDir.FORWARD in d -> "↘"
        MDir.DOWN in d && MDir.BACK in d -> "↙"
        MDir.UP in d -> "↑"
        MDir.DOWN in d -> "↓"
        MDir.FORWARD in d -> "→"
        MDir.BACK in d -> "←"
        else -> ""
    }
    fun label(k: Int) = host.padKeys.firstOrNull { it.second == k }?.first ?: "?"
    val keys = s.taps.map(::label) + s.held.map { "📌" + label(it) }
    return (listOf(arrow).filter { it.isNotEmpty() } + keys).joinToString("+").ifEmpty { "·" }
}

private fun msLabel(ms: Int) = if (ms >= 1000) "${"%.1f".format(ms / 1000f)}ث" else "${ms}ms"

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.EditPage(
    host: MacroHost, draft: Macro, isNew: Boolean,
    onChange: (Macro) -> Unit, onCancel: () -> Unit, onSave: (Macro) -> Unit,
) {
    var dirs by remember { mutableStateOf(setOf<MDir>()) }
    var taps by remember { mutableStateOf(setOf<Int>()) }
    var held by remember { mutableStateOf(setOf<Int>()) }
    var holdMs by remember { mutableIntStateOf(MacroStep.DEFAULT_HOLD) }
    var binding by remember { mutableStateOf(false) }

    Header(if (isNew) "زر جديد" else "تعديل الزر", null)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(draft.name, { onChange(draft.copy(name = it.take(24))) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("اسم الزر (يطلع على الشاشة)") })

        Text("السرعة", color = Neon.Cyan, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("بطيء" to 0.75f, "عادي" to 1f, "سريع" to 1.35f).forEach { (l, v) ->
                Chip(l, draft.speed == v) { onChange(draft.copy(speed = v)) }
            }
        }

        Text("الخطوات (${draft.steps.size})", color = Neon.Cyan, fontSize = 13.sp)
        if (draft.steps.isEmpty()) Text("ضيف أول خطوة من الأسفل، أو سجّل الحركة.", color = Neon.TextDim, fontSize = 12.sp)
        draft.steps.forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Neon.SurfaceHi).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", color = Neon.TextDim, fontSize = 12.sp, modifier = Modifier.width(22.dp))
                Text(stepText(host, s), color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                // Tap the time to cycle through durations.
                TextButton({
                    val nextMs = HOLD_CHOICES.firstOrNull { it > s.holdMs } ?: HOLD_CHOICES.first()
                    onChange(draft.copy(steps = draft.steps.toMutableList().also { it[i] = s.copy(holdMs = nextMs) }))
                }) { Text("⏱" + msLabel(s.holdMs), color = Neon.Cyan, fontSize = 12.sp) }
                if (i > 0) TextButton({
                    onChange(draft.copy(steps = draft.steps.toMutableList().also { val t = it[i]; it[i] = it[i - 1]; it[i - 1] = t }))
                }) { Text("↑", color = Neon.TextDim) }
                TextButton({ onChange(draft.copy(steps = draft.steps.filterIndexed { j, _ -> j != i })) }) { Text("✕", color = Neon.Magenta) }
            }
        }

        // ---- step builder ----
        Text("خطوة جديدة", color = Neon.Cyan, fontSize = 13.sp)
        Text("الاتجاهات محسوبة وانت متجه لليمين (→ = لقدّام). الزر: ضغطة = ضغط عادي، ضغطة مطولة = 📌 مسكة مستمرة.",
            color = Neon.TextDim, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val grid = listOf(
                    listOf(setOf(MDir.UP, MDir.BACK) to "↖", setOf(MDir.UP) to "↑", setOf(MDir.UP, MDir.FORWARD) to "↗"),
                    listOf(setOf(MDir.BACK) to "←", emptySet<MDir>() to "·", setOf(MDir.FORWARD) to "→"),
                    listOf(setOf(MDir.DOWN, MDir.BACK) to "↙", setOf(MDir.DOWN) to "↓", setOf(MDir.DOWN, MDir.FORWARD) to "↘"),
                )
                grid.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { (set, label) ->
                            val on = dirs == set && set.isNotEmpty()
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (on) Neon.Cyan else Neon.SurfaceHi)
                                .combinedClickable(onClick = { dirs = if (on) emptySet() else set }),
                                contentAlignment = Alignment.Center) {
                                Text(label, color = if (on) Neon.Bg else Neon.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                host.padKeys.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { (label, code) ->
                            val isTap = code in taps; val isHeld = code in held
                            Box(Modifier.height(38.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(19.dp))
                                .background(when { isHeld -> Neon.Magenta; isTap -> Neon.Cyan; else -> Neon.SurfaceHi })
                                .combinedClickable(
                                    onClick = { if (isHeld) held = held - code else taps = if (isTap) taps - code else taps + code },
                                    onLongClick = { taps = taps - code; held = if (isHeld) held - code else held + code },
                                ).padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center) {
                                Text((if (isHeld) "📌" else "") + label, color = if (isTap || isHeld) Neon.Bg else Neon.Text,
                                    fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                TextButton({ holdMs = HOLD_CHOICES.firstOrNull { it > holdMs } ?: HOLD_CHOICES.first() }) {
                    Text("مدة الضغط: ${msLabel(holdMs)}", color = Neon.Cyan, fontSize = 12.sp)
                }
            }
        }
        Button(
            enabled = dirs.isNotEmpty() || taps.isNotEmpty() || held.isNotEmpty(),
            onClick = {
                onChange(draft.copy(steps = draft.steps + MacroStep(dirs, taps, held, holdMs)))
                dirs = emptySet(); taps = emptySet()   // keep 📌 held buttons for the next step
            },
            colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
        ) { Text("＋ إضافة الخطوة", color = Neon.Bg, fontWeight = FontWeight.Bold) }

        // ---- gamepad binding ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🎮 يد التحكم: " + when {
                binding -> "اضغط أي زر بيد التحكم…"
                draft.bindKey >= 0 -> host.bindName(draft.bindKey)
                else -> "غير مربوط"
            }, color = Neon.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (draft.bindKey >= 0 && !binding) TextButton({ onChange(draft.copy(bindKey = -1)) }) { Text("إزالة", color = Neon.TextDim) }
            TextButton({
                binding = true
                host.startBind { code -> binding = false; onChange(draft.copy(bindKey = code)) }
            }) { Text("ربط", color = Neon.Cyan) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ host.test(draft) }, enabled = draft.steps.isNotEmpty()) { Text("▶ تجربة", color = Neon.Cyan) }
        Button({ onSave(draft.copy(name = draft.name.ifBlank { "حركة" })) }, enabled = draft.steps.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Neon.Magenta)) { Text("حفظ", color = Color.White, fontWeight = FontWeight.Bold) }
        TextButton(onCancel) { Text("إلغاء", color = Neon.TextDim) }
    }
}

@Composable
private fun ColumnScope.PresetsPage(
    host: MacroHost, existing: List<Macro>, active: String,
    onBack: () -> Unit, onAdd: (List<Macro>, String) -> Unit,
) {
    var fighter by remember { mutableStateOf(Umk3Presets.fighters.firstOrNull { it.name == active } ?: Umk3Presets.fighters.first()) }
    val checked = remember(fighter) { mutableStateMapOf<String, Boolean>() }
    val have = existing.filter { it.fighter == fighter.name }.map { it.name }.toSet()
    Header("حركات Ultimate MK3 جاهزة", null)
    Text(MkLayout.describe(host.system), color = Neon.TextDim, fontSize = 11.sp)
    if (host.system.isMegaDrive && !host.sixButtons)
        Text("⚠ فعّل «يد سيجا 6 أزرار» من الإعدادات، واختار يد 6 أزرار من خيارات اللعبة نفسها.", color = Neon.Magenta, fontSize = 11.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Umk3Presets.fighters.forEach { f -> Chip(f.name, f == fighter) { fighter = f } }
    }
    Text("أشّر على الحركات اللي تريدها أزرار على الشاشة (أي عدد):", color = Neon.TextDim, fontSize = 11.sp)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        fighter.moves.groupBy { it.cat }.forEach { (cat, moves) ->
            val free = moves.filter { it.name !in have }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(cat.label, color = Neon.Magenta, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (free.isNotEmpty()) {
                    val all = free.all { checked[it.name] == true }
                    TextButton({ free.forEach { checked[it.name] = !all } }) { Text(if (all) "إلغاء الكل" else "الكل", color = Neon.Cyan, fontSize = 12.sp) }
                }
            }
            moves.forEach { mv ->
                val added = mv.name in have
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(added || checked[mv.name] == true, { checked[mv.name] = it }, enabled = !added)
                    Column(Modifier.weight(1f)) {
                        Text(mv.name + if (added) "  ✓ مضافة" else "", color = if (added) Neon.TextDim else Neon.Text,
                            fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(mv.cmd.replace("[", "مسك ").replace("]", "فلت ").replace("~", " لمدة ms") +
                            (if (mv.note.isNotEmpty()) "  •  ${mv.note}" else ""), color = Neon.TextDim, fontSize = 11.sp)
                    }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val chosen = fighter.moves.filter { checked[it.name] == true && it.name !in have }
        Button(
            enabled = chosen.isNotEmpty(),
            onClick = {
                onAdd(chosen.map { mv ->
                    Macro(
                        name = mv.name,
                        steps = MkLayout.parse(host.system, mv.cmd, mv.cat.gapMs).map { it.copy(holdMs = if (it.holdMs == MacroStep.DEFAULT_HOLD) mv.cat.holdMs else it.holdMs) },
                        fighter = fighter.name,
                    )
                }, fighter.name)
            },
            colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
        ) { Text("إضافة (${chosen.size}) لـ ${fighter.name}", color = Neon.Bg, fontWeight = FontWeight.Bold) }
        TextButton(onBack) { Text("رجوع", color = Neon.TextDim) }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) Neon.Magenta else Neon.SurfaceHi)
        .combinedClickableCompat(onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = if (selected) Color.White else Neon.Text, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

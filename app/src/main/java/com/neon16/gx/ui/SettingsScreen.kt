package com.neon16.gx.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neon16.gx.data.VideoFilter
import com.neon16.gx.data.AspectMode
import com.neon16.gx.data.ColorMode
import com.neon16.gx.data.TouchMode
import com.neon16.gx.game.ControllerSetupActivity
import android.content.Intent
import com.neon16.gx.data.OfflineDb
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.neon16.gx.data.GameDatabase
import com.neon16.gx.data.CheatRepository
import com.neon16.gx.data.GameSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext

enum class SettingsPart { THEMES, SETTINGS }

@Composable
fun SettingsScreen(vm: LibraryViewModel, part: SettingsPart = SettingsPart.SETTINGS, onBack: () -> Unit) {
    val s = vm.settings
    var filter by remember { mutableStateOf(s.filter) }
    var aspect by remember { mutableStateOf(s.aspect) }
    var touchMode by remember { mutableStateOf(s.touchMode) }
    var colorMode by remember { mutableStateOf(s.colorMode) }
    var noFlicker by remember { mutableStateOf(s.noSpriteLimit) }
    var ggLcd by remember { mutableStateOf(s.ggLcd) }
    val context = LocalContext.current
    var six by remember { mutableStateOf(s.sixButtonPad) }
    var rewind by remember { mutableStateOf(s.rewind ?: (vm.profile?.rewindByDefault ?: true)) }
    var haptics by remember { mutableStateOf(s.haptics) }
    var turbo by remember { mutableStateOf(s.turboButtons) }
    var recQ by remember { mutableStateOf(s.recordQuality) }
    var recAudio by remember { mutableStateOf(s.recordAudio) }
    var autoResume by remember { mutableStateOf(s.autoResume) }
    var opacity by remember { mutableFloatStateOf(s.controlsOpacity) }
    var scale by remember { mutableFloatStateOf(s.controlsScale) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Neon.Cyan) }
            Text(if (part == SettingsPart.THEMES) "الثيمات والمظهر" else "الإعدادات", style = Neon.glowText)
        }

        if (part == SettingsPart.THEMES) Section("الثيم والألوان") {
            ThemePicker(
                title = "ألوان الواجهة",
                current = Neon.ui,
                onPick = { Neon.ui = it; s.uiPalette = it },
            )
            Spacer(Modifier.height(10.dp))
            ThemePicker(
                title = "ألوان أزرار اللعب",
                current = Neon.pad,
                onPick = { Neon.pad = it; s.padPalette = it },
            )
            Spacer(Modifier.height(6.dp))
            Text("معاينة الأزرار", color = Neon.TextDim, fontSize = 12.sp)
            PadPreview()
        }

        if (part == SettingsPart.SETTINGS) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("الصورة والدقة") {
            val auto = vm.profile?.autoFilter?.label
            Text(
                "xBRZ = أوضح صورة (حواف ناعمة وخطوط مستقيمة) • xBR = أنعم • التلقائي يختار حسب المعالج وكارت الشاشة" + (auto?.let { " (جهازك: $it)" } ?: ""),
                color = Neon.TextDim, fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            FlowRowCompat {
                VideoFilter.entries.forEach { f ->
                    NeonChip(f.label, filter == f) { filter = f; s.filter = f }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("نسبة العرض", color = Neon.Text, fontSize = 14.sp)
            Text(
                "أصلي = نفس نسبة الجهاز الأصلي • تمدد / ملء الشاشة = تكبير الصورة على قياس موبايلك",
                color = Neon.TextDim, fontSize = 11.sp,
            )
            FlowRowCompat {
                AspectMode.entries.forEach { a -> NeonChip(a.label, aspect == a) { aspect = a; s.aspect = a } }
            }
            Text("بكسل مثالي = كل سطر باللعبة ياخذ نفس عدد الأسطر بالشاشة بالضبط: أوضح صورة ممكنة. أحلى ويا فلتر \"حاد ناعم\".",
                color = Neon.TextDim, fontSize = 11.sp)

            Spacer(Modifier.height(8.dp))
            Text("ضبط الصورة", color = Neon.Text, fontSize = 14.sp)
            PictureSliders(s)

            Spacer(Modifier.height(8.dp))
            Text("ألوان الجهاز", color = Neon.Text, fontSize = 14.sp)
            Text("أصلية نقية = نفس ألوان اللعبة بالضبط • Composite = مثل التلفزيون القديم، ويرجّع الشفافيات اللي صممتها بعض الألعاب (مثل الشلالات). الأوضاع غير الأصلية تجريبية.",
                color = Neon.TextDim, fontSize = 11.sp)
            FlowRowCompat {
                ColorMode.entries.forEach { c -> NeonChip(c.label, colorMode == c) { colorMode = c; s.colorMode = c } }
            }
            Toggle("إزالة الوميض", "يلغي حد الأشكال بالشاشة فتختفي الرمشة لما تكثر الأعداء (قد تتأثر لعبة نادرة)", noFlicker) {
                noFlicker = it; s.noSpriteLimit = it
            }
            Toggle("شاشة Game Gear الأصلية", "أثر الحركة الناعم مثل شاشة الجهاز المحمول", ggLcd) {
                ggLcd = it; s.ggLcd = it
            }
        }

        Section("التحكم") {
            Text("أزرار اللمس", color = Neon.Text, fontSize = 14.sp)
            FlowRowCompat {
                TouchMode.entries.forEach { m -> NeonChip(m.label, touchMode == m) { touchMode = m; s.touchMode = m } }
            }
            Button(
                onClick = { context.startActivity(Intent(context, ControllerSetupActivity::class.java)) },
                colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("إعداد الجويستك وربط الأزرار", color = Neon.Bg, fontWeight = FontWeight.Bold) }
            Toggle("يد سيجا 6 أزرار", "A B C + X Y Z لألعاب القتال (ميغا درايف)", six) { six = it; s.sixButtonPad = it }
            Toggle("أزرار التيربو ⚡ (NES)", "ضغط متكرر تلقائي وانت ماسك الزر", turbo) { turbo = it; s.turboButtons = it }
            Text("تقدر تحرك وتكبّر وتصغّر وتخفي كل زر لوحده: داخل اللعبة ← القائمة ← أماكن الأزرار", color = Neon.TextDim, fontSize = 11.sp)
            Toggle("الاهتزاز عند اللمس", null, haptics) { haptics = it; s.haptics = it }
            Text("شفافية الأزرار ${(opacity * 100).toInt()}%", color = Neon.Text, fontSize = 14.sp)
            Slider(opacity, { opacity = it; s.controlsOpacity = it }, valueRange = 0.2f..1f, colors = neonSlider())
            Text("حجم الأزرار ${(scale * 100).toInt()}%", color = Neon.Text, fontSize = 14.sp)
            Slider(scale, { scale = it; s.controlsScale = it }, valueRange = 0.7f..1.4f, colors = neonSlider())
        }

        Section("المحاكاة") {
            Toggle("سؤال المتابعة عند فتح اللعبة", "يخيّرك: متابعة من آخر نقطة أو بدء من جديد", autoResume) {
                autoResume = it; s.autoResume = it
            }
            Toggle("الرجوع بالزمن (Rewind)", "زر ⏪ يرجعك ثواني لورا (قبل الموت مثلاً)", rewind) {
                rewind = it; s.rewind = it
            }
        }

        Section("قاعدة البيانات (تشتغل بدون إنترنت)") {
            val scope = rememberCoroutineScope()
            var info by remember { mutableStateOf("…") }
            var busy by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                info = withContext(Dispatchers.IO) {
                    "مدمجة بالتطبيق: ${OfflineDb.cheatFileCount(context)} ملف جيتات + أسماء كل ألعاب SNES و NES وسيجا" +
                        (OfflineDb.bundledVersion(context)?.let { " • تاريخ $it" } ?: "")
                }
            }
            Text(info, color = Neon.TextDim, fontSize = 12.sp)
            Text("التعرّف على الألعاب والجيتات يشتغل بدون نت. التحديث اختياري لجلب أحدث الإضافات.", color = Neon.TextDim, fontSize = 11.sp)
            OutlinedButton(
                enabled = !busy, modifier = Modifier.fillMaxWidth(),
                onClick = {
                    busy = true; info = "جاري التحديث…"
                    scope.launch {
                        info = withContext(Dispatchers.IO) {
                            val dats = GameDatabase(context).refreshOnline()
                            val repo = CheatRepository(context)
                            val idx = GameSystem.entries.sumOf { repo.onlineIndex(it, force = true).size }
                            if (dats == 0 && idx == 0) "تعذر الاتصال بالإنترنت — القاعدة المدمجة تبقى شغالة"
                            else "تم التحديث: $dats قواعد أسماء • $idx ملف جيتات أونلاين"
                        }
                        busy = false
                        vm.rescanAll()
                    }
                },
            ) { Text("تحديث من الإنترنت", color = Neon.Cyan) }
        }

        Section("ملفات BIOS (Sega CD و Neo Geo)") {
            val scope = rememberCoroutineScope()
            var refresh by remember { mutableIntStateOf(0) }
            var result by remember { mutableStateOf("") }
            val pick = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                scope.launch {
                    result = withContext(Dispatchers.IO) {
                        val added = mutableListOf<com.neon16.gx.data.BiosFile>()
                        var rejected = 0
                        uris.forEach { u ->
                            val name = androidx.documentfile.provider.DocumentFile.fromSingleUri(context, u)?.name ?: "bios"
                            val r = runCatching { com.neon16.gx.data.BiosStore.import(context, u, name) }.getOrDefault(emptyList())
                            if (r.isEmpty()) rejected++ else added += r
                        }
                        buildString {
                            if (added.isNotEmpty()) append("✓ تمت إضافة: " + added.distinct().joinToString("، ") { it.label })
                            if (rejected > 0) { if (isNotEmpty()) append("\n"); append("✕ $rejected ملف مو BIOS معروف") }
                        }
                    }
                    refresh++
                }
            }
            Text("التطبيق ما يحتوي BIOS. أضف ملفاتك مرة وحدة: لـ Sega CD ملف bios_CD_U.bin / E / J (أي اسم، يتعرف عليه تلقائياً)، ولـ Neo Geo ملف neogeo.zip. وإذا كانت بمجلد الألعاب تنضاف لحالها.",
                color = Neon.TextDim, fontSize = 11.sp)
            key(refresh) {
                com.neon16.gx.data.BiosFile.entries.forEach { b ->
                    val ok = com.neon16.gx.data.BiosStore.isPresent(context, b)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (ok) "✓" else "✕", color = if (ok) Neon.Cyan else Neon.Magenta, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.label, color = Neon.Text, fontSize = 14.sp)
                            Text(b.fileName, color = Neon.TextDim, fontSize = 11.sp)
                            if (ok && b == com.neon16.gx.data.BiosFile.NEO_GEO) {
                                val check = remember(refresh) { com.neon16.gx.data.BiosStore.checkNeoGeo(context) }
                                if (check != null && check.missing.isNotEmpty())
                                    Text("⚠ الملف قديم أو ناقص: ${check.missing.joinToString("، ")} — جيب neogeo.zip من نسخة FBNeo حديثة",
                                        color = Neon.Magenta, fontSize = 11.sp)
                                else if (check?.biosName != null)
                                    Text("BIOS المستخدم: ${check.biosName}", color = Neon.TextDim, fontSize = 11.sp)
                            }
                        }
                        if (ok) TextButton({ com.neon16.gx.data.BiosStore.remove(context, b); refresh++ }) { Text("حذف", color = Neon.TextDim) }
                    }
                }
            }
            Button(onClick = { pick.launch(arrayOf("*/*")) }, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
                modifier = Modifier.fillMaxWidth()) { Text("استيراد BIOS", color = Neon.Bg, fontWeight = FontWeight.Bold) }
            if (result.isNotEmpty()) Text(result, color = Neon.TextDim, fontSize = 12.sp)
        }

        Section("تسجيل الفيديو") {
            Text("دقة التسجيل: كلما زادت الدقة صار الفيديو أوضح والملف أكبر", color = Neon.TextDim, fontSize = 12.sp)
            FlowRowCompat {
                com.neon16.gx.data.RecordQuality.entries.forEach { q -> NeonChip(q.label, recQ == q) { recQ = q; s.recordQuality = q } }
            }
            Toggle("تسجيل صوت اللعبة", null, recAudio) { recAudio = it; s.recordAudio = it }
            Text("زر ⏺ بالشريط العلوي داخل اللعبة يبدأ ويوقف التسجيل. الفيديو ينحفظ بالمعرض (Movies/Neon16).", color = Neon.TextDim, fontSize = 11.sp)
        }

        Section("سيرفر الألعاب (كتالوج + حفظ سحابي)") {
            val scope = rememberCoroutineScope()
            var url by remember { mutableStateOf(s.serverUrl) }
            var token by remember { mutableStateOf(s.serverToken) }
            var test by remember { mutableStateOf("") }
            Text("سيرفرك الخاص: ينزّل ألعاب للتطبيق ويحفظ تقدمك. الطريقة موضحة بملف docs/SERVER_API.md وبي سيرفر جاهز بمجلد server.",
                color = Neon.TextDim, fontSize = 11.sp)
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("رابط السيرفر") }, placeholder = { Text("https://example.com", fontSize = 12.sp) })
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("رمز الدخول (اختياري)") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan), onClick = {
                    s.serverUrl = com.neon16.gx.net.ServerClient.normalize(url); s.serverToken = token; url = s.serverUrl
                    test = "جاري الاختبار…"
                    scope.launch {
                        test = withContext(Dispatchers.IO) {
                            runCatching { com.neon16.gx.net.ServerClient(s.serverUrl, s.serverToken).status() }
                                .fold({ "✓ متصل: ${it.name} ${it.version}" }, { "✕ ${it.message}" })
                        }
                    }
                }) { Text("حفظ واختبار", color = Neon.Bg) }
                if (url.isNotEmpty()) TextButton({ url = ""; s.serverUrl = ""; test = "" }) { Text("إزالة", color = Neon.Magenta) }
            }
            if (test.isNotEmpty()) Text(test, color = if (test.startsWith("✓")) Neon.Cyan else Neon.TextDim, fontSize = 12.sp)
        }

        Section("اللعب الأونلاين") {
            var relay by remember { mutableStateOf(s.relayUrl) }
            Text("سيرفر الأونلاين المدمج جاهز (نفس سيرفر NeonDrive و DragonNES). غيّره بس إذا عندك سيرفر خاص.", color = Neon.TextDim, fontSize = 11.sp)
            OutlinedTextField(
                relay, { relay = it; s.relayUrl = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(com.neon16.gx.BuildConfig.RELAY_URL, fontSize = 11.sp) },
                textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
            )
        }

        Section("حول") {
            DeveloperBadge(Modifier.fillMaxWidth(), height = 64.dp)
            Text("الإصدار ${com.neon16.gx.BuildConfig.VERSION_NAME}", color = Neon.TextDim, fontSize = 12.sp)
        }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    NeonPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
private fun Toggle(title: String, subtitle: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Neon.Text, fontSize = 14.sp)
            subtitle?.let { Text(it, color = Neon.TextDim, fontSize = 11.sp) }
        }
        Switch(
            value, onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Neon.Bg, checkedTrackColor = Neon.Cyan, uncheckedTrackColor = Neon.Surface),
        )
    }
}

@Composable
private fun neonSlider() = SliderDefaults.colors(thumbColor = Neon.Magenta, activeTrackColor = Neon.Cyan, inactiveTrackColor = Neon.Surface)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowCompat(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Preset palettes + a custom 2–3 colour gradient built from swatches. */
@Composable
private fun ThemePicker(title: String, current: NeonPalette, onPick: (NeonPalette) -> Unit) {
    var customOpen by remember { mutableStateOf(current.id == "custom") }
    var picks by remember { mutableStateOf(if (current.id == "custom") current.stops else listOf(NeonPalette.swatches[0], NeonPalette.swatches[9])) }

    Text(title, color = Neon.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    NeonPalette.presets.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { p ->
                Box(Modifier.weight(1f)) { PaletteOption(p, current.id == p.id) { customOpen = false; onPick(p) } }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
    }
    PaletteOption(NeonPalette.custom(picks), current.id == "custom") { customOpen = !customOpen; onPick(NeonPalette.custom(picks)) }

    if (customOpen) {
        Spacer(Modifier.height(8.dp))
        Text("اختر لحد 3 ألوان بالترتيب (اضغط اللون مرة ثانية حتى تشيله)", color = Neon.TextDim, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        FlowRowCompat {
            NeonPalette.swatches.forEach { c ->
                val index = picks.indexOf(c)
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(c)
                        .border(if (index >= 0) 3.dp else 1.dp, if (index >= 0) Color.White else Neon.SurfaceHi, CircleShape)
                        .clickable {
                            val next = if (index >= 0) picks - c else (picks + c).takeLast(3)
                            if (next.size >= 2) { picks = next; onPick(NeonPalette.custom(next)) } else picks = next
                        },
                    contentAlignment = Alignment.Center,
                ) { if (index >= 0) Text("${index + 1}", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }
        }
    }
}

/** Small live preview of the touch buttons with the chosen pad palette. */
@Composable
private fun PadPreview() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("A" to 0f, "B" to 0.2f, "C" to 0.4f, "X" to 0.6f, "Y" to 0.8f, "Z" to 1f).forEach { (label, t) ->
            val c = Neon.pad.sample(t)
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Neon.Surface).border(2.dp, c, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = c, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
        }
    }
}

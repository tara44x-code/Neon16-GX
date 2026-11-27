package com.neon16.gx

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.neon16.gx.data.Game
import com.neon16.gx.data.GameSystem
import com.neon16.gx.game.GameActivity
import com.neon16.gx.net.RemoteGame
import com.neon16.gx.net.ServerClient
import com.neon16.gx.net.ServerInfo
import com.neon16.gx.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

enum class Screen(val title: String, val icon: ImageVector) {
    HOME("الرئيسية", Icons.Default.Home),
    LIBRARY("المكتبة", Icons.Default.SportsEsports),
    DOWNLOADS("التنزيلات", Icons.Default.CloudDownload),
    NETPLAY("اللعب عبر الشبكة", Icons.Default.Wifi),
    FAVORITES("المفضلة", Icons.Default.Star),
    HISTORY("السجل", Icons.Default.History),
    THEMES("الثيمات والمظهر", Icons.Default.Palette),
    SETTINGS("الإعدادات", Icons.Default.Tune),
    ABOUT("حول", Icons.Default.Info),
}

class MainActivity : ComponentActivity() {
    private val vm: LibraryViewModel by viewModels()

    private var crashReport by mutableStateOf<String?>(null)

    override fun onStart() {
        super.onStart()
        vm.autoScan() // new games copied into the folder show up automatically
    }

    override fun onResume() {
        super.onResume()
        // Android records a crash a moment after the app restarts, so check now and again shortly after.
        lifecycleScope.launch {
            repeat(2) { attempt ->
                if (attempt > 0) delay(2_000)
                if (crashReport == null) {
                    crashReport = withContext(Dispatchers.IO) { CrashReporter.pendingReport(this@MainActivity) }
                }
            }
        }
    }

    private fun play(game: Game) = vm.play(game) { g, rom, resume -> GameActivity.start(this, g, rom, resume) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NeonTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
                    crashReport?.let { text -> CrashReportDialog(text) { crashReport = null } }
                    vm.resumePrompt?.let { (game, savedAt) ->
                        ResumeDialog(game.title, savedAt,
                            onContinue = { vm.resumePrompt = null; vm.launch(game, true) { g, rom, r -> GameActivity.start(this@MainActivity, g, rom, r) } },
                            onNew = { vm.resumePrompt = null; vm.launch(game, false) { g, rom, r -> GameActivity.start(this@MainActivity, g, rom, r) } },
                            onDismiss = { vm.resumePrompt = null })
                    }
                    vm.details?.let { GameDetailsDialog(vm, it, ::play) }
                    vm.error?.let { msg ->
                        AlertDialog(
                            onDismissRequest = { vm.error = null },
                            confirmButton = { TextButton({ vm.error = null }) { Text("حسناً") } },
                            text = { Text(msg) },
                            containerColor = Neon.SurfaceHi,
                        )
                    }
                    Shell(screen) { screen = it }
                }
            }
        }
    }

    // ---------------------------------------------------------------- shell

    @Composable
    private fun Shell(screen: Screen, go: (Screen) -> Unit) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Neon.Bg).systemBarsPadding()) {
            val wide = maxWidth > 720.dp
            Column(Modifier.fillMaxSize()) {
                Header(go)
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (wide) Sidebar(screen, go)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp)) {
                        if (!wide) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                                items(Screen.entries) { s -> NeonChip(s.title, s == screen) { go(s) } }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            when (screen) {
                                Screen.HOME -> Home(go)
                                Screen.LIBRARY -> LibraryScreen(vm, LibraryMode.ALL, ::play)
                                Screen.FAVORITES -> LibraryScreen(vm, LibraryMode.FAVORITES, ::play)
                                Screen.HISTORY -> LibraryScreen(vm, LibraryMode.HISTORY, ::play)
                                Screen.DOWNLOADS -> DownloadsScreen(go)
                                Screen.NETPLAY -> NetplayScreen()
                                Screen.THEMES -> SettingsScreen(vm, SettingsPart.THEMES, onBack = { go(Screen.HOME) })
                                Screen.SETTINGS -> SettingsScreen(vm, SettingsPart.SETTINGS, onBack = { go(Screen.HOME) })
                                Screen.ABOUT -> AboutScreen()
                            }
                        }
                    }
                }
                Footer()
            }
        }
    }

    @Composable
    private fun Header(go: (Screen) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).neonGlow(14.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Neon.Purple, Neon.Bg, Neon.Cyan))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.SportsEsports, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("NEON16 GX", style = Neon.glowText)
                Text("SNES • NES • SEGA  —  ${vm.games.size} لعبة", color = Neon.TextDim, fontSize = 12.sp)
            }
            DeveloperBadge(height = 40.dp)
            Spacer(Modifier.width(8.dp))
            IconButton({ go(Screen.NETPLAY) }) { Icon(Icons.Default.Wifi, "اللعب عبر الشبكة", tint = Neon.Cyan) }
            IconButton({ go(Screen.DOWNLOADS) }) { Icon(Icons.Default.CloudDownload, "التنزيلات", tint = Neon.Cyan) }
            IconButton({ go(Screen.SETTINGS) }) { Icon(Icons.Default.Settings, "الإعدادات", tint = Neon.Magenta) }
        }
    }

    @Composable
    private fun Sidebar(current: Screen, go: (Screen) -> Unit) {
        NeonPanel(Modifier.width(230.dp).fillMaxHeight().padding(start = 12.dp, bottom = 8.dp)) {
            Column(Modifier.padding(8.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Screen.entries.forEachIndexed { i, s ->
                    val selected = s == current
                    val c = Neon.ui.sample(i / (Screen.entries.size - 1f))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Neon.Magenta.copy(alpha = 0.22f) else Color.Transparent)
                            .then(if (selected) Modifier.border(1.5.dp, Neon.edge, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable { go(s) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(s.icon, null, tint = c, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(s.title, color = Neon.Text, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }

    @Composable
    private fun Footer() {
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Schedule, null, tint = Neon.Text, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(DateFormat.getTimeFormat(this@MainActivity).format(now), color = Neon.Text, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            listOf(Triple("A", "اختيار", Color(0xFF39FF14)), Triple("B", "رجوع", Color(0xFFFF1744)),
                Triple("X", "الخيارات", Color(0xFF00B3FF)), Triple("Y", "البحث", Color(0xFFFFD319))).forEach { (k, v, c) ->
                Box(Modifier.size(22.dp).border(2.dp, c, CircleShape), contentAlignment = Alignment.Center) {
                    Text(k, color = c, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text(" $v   ", color = Neon.TextDim, fontSize = 12.sp)
            }
        }
    }

    // ---------------------------------------------------------------- home

    private class Tile(val label: String, val icon: ImageVector, val color: Color, val action: () -> Unit)

    @Composable
    private fun Home(go: (Screen) -> Unit) {
        val last = vm.recent.firstOrNull()
        val tiles = listOf(
            Tile(if (last != null) "متابعة: ${last.title}" else "تشغيل لعبة", Icons.Default.SportsEsports, Neon.ui.sample(0.66f)) {
                if (last != null) play(last) else go(Screen.LIBRARY)
            },
            Tile("المكتبة", Icons.AutoMirrored.Filled.LibraryBooks, Color(0xFF00B3FF)) { go(Screen.LIBRARY) },
            Tile("العب أونلاين", Icons.Default.Public, Color(0xFF39FF14)) { go(Screen.NETPLAY) },
            Tile("تنزيل الألعاب", Icons.Default.CloudDownload, Color(0xFFFF901F)) { go(Screen.DOWNLOADS) },
            Tile("المفضلة", Icons.Default.Star, Color(0xFFFFD319)) { go(Screen.FAVORITES) },
            Tile("حفظ واستئناف", Icons.Default.SdCard, Color(0xFF00E5FF)) { go(Screen.HISTORY) },
            Tile("الإعدادات", Icons.Default.Build, Color(0xFFFF2BD6)) { go(Screen.SETTINGS) },
            Tile("الثيمات والمظهر", Icons.Default.Palette, Color(0xFFC77DFF)) { go(Screen.THEMES) },
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(4.dp, 4.dp, 4.dp, 24.dp),
        ) {
            items(tiles) { t ->
                Box(
                    Modifier.fillMaxWidth().height(128.dp).neonGlow(18.dp, t.color, 0.3f).clip(RoundedCornerShape(18.dp))
                        .background(Brush.verticalGradient(listOf(t.color.copy(alpha = 0.22f), Neon.Surface)))
                        .border(2.dp, Brush.linearGradient(listOf(t.color, t.color.copy(alpha = 0.35f), t.color)), RoundedCornerShape(18.dp))
                        .clickable(onClick = t.action).padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(t.icon, null, tint = t.color, modifier = Modifier.size(46.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(t.label, color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            vm.profile?.let { p ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NeonPanel(Modifier.fillMaxWidth(), radius = 14.dp) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Memory, null, tint = Neon.Cyan)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("بروفايل الأداء: ${p.tier.label} • الفلتر التلقائي: ${p.autoFilter.label}", color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    "${p.gpu} • ${p.cores} أنوية • %.1f GHz • %.0f GB".format(p.maxGhz, p.ramGb),
                                    color = Neon.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- server downloads

    @Composable
    private fun DownloadsScreen(go: (Screen) -> Unit) {
        val url = vm.settings.serverUrl
        var info by remember { mutableStateOf<ServerInfo?>(null) }
        var error by remember { mutableStateOf("") }
        var loading by remember { mutableStateOf(false) }
        var catalog by remember { mutableStateOf(emptyList<RemoteGame>()) }
        var progress by remember { mutableStateOf<Pair<String, Float>?>(null) }
        var filter by remember { mutableStateOf<GameSystem?>(null) }
        val scope = rememberCoroutineScope()

        fun load() {
            if (url.isEmpty()) return
            loading = true; error = ""
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching { val c = ServerClient(url, vm.settings.serverToken); c.status() to c.games() }
                }
                loading = false
                r.onSuccess { info = it.first; catalog = it.second }.onFailure { info = null; error = it.message ?: it.toString() }
            }
        }
        LaunchedEffect(url) { load() }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (url.isEmpty()) {
                NeonPanel(Modifier.fillMaxWidth(), glow = true) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("ما ربطت سيرفر ألعاب بعد", color = Neon.Text, fontWeight = FontWeight.Bold)
                        Text("حط رابط سيرفرك بالإعدادات ← سيرفر الألعاب (مثال: https://my-server.com أو http://192.168.1.10:8080). " +
                            "تقدر تشغّل السيرفر الجاهز الموجود بمجلد server في المشروع.", color = Neon.TextDim, fontSize = 13.sp)
                        Button({ go(Screen.SETTINGS) }, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) {
                            Text("فتح الإعدادات", color = Neon.Bg)
                        }
                    }
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(info?.name ?: url, color = Neon.Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            loading -> "جاري الاتصال…"
                            info != null -> "● متصل" + (info?.motd?.takeIf { it.isNotEmpty() }?.let { " — $it" } ?: "")
                            error.isNotEmpty() -> "✕ $error"
                            else -> ""
                        },
                        color = if (info != null) Color(0xFF39FF14) else if (error.isNotEmpty()) Color(0xFFFF5252) else Neon.TextDim, fontSize = 13.sp,
                    )
                }
                OutlinedButton({ load() }) { Text("تحديث", color = Neon.Cyan) }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Magenta)
            progress?.let { (title, p) ->
                Text("ينزل: $title", color = Neon.Text, fontSize = 13.sp)
                if (p >= 0) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = Neon.Cyan)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Cyan)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { NeonChip("الكل (${catalog.size})", filter == null) { filter = null } }
                items(GameSystem.entries.filter { s -> catalog.any { it.system == s } }) { s ->
                    NeonChip("${s.shortLabel} (${catalog.count { it.system == s }})", filter == s) { filter = s }
                }
            }
            if (info != null && catalog.isEmpty()) Text("ماكو ألعاب بكتالوج السيرفر", color = Neon.TextDim)
            LazyVerticalGrid(GridCells.Adaptive(240.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(catalog.filter { filter == null || it.system == filter }, key = { it.system.name + it.id }) { rg ->
                    NeonPanel(Modifier.fillMaxWidth(), radius = 14.dp) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(rg.title, color = Neon.Text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rg.system.label + (if (rg.size > 0) " • ${"%.1f".format(rg.size / 1048576f)} MB" else ""), color = Neon.TextDim, fontSize = 12.sp)
                            if (rg.description.isNotEmpty()) Text(rg.description, color = Neon.TextDim, fontSize = 12.sp, maxLines = 2)
                            Button(
                                enabled = progress == null,
                                colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
                                onClick = {
                                    progress = rg.title to 0f
                                    vm.downloadFromServer(rg, onProgress = { progress = rg.title to it }) { r ->
                                        progress = null
                                        r.onSuccess { play(it) }.onFailure { error = "فشل التنزيل: ${it.message}" }
                                    }
                                },
                            ) { Text("تنزيل وتشغيل", color = Neon.Bg, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- netplay help

    @Composable
    private fun NetplayScreen() {
        val relay = vm.settings.relayUrl.ifBlank { BuildConfig.RELAY_URL }
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonPanel(Modifier.fillMaxWidth(), glow = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🌐 أونلاين (من أي مكان)", color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("1) شغّل اللعبة ← القائمة ← لعب زوجي ← «إنشاء غرفة أونلاين»\n2) ارسل كود الغرفة لصاحبك\n3) هو يشغّل نفس اللعبة ← لعب زوجي ← يكتب الكود",
                        color = Neon.Text, fontSize = 13.sp)
                    Text("السيرفر: $relay", color = Neon.TextDim, fontSize = 11.sp)
                }
            }
            NeonPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("📶 وايفاي / نقطة اتصال", color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("الموبايلين على نفس الشبكة: الأول يختار «استضافة على الوايفاي» والثاني يلكاه تلقائياً بالقائمة. تأخير ~50ms.",
                        color = Neon.Text, fontSize = 13.sp)
                }
            }
            Text("اللعب الزوجي يشتغل بتطابق كامل إطار بإطار، فلازم نفس ملف اللعبة على الجهازين. الحفظ والجيتات والتسريع تتوقف وقت اللعب الزوجي.",
                color = Neon.TextDim, fontSize = 12.sp)
        }
    }

    @Composable
    private fun AboutScreen() {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Neon16 GX ${BuildConfig.VERSION_NAME}", style = Neon.glowText)
            Text("تطوير: مهند سات لنك", color = Neon.Magenta, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            DeveloperBadge(Modifier.fillMaxWidth(), height = 64.dp)
            GameSystem.entries.forEach {
                Text("• ${it.label} — محرك ${it.core.label}", color = Neon.Text, fontSize = 13.sp)
            }
            Text("الأغلفة من libretro-thumbnails • أسماء الألعاب والجيتات من libretro-database • الواجهة الأمامية LibretroDroid (GPLv3).",
                color = Neon.TextDim, fontSize = 12.sp)
            Text("التطبيق ما يحتوي أي ألعاب. استخدم نسخك الخاصة أو ألعاب مجانية (Homebrew).", color = Neon.TextDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun CrashReportDialog(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Neon.SurfaceHi,
        title = { Text("اللعبة سكّرت المرة السابقة", color = Neon.Magenta, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("هذا تقرير المشكلة. انسخه أو شاركه ويا المطوّر حتى نصلّحها بالضبط:", color = Neon.TextDim, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(text, color = Neon.Text, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = {
            TextButton({
                context.startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "مشاركة التقرير",
                ))
            }) { Text("مشاركة", color = Neon.Cyan) }
        },
        dismissButton = {
            Row {
                TextButton({ clipboard.setText(AnnotatedString(text)) }) { Text("نسخ", color = Neon.Cyan) }
                TextButton(onDismiss) { Text("إغلاق", color = Neon.TextDim) }
            }
        },
    )
}

@Composable
private fun ResumeDialog(title: String, savedAt: Long, onContinue: () -> Unit, onNew: () -> Unit, onDismiss: () -> Unit) {
    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(savedAt).toString()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Neon.SurfaceHi,
        title = { Text(title, color = Neon.Cyan, fontWeight = FontWeight.Bold, maxLines = 2) },
        text = { Text("عندك نقطة محفوظة من آخر مرة لعبت ($ago). شتريد؟", color = Neon.Text, fontSize = 14.sp) },
        confirmButton = {
            Button(onClick = onContinue, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) {
                Text("▶ متابعة من آخر نقطة", color = Neon.Bg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { OutlinedButton(onClick = onNew) { Text("↺ بدء من جديد", color = Neon.Magenta) } },
    )
}

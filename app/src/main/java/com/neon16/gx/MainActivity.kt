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
import com.neon16.gx.net.LinkEntry
import com.neon16.gx.net.LinkSources
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
    private var update by mutableStateOf<com.neon16.gx.data.Updater.Release?>(null)
    private var updateProgress by mutableStateOf<Float?>(null)
    private var updateError by mutableStateOf<String?>(null)
    private var checkedUpdate = false

    /** Looks for a newer version on GitHub Releases once per app start. */
    private fun checkForUpdate() {
        if (checkedUpdate) return
        checkedUpdate = true
        lifecycleScope.launch {
            update = withContext(Dispatchers.IO) { runCatching { com.neon16.gx.data.Updater.check() }.getOrNull() }
        }
    }

    private fun startUpdate(r: com.neon16.gx.data.Updater.Release) {
        if (!com.neon16.gx.data.Updater.canInstall(this)) {
            updateError = "فعّل «السماح من هذا المصدر» للتطبيق، وارجع اضغط تحديث مرة ثانية."
            com.neon16.gx.data.Updater.openInstallPermission(this)
            return
        }
        updateError = null
        updateProgress = 0f
        lifecycleScope.launch {
            val apk = withContext(Dispatchers.IO) {
                runCatching { com.neon16.gx.data.Updater.download(this@MainActivity, r) { p -> runOnUiThread { updateProgress = p } } }
            }
            updateProgress = null
            apk.onSuccess { com.neon16.gx.data.Updater.install(this@MainActivity, it) }
                .onFailure { updateError = "فشل تنزيل التحديث: ${it.message}" }
        }
    }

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
                    LaunchedEffect(Unit) { checkForUpdate() }
                    update?.let { r ->
                        UpdateDialog(r, updateProgress, updateError, onUpdate = { startUpdate(r) }, onLater = { update = null; updateError = null })
                    }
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

    // ---------------------------------------------------------------- downloads from share links

    @Composable
    private fun DownloadsScreen(go: (Screen) -> Unit) {
        val scope = rememberCoroutineScope()
        val clipboard = LocalClipboardManager.current
        var link by rememberSaveable { mutableStateOf("") }
        var saved by remember { mutableStateOf(vm.settings.savedLinks) }
        // Folder navigation: each level = (title, entries).
        var stack by remember { mutableStateOf(listOf<Pair<String, List<LinkEntry>>>()) }
        var openedLink by remember { mutableStateOf("") }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        val progress = remember { mutableStateMapOf<String, Float>() }
        val done = remember { mutableStateMapOf<String, String>() }

        fun openLink(url: String) {
            if (url.isBlank()) return
            loading = true; error = ""
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { LinkSources.open(url) } }
                loading = false
                r.onSuccess { entries ->
                    openedLink = url.trim()
                    stack = listOf(LinkSources.serviceName(url) to entries)
                }.onFailure { error = it.message ?: it.toString() }
            }
        }

        fun openFolder(f: LinkEntry.FolderItem) {
            loading = true; error = ""
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { f.open() } }
                loading = false
                r.onSuccess { stack = stack + (f.name to it) }.onFailure { error = it.message ?: it.toString() }
            }
        }

        fun download(f: LinkEntry.FileItem, playAfter: Boolean) {
            progress[f.name] = 0f
            vm.downloadLink(f, onProgress = { progress[f.name] = it }) { r ->
                progress.remove(f.name)
                r.onSuccess { games ->
                    done[f.name] = if (games.size > 1) "✓ ${games.size} ألعاب" else "✓"
                    if (playAfter && games.size == 1) play(games.first())
                }.onFailure { done[f.name] = "✕ ${it.message}" }
            }
        }

        BackHandler(enabled = stack.size > 1) { stack = stack.dropLast(1) }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("نزّل ألعابك من رابط مشاركة: Google Drive أو Dropbox أو MEGA أو أي رابط مباشر. " +
                "الملفات والمجلدات لازم تكون مشاركة «أي شخص لديه الرابط».", color = Neon.TextDim, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    link, { link = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("الصق الرابط هنا…") },
                    leadingIcon = { Icon(Icons.Default.Link, null, tint = Neon.Cyan) },
                    shape = RoundedCornerShape(14.dp),
                )
                IconButton({ clipboard.getText()?.text?.let { link = it.trim() } }) { Icon(Icons.Default.ContentPaste, "لصق", tint = Neon.Cyan) }
                Button({ openLink(link) }, enabled = !loading && link.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) { Text("فتح", color = Neon.Bg, fontWeight = FontWeight.Bold) }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Magenta)
            if (error.isNotEmpty()) Text("✕ $error", color = Color(0xFFFF5252), fontSize = 13.sp)

            if (stack.isEmpty()) {
                // Saved links
                Text("روابطي", color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (saved.isEmpty()) Text("بعد ما تفتح رابط، تكدر تحفظه هنا حتى ترجعله بضغطة.", color = Neon.TextDim, fontSize = 12.sp)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(saved, key = { it.second }) { (name, url) ->
                        NeonPanel(Modifier.fillMaxWidth(), radius = 14.dp) {
                            Row(Modifier.clickable { link = url; openLink(url) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Folder, null, tint = Neon.Magenta)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = Neon.Text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(LinkSources.serviceName(url), color = Neon.TextDim, fontSize = 11.sp)
                                }
                                IconButton({ saved = saved.filterNot { it.second == url }; vm.settings.savedLinks = saved }) {
                                    Icon(Icons.Default.Delete, "حذف", tint = Neon.TextDim)
                                }
                            }
                        }
                    }
                }
                return@Column
            }

            val (title, entries) = stack.last()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton({ stack = if (stack.size > 1) stack.dropLast(1) else emptyList() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Neon.Cyan)
                }
                Text(title, color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (saved.none { it.second == openedLink }) {
                    TextButton({
                        saved = saved + (stack.first().first + " • " + LinkSources.fileNameFromUrl(openedLink).take(24) to openedLink)
                        vm.settings.savedLinks = saved
                    }) { Text("★ حفظ الرابط", color = Neon.Magenta) }
                }
                val files = entries.filterIsInstance<LinkEntry.FileItem>().filter { isGameFile(it.name) && done[it.name] == null }
                if (files.size > 1) TextButton({ files.forEach { download(it, false) } }) { Text("تنزيل الكل (${files.size})", color = Neon.Cyan) }
            }
            val shown = entries.filter { it is LinkEntry.FolderItem || isGameFile(it.name) }
            if (shown.isEmpty()) Text("ماكو ألعاب مدعومة هنا.", color = Neon.TextDim)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(shown, key = { (if (it is LinkEntry.FolderItem) "d:" else "f:") + it.name }) { e ->
                    NeonPanel(Modifier.fillMaxWidth(), radius = 14.dp) {
                        when (e) {
                            is LinkEntry.FolderItem -> Row(Modifier.fillMaxWidth().clickable { openFolder(e) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Folder, null, tint = Neon.Magenta)
                                Spacer(Modifier.width(10.dp))
                                Text(e.name, color = Neon.Text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            }
                            is LinkEntry.FileItem -> Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val ext = e.name.substringAfterLast('.', "").lowercase()
                                    Text(GameSystem.fromExtension(ext)?.shortLabel ?: ext.uppercase(), color = Neon.Bg, fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Neon.Cyan).padding(horizontal = 6.dp, vertical = 2.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(e.name, color = Neon.Text, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (e.size > 0) Text("%.1f MB".format(e.size / 1048576f), color = Neon.TextDim, fontSize = 11.sp)
                                    }
                                    val p = progress[e.name]
                                    val d = done[e.name]
                                    when {
                                        p != null -> Text(if (p >= 0) "${(p * 100).toInt()}%" else "…", color = Neon.Cyan)
                                        d != null -> Text(d, color = if (d.startsWith("✓")) Color(0xFF39FF14) else Color(0xFFFF5252), fontSize = 12.sp,
                                            maxLines = 2, modifier = Modifier.widthIn(max = 160.dp))
                                        vm.isDownloaded(e.name) -> Text("✓ موجودة", color = Color(0xFF39FF14), fontSize = 12.sp)
                                        else -> Button({ download(e, true) }, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) {
                                            Text("تنزيل وتشغيل", color = Neon.Bg, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                progress[e.name]?.let { p ->
                                    if (p >= 0) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = Neon.Cyan)
                                    else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Cyan)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isGameFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in GameSystem.allExtensions || ext == "zip"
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
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Neon16 GX", style = Neon.glowText)
            Text("تطوير: مهند سات لنك", color = Neon.Magenta, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            DeveloperBadge(Modifier.fillMaxWidth(), height = 64.dp)
            Text("المحاكيات", color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            GameSystem.entries.forEach { Text("• ${it.label}", color = Neon.Text, fontSize = 15.sp) }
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
private fun UpdateDialog(
    r: com.neon16.gx.data.Updater.Release, progress: Float?, error: String?,
    onUpdate: () -> Unit, onLater: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (progress == null) onLater() },
        containerColor = Neon.SurfaceHi,
        title = { Text("اكو تحديث جديد ${r.tag}", color = Neon.Cyan, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("نسختك: ${BuildConfig.VERSION_NAME}", color = Neon.TextDim, fontSize = 13.sp)
                if (r.notes.isNotBlank()) Box(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                    Text(r.notes, color = Neon.Text, fontSize = 13.sp)
                }
                if (r.size > 0) Text("الحجم: %.1f MB".format(r.size / 1048576f), color = Neon.TextDim, fontSize = 12.sp)
                progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = Neon.Cyan) }
                error?.let { Text(it, color = Neon.Magenta, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(onClick = onUpdate, enabled = progress == null, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) {
                Text(if (progress == null) "تحديث" else "ينزل…", color = Neon.Bg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { if (progress == null) TextButton(onLater) { Text("لاحقاً", color = Neon.TextDim) } },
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

package com.neon16.gx

import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.neon16.gx.core.ConsoleSystem
import com.neon16.gx.data.Game
import com.neon16.gx.data.GameLibrary
import com.neon16.gx.data.Settings
import com.neon16.gx.data.Storage
import com.neon16.gx.net.LanClient
import com.neon16.gx.net.RemoteGame
import com.neon16.gx.net.ServerClient
import com.neon16.gx.net.ServerInfo
import com.neon16.gx.ui.NeonBox
import com.neon16.gx.ui.NeonCyan
import com.neon16.gx.ui.NeonGreen
import com.neon16.gx.ui.NeonOrange
import com.neon16.gx.ui.NeonPalette
import com.neon16.gx.ui.NeonPink
import com.neon16.gx.ui.NeonPurple
import com.neon16.gx.ui.NeonTheme
import com.neon16.gx.ui.NeonYellow
import com.neon16.gx.ui.VirtualGamepad
import com.neon16.gx.ui.neonPanel
import com.neon16.gx.core.PadButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

enum class Screen(val title: String, val icon: ImageVector) {
    HOME("الرئيسية", Icons.Filled.Home),
    LIBRARY("المكتبة", Icons.AutoMirrored.Filled.List),
    DOWNLOADS("التنزيلات", Icons.Filled.Refresh),
    ONLINE("السيرفر", Icons.Filled.Share),
    LAN("يد تحكم لاسلكية", Icons.Filled.AccountCircle),
    FAVORITES("المفضلة", Icons.Filled.Star),
    HISTORY("السجل", Icons.Filled.DateRange),
    SAVES("حفظ واستئناف", Icons.Filled.Done),
    THEMES("الثيمات", Icons.Filled.Edit),
    SETTINGS("الإعدادات", Icons.Filled.Settings),
    ABOUT("حول", Icons.Filled.Info),
}

class MainActivity : ComponentActivity() {
    private lateinit var library: GameLibrary
    private lateinit var settings: Settings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = GameLibrary(this)
        settings = Settings(this)
        setContent { App() }
    }

    @Composable
    private fun App() {
        var theme by remember { mutableIntStateOf(settings.theme) }
        var name by remember { mutableStateOf(settings.interfaceName) }
        var screen by remember { mutableStateOf(Screen.HOME) }
        var games by remember { mutableStateOf(emptyList<Game>()) }
        var notice by remember { mutableStateOf("") }
        var importing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val accent = Color(Settings.THEMES[theme].second)

        fun refresh() {
            scope.launch { games = withContext(Dispatchers.IO) { library.all() } }
        }

        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) { library.migrateLegacy() }
            refresh()
        }
        // Reload after returning from a game (play counts, last played).
        val owner = LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) refresh() }
            owner.lifecycle.addObserver(obs)
            onDispose { owner.lifecycle.removeObserver(obs) }
        }
        LaunchedEffect(notice) { if (notice.isNotEmpty()) { delay(4000); notice = "" } }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            importing = true
            scope.launch {
                val results = withContext(Dispatchers.IO) { uris.map { library.importUri(it) } }
                importing = false
                val ok = results.count { it.isSuccess }
                val err = results.firstOrNull { it.isFailure }?.exceptionOrNull()?.message
                notice = buildString {
                    append("تم استيراد $ok من ${uris.size}")
                    if (err != null) append(" — $err")
                }
                refresh()
                screen = Screen.LIBRARY
            }
        }
        val importRoms = { picker.launch(arrayOf("*/*")) }

        BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }

        NeonTheme(accent) {
            BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
                val wide = maxWidth > 700.dp
                Column(Modifier.fillMaxSize()) {
                    Header(name, accent, games.size)
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        if (wide) Sidebar(screen, accent) { screen = it }
                        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp)) {
                            if (!wide) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                                    items(Screen.entries) { s ->
                                        FilterChip(selected = s == screen, onClick = { screen = s }, label = { Text(s.title) })
                                    }
                                }
                            }
                            if (notice.isNotEmpty()) Text(notice, color = accent, modifier = Modifier.padding(bottom = 6.dp))
                            if (importing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 6.dp))
                            Box(Modifier.weight(1f)) {
                                when (screen) {
                                    Screen.HOME -> Home(theme, games) { screen = it }
                                    Screen.LIBRARY -> GameList(games, accent, "مكتبتك فارغة — استورد ألعاب SNES أو NES أو سيجا", importRoms, ::refresh, showFilters = true)
                                    Screen.FAVORITES -> GameList(games.filter { it.favorite }, accent, "لا توجد ألعاب مفضلة بعد — اضغط ★ على أي لعبة", null, ::refresh)
                                    Screen.HISTORY -> GameList(games.filter { it.lastPlayed > 0 }.sortedByDescending { it.lastPlayed }, accent, "لم تلعب أي لعبة بعد", null, ::refresh, sortRecent = true)
                                    Screen.SAVES -> SavesScreen(games, accent)
                                    Screen.ONLINE, Screen.DOWNLOADS -> ServerScreen(accent, onImported = { refresh() }, goSettings = { screen = Screen.SETTINGS })
                                    Screen.LAN -> LanPadScreen(accent)
                                    Screen.THEMES -> ThemesScreen(theme, name, { theme = it; settings.theme = it }, { name = it; settings.interfaceName = it })
                                    Screen.SETTINGS -> SettingsScreen(accent)
                                    Screen.ABOUT -> AboutScreen(accent)
                                }
                            }
                        }
                    }
                    Footer(accent)
                }
            }
        }
    }

    // ---- chrome ------------------------------------------------------------------------------

    @Composable
    private fun Header(name: String, accent: Color, count: Int) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🎮", fontSize = 30.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = accent, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Text("SNES • NES • SEGA  —  $count لعبة", color = Color.LightGray, fontSize = 12.sp)
            }
            val serverSet = settings.serverUrl.isNotEmpty()
            Text(if (serverSet) "☁ متصل بالسيرفر" else "☁ بدون سيرفر", color = if (serverSet) NeonGreen else Color.Gray, fontSize = 12.sp)
        }
    }

    @Composable
    private fun Sidebar(current: Screen, accent: Color, onSelect: (Screen) -> Unit) {
        Column(
            Modifier.width(220.dp).fillMaxHeight().padding(start = 12.dp, bottom = 8.dp).neonPanel(accent, glow = false)
                .padding(8.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Screen.entries.forEachIndexed { i, s ->
                val selected = s == current
                val c = NeonPalette[i % NeonPalette.size]
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (selected) Modifier.neonPanel(accent, radius = 12.dp, glow = false, selected = true) else Modifier)
                        .clickable { onSelect(s) }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(s.icon, null, tint = c, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(s.title, color = Color.White, fontSize = 15.sp)
                }
            }
        }
    }

    @Composable
    private fun Footer(accent: Color) {
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🕒 " + DateFormat.getTimeFormat(this@MainActivity).format(now), color = Color.White)
            Spacer(Modifier.weight(1f))
            listOf("A" to "اختيار", "B" to "رجوع", "X" to "الخيارات", "Y" to "البحث").forEachIndexed { i, (k, v) ->
                val c = listOf(NeonGreen, Color(0xFFFF1744), NeonCyan, NeonYellow)[i]
                Text("($k)", color = c, fontWeight = FontWeight.Bold)
                Text(" $v   ", color = Color.LightGray, fontSize = 12.sp)
            }
        }
    }

    // ---- home --------------------------------------------------------------------------------

    @Composable
    private fun Home(theme: Int, games: List<Game>, go: (Screen) -> Unit) {
        val last = games.filter { it.lastPlayed > 0 }.maxByOrNull { it.lastPlayed }
        val tiles = listOf(
            Triple(if (last != null) "متابعة: ${last.title}" else "تشغيل لعبة", "▶", Screen.LIBRARY),
            Triple("المكتبة", "▤", Screen.LIBRARY),
            Triple("العب أونلاين", "◎", Screen.ONLINE),
            Triple("تنزيل الألعاب", "⇩", Screen.DOWNLOADS),
            Triple("المفضلة", "★", Screen.FAVORITES),
            Triple("حفظ واستئناف", "▣", Screen.SAVES),
            Triple("الإعدادات", "⚙", Screen.SETTINGS),
            Triple("الثيمات والمظهر", "◈", Screen.THEMES),
        )
        val colors = listOf(NeonPurple, NeonCyan, NeonGreen, NeonOrange, NeonYellow, NeonCyan, NeonPink, NeonPurple)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(4.dp),
        ) {
            items(tiles.size) { i ->
                val (label, icon, target) = tiles[i]
                val c = if (theme == 0) colors[i] else Color(Settings.THEMES[theme].second)
                NeonBox(c, Modifier.fillMaxWidth().height(130.dp), onClick = {
                    if (i == 0 && last != null) GameActivity.launch(this@MainActivity, last.id) else go(target)
                }) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(icon, color = c, fontSize = 40.sp)
                        Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    // ---- library -----------------------------------------------------------------------------

    @Composable
    private fun GameList(
        games: List<Game>,
        accent: Color,
        empty: String,
        onImport: (() -> Unit)?,
        refresh: () -> Unit,
        showFilters: Boolean = false,
        sortRecent: Boolean = false,
    ) {
        var query by remember { mutableStateOf("") }
        var filter by remember { mutableStateOf<ConsoleSystem?>(null) }
        var toDelete by remember { mutableStateOf<Game?>(null) }
        val scope = rememberCoroutineScope()
        val shown = games
            .filter { filter == null || it.system == filter }
            .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
            .let { if (sortRecent) it else it.sortedBy { g -> g.title.lowercase() } }

        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("بحث") }, singleLine = true, modifier = Modifier.weight(1f))
                if (onImport != null) Button(onClick = onImport) { Text("استيراد ألعاب") }
            }
            if (showFilters) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    FilterChip(filter == null, { filter = null }, { Text("الكل") })
                    ConsoleSystem.entries.forEach { s -> FilterChip(filter == s, { filter = s }, { Text(s.label) }) }
                }
            }
            if (shown.isEmpty()) {
                Text(empty, color = Color.Gray, modifier = Modifier.padding(24.dp))
                if (onImport != null) Text("الصيغ المدعومة: ${ConsoleSystem.allExtensions.sorted().joinToString(" ") { ".$it" }} و .zip", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp))
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(250.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                items(shown, key = { it.id }) { g ->
                    val c = Color(g.system.color)
                    NeonBox(c, Modifier.fillMaxWidth(), onClick = { GameActivity.launch(this@MainActivity, g.id) }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(g.system.label, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.background(c, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(g.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                            Text(
                                if (g.lastPlayed > 0) "آخر لعب: ${DateFormat.getDateFormat(this@MainActivity).format(Date(g.lastPlayed))} • ${g.playCount} مرة" else "لم تُلعب بعد",
                                color = Color.Gray, fontSize = 12.sp,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { GameActivity.launch(this@MainActivity, g.id) }) {
                                    Icon(Icons.Filled.PlayArrow, null); Text("تشغيل")
                                }
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) { library.update(g.id) { it.copy(favorite = !it.favorite) }; withContext(Dispatchers.Main) { refresh() } }
                                }) { Text(if (g.favorite) "★" else "☆", color = NeonYellow, fontSize = 20.sp) }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { toDelete = g }) { Text("حذف", color = Color(0xFFFF5252)) }
                            }
                        }
                    }
                }
            }
        }
        toDelete?.let { g ->
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text("حذف ${g.title}؟") },
                text = { Text("سيتم حذف اللعبة وملفات الحفظ الخاصة بها من الجهاز.") },
                confirmButton = {
                    TextButton(onClick = {
                        toDelete = null
                        scope.launch(Dispatchers.IO) { library.remove(g); withContext(Dispatchers.Main) { refresh() } }
                    }) { Text("حذف") }
                },
                dismissButton = { TextButton(onClick = { toDelete = null }) { Text("إلغاء") } },
            )
        }
    }

    @Composable
    private fun SavesScreen(games: List<Game>, accent: Color) {
        val withSaves = games.mapNotNull { g ->
            val states = (0..3).map { Storage.stateFile(this, g.id, it) }.filter { it.exists() }
            val sram = Storage.sramFile(this, g.id).exists()
            if (states.isEmpty() && !sram) null else Triple(g, states, sram)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("الحفظ التلقائي مفعّل: عند الخروج من اللعبة تُحفظ الجلسة وتُستأنف تلقائياً. حفظ البطارية (SRAM) يُحفظ كل 30 ثانية.", color = Color.LightGray, fontSize = 13.sp)
            }
            if (withSaves.isEmpty()) item { Text("لا توجد ملفات حفظ بعد", color = Color.Gray, modifier = Modifier.padding(24.dp)) }
            items(withSaves, key = { it.first.id }) { (g, states, sram) ->
                NeonBox(Color(g.system.color), Modifier.fillMaxWidth(), onClick = { GameActivity.launch(this@MainActivity, g.id) }) {
                    Column {
                        Text(g.title, color = Color.White, fontWeight = FontWeight.Bold)
                        val labels = states.map { f -> if (f.name == "slot0.state") "تلقائي" else "خانة " + f.name.filter { it.isDigit() } }
                        Text((labels + if (sram) listOf("حفظ داخلي") else emptyList()).joinToString(" • "), color = Color.Gray, fontSize = 12.sp)
                        Text("اضغط للاستئناف", color = accent, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    // ---- server ------------------------------------------------------------------------------

    @Composable
    private fun ServerScreen(accent: Color, onImported: () -> Unit, goSettings: () -> Unit) {
        val url = settings.serverUrl
        var info by remember { mutableStateOf<ServerInfo?>(null) }
        var error by remember { mutableStateOf("") }
        var loading by remember { mutableStateOf(false) }
        var catalog by remember { mutableStateOf(emptyList<RemoteGame>()) }
        var progress by remember { mutableStateOf<Pair<String, Float>?>(null) }
        var filter by remember { mutableStateOf<ConsoleSystem?>(null) }
        val scope = rememberCoroutineScope()

        fun load() {
            if (url.isEmpty()) return
            loading = true; error = ""
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        val c = ServerClient(url, settings.serverToken)
                        c.status() to c.games()
                    }
                }
                loading = false
                r.onSuccess { info = it.first; catalog = it.second }.onFailure { info = null; error = it.message ?: it.toString() }
            }
        }
        LaunchedEffect(url) { load() }

        Column(Modifier.fillMaxSize()) {
            if (url.isEmpty()) {
                NeonBox(accent, Modifier.fillMaxWidth()) {
                    Column {
                        Text("لم يتم ربط سيرفر بعد", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("ضع رابط سيرفرك في الإعدادات (مثال: https://my-server.com أو http://192.168.1.10:8080)", color = Color.LightGray)
                        Button(onClick = goSettings) { Text("فتح الإعدادات") }
                    }
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(info?.name ?: url, color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            loading -> "جارٍ الاتصال…"
                            info != null -> "● متصل" + (info?.motd?.takeIf { it.isNotEmpty() }?.let { " — $it" } ?: "")
                            error.isNotEmpty() -> "✕ $error"
                            else -> ""
                        },
                        color = if (info != null) NeonGreen else if (error.isNotEmpty()) Color(0xFFFF5252) else Color.Gray, fontSize = 13.sp,
                    )
                }
                OutlinedButton(onClick = { load() }) { Text("تحديث") }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
            progress?.let { (title, p) ->
                Text("تنزيل: $title", color = Color.White, fontSize = 13.sp)
                if (p >= 0) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                FilterChip(filter == null, { filter = null }, { Text("الكل (${catalog.size})") })
                ConsoleSystem.entries.forEach { s -> FilterChip(filter == s, { filter = s }, { Text("${s.label} (${catalog.count { it.system == s }})") }) }
            }
            if (info != null && catalog.isEmpty()) Text("لا توجد ألعاب في كتالوج السيرفر", color = Color.Gray)
            LazyVerticalGrid(GridCells.Adaptive(250.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(catalog.filter { filter == null || it.system == filter }, key = { it.system.id + it.id }) { rg ->
                    NeonBox(Color(rg.system.color), Modifier.fillMaxWidth()) {
                        Column {
                            Text(rg.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                rg.system.arabicName + (if (rg.size > 0) " • ${"%.1f".format(rg.size / 1048576f)} MB" else ""),
                                color = Color.Gray, fontSize = 12.sp,
                            )
                            if (rg.description.isNotEmpty()) Text(rg.description, color = Color.LightGray, fontSize = 12.sp, maxLines = 2)
                            Button(
                                enabled = progress == null,
                                onClick = {
                                    progress = rg.title to 0f
                                    scope.launch {
                                        val r = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val tmp = File(cacheDir, "dl_" + rg.fileName.replace('/', '_'))
                                                ServerClient(url, settings.serverToken).download(rg, tmp) { p ->
                                                    scope.launch(Dispatchers.Main) { progress = rg.title to p }
                                                }
                                                library.importFile(tmp, rg.fileName).getOrThrow()
                                            }
                                        }
                                        progress = null
                                        r.onSuccess { g ->
                                            library.update(g.id) { it.copy(title = rg.title) }
                                            onImported()
                                            GameActivity.launch(this@MainActivity, g.id)
                                        }.onFailure { error = "فشل التنزيل: ${it.message}" }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(rg.system.color)),
                            ) { Text("تنزيل وتشغيل") }
                        }
                    }
                }
            }
        }
    }

    // ---- LAN pad -----------------------------------------------------------------------------

    @Composable
    private fun LanPadScreen(accent: Color) {
        var host by remember { mutableStateOf(settings.lastLanHost) }
        var status by remember { mutableStateOf("") }
        var connected by remember { mutableStateOf(false) }
        var found by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
        var searching by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val client = remember { LanClient { msg -> runOnUiThread { status = msg; if (msg == "انقطع الاتصال") connected = false } } }
        DisposableEffect(Unit) { onDispose { client.disconnect() } }

        fun connect(ip: String) {
            status = "جارٍ الاتصال بـ $ip…"
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { client.connect(ip, settings.playerName) } }
                r.onSuccess { settings.lastLanHost = ip; connected = true }.onFailure { status = "تعذر الاتصال: ${it.message}" }
            }
        }

        if (connected) {
            Box(Modifier.fillMaxSize()) {
                VirtualGamepad(
                    faceButtons = ConsoleSystem.SNES.faceButtons,
                    shoulders = true,
                    accent = accent,
                    opacity = 1f,
                    vibrate = settings.vibration,
                    onKey = { a, k -> client.send(a, k) },
                ) {
                    Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🎮 اللاعب 2", color = accent, fontWeight = FontWeight.Bold)
                        Text(status, color = Color.LightGray, fontSize = 12.sp)
                        TextButton(onClick = { client.disconnect(); connected = false }) { Text("قطع الاتصال") }
                    }
                }
            }
            return
        }

        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            NeonBox(accent, Modifier.fillMaxWidth()) {
                Column {
                    Text("حوّل هذا الجهاز إلى يد تحكم للاعب الثاني", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("1) على الجهاز الأول: شغّل اللعبة ← القائمة ← «استقبال لاعب ثانٍ عبر Wi-Fi»\n2) هنا: ابحث عن الجهاز أو اكتب عنوانه ثم اتصل.\nيجب أن يكون الجهازان على نفس شبكة Wi-Fi.", color = Color.LightGray, fontSize = 13.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !searching, onClick = {
                    searching = true
                    scope.launch {
                        found = withContext(Dispatchers.IO) { LanClient.discover() }
                        searching = false
                        if (found.isEmpty()) status = "لم يتم العثور على أجهزة — اكتب العنوان يدوياً"
                    }
                }) { Text(if (searching) "جارٍ البحث…" else "بحث عن أجهزة") }
            }
            found.forEach { (ip, title) ->
                NeonBox(NeonGreen, Modifier.fillMaxWidth(), onClick = { connect(ip) }) {
                    Text("$title — $ip", color = Color.White)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(host, { host = it }, label = { Text("عنوان IP للجهاز المضيف") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(enabled = host.isNotBlank(), onClick = { connect(host.trim()) }) { Text("اتصال") }
            }
            if (status.isNotEmpty()) Text(status, color = accent)
        }
    }

    // ---- settings / themes / about -----------------------------------------------------------

    @Composable
    private fun ThemesScreen(theme: Int, name: String, setTheme: (Int) -> Unit, setName: (String) -> Unit) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, setName, label = { Text("اسم الواجهة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("لون الواجهة", color = Color.White, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Settings.THEMES.forEachIndexed { i, (label, color) ->
                    NeonBox(Color(color), Modifier.width(110.dp).height(70.dp), selected = i == theme, onClick = { setTheme(i) }) {
                        Text(label, color = Color(color), modifier = Modifier.align(Alignment.Center), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text("فلتر الصورة داخل اللعبة", color = Color.White, fontWeight = FontWeight.Bold)
            var shader by remember { mutableIntStateOf(settings.shader) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Settings.SHADERS.forEachIndexed { i, s -> FilterChip(shader == i, { shader = i; settings.shader = i }, { Text(s) }) }
            }
            var opacity by remember { mutableFloatStateOf(settings.padOpacity) }
            Text("شفافية أزرار اللمس: ${(opacity * 100).toInt()}%", color = Color.White)
            Slider(opacity, { opacity = it; settings.padOpacity = it }, valueRange = 0.2f..1f)
        }
    }

    @Composable
    private fun SettingsScreen(accent: Color) {
        var url by remember { mutableStateOf(settings.serverUrl) }
        var token by remember { mutableStateOf(settings.serverToken) }
        var player by remember { mutableStateOf(settings.playerName) }
        var vibration by remember { mutableStateOf(settings.vibration) }
        var autoSave by remember { mutableStateOf(settings.autoSave) }
        var audio by remember { mutableStateOf(settings.audio) }
        var test by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()

        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("السيرفر", color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(url, { url = it }, label = { Text("رابط السيرفر") }, placeholder = { Text("https://example.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(token, { token = it }, label = { Text("رمز الدخول (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    settings.serverUrl = ServerClient.normalize(url); settings.serverToken = token
                    url = settings.serverUrl
                    test = "جارٍ الاختبار…"
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { ServerClient(settings.serverUrl, token).status() } }
                        test = r.fold({ "✓ متصل: ${it.name} ${it.version}" }, { "✕ ${it.message}" })
                    }
                }) { Text("حفظ واختبار الاتصال") }
                if (url.isNotEmpty()) TextButton(onClick = { url = ""; settings.serverUrl = ""; test = "" }) { Text("إزالة") }
            }
            if (test.isNotEmpty()) Text(test, color = if (test.startsWith("✓")) NeonGreen else Color.LightGray)

            Text("اللعب", color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(player, { player = it; settings.playerName = it }, label = { Text("اسم اللاعب") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SwitchRow("اهتزاز عند الضغط", vibration) { vibration = it; settings.vibration = it }
            SwitchRow("حفظ واستئناف تلقائي", autoSave) { autoSave = it; settings.autoSave = it }
            SwitchRow("الصوت", audio) { audio = it; settings.audio = it }

            Text("ملفات BIOS (اختيارية)", color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("ألعاب Famicom Disk System (.fds) تحتاج ملف disksys.rom. ضعه في:\n${Storage.systemDir(this@MainActivity).absolutePath}", color = Color.LightGray, fontSize = 12.sp)
        }
    }

    @Composable
    private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, modifier = Modifier.weight(1f))
            Switch(value, onChange)
        }
    }

    @Composable
    private fun AboutScreen(accent: Color) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Neon16 GX ${packageManager.getPackageInfo(packageName, 0).versionName}", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("محاكي ألعاب كلاسيكية بواجهة نيون.", color = Color.White)
            ConsoleSystem.entries.forEach {
                Text("• ${it.arabicName} (${it.label}) — محرك ${it.coreName}", color = Color.LightGray)
            }
            Text("الواجهة الأمامية: LibretroDroid (GPLv3). المحركات من مشروع libretro.", color = Color.LightGray, fontSize = 12.sp)
            Text("لا يحتوي التطبيق على أي ألعاب تجارية. استخدم نسخاً تملكها أو ألعاباً مجانية (Homebrew).", color = Color.Gray, fontSize = 12.sp)
        }
    }
}

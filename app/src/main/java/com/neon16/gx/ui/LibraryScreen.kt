package com.neon16.gx.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.neon16.gx.data.Game
import com.neon16.gx.data.GameSystem

enum class LibraryMode(val title: String, val empty: String) {
    ALL("كل الألعاب", "المكتبة فارغة"),
    FAVORITES("المفضلة", "ما عندك ألعاب مفضلة بعد — اضغط مطولاً على أي لعبة واختر ★"),
    HISTORY("السجل", "ما لعبت أي لعبة بعد"),
}

@Composable
fun LibraryScreen(vm: LibraryViewModel, mode: LibraryMode, onPlay: (Game) -> Unit) {
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::addFolder)
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.addFiles(uris)
    }
    val source = when (mode) {
        LibraryMode.ALL -> vm.games
        LibraryMode.FAVORITES -> vm.favorites
        LibraryMode.HISTORY -> vm.history
    }
    val shown = source
        .filter { vm.systemFilter == null || it.system == vm.systemFilter }
        .filter { vm.query.isBlank() || it.title.contains(vm.query, ignoreCase = true) }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(140.dp),
            contentPadding = PaddingValues(4.dp, 4.dp, 4.dp, 96.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Toolbar(vm, mode, onAddFolder = { pickFolder.launch(null) }, onAddFiles = { pickFiles.launch(arrayOf("*/*")) })
            }

            if (mode == LibraryMode.ALL && vm.recent.isNotEmpty() && vm.query.isBlank() && vm.systemFilter == null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SectionTitle("آخر الألعاب")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(vm.recent, key = { "r" + it.uri }) { g ->
                                GameCard(g, Modifier.width(118.dp), onClick = { onPlay(g) }, onLong = { vm.details = g })
                            }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("كل الألعاب (${vm.games.size})") }
            }

            if (shown.isEmpty() && vm.scanning == null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (mode == LibraryMode.ALL && vm.games.isEmpty()) EmptyState({ pickFolder.launch(null) }, { pickFiles.launch(arrayOf("*/*")) })
                    else Text(mode.empty, color = Neon.TextDim, modifier = Modifier.padding(24.dp))
                }
            }

            items(shown, key = { it.uri }) { g -> GameCard(g, onClick = { onPlay(g) }, onLong = { vm.details = g }) }
        }

        vm.scanning?.let { ScanBar(it, Modifier.align(Alignment.BottomCenter)) }
        vm.loadingGame?.let { LoadingOverlay(it) }
    }
}

@Composable
private fun Toolbar(vm: LibraryViewModel, mode: LibraryMode, onAddFolder: () -> Unit, onAddFiles: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = vm.query, onValueChange = { vm.query = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("ابحث عن لعبة…") },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Neon.Cyan) },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Neon.Cyan, unfocusedBorderColor = Neon.Purple.copy(alpha = 0.5f),
                    focusedContainerColor = Neon.Surface, unfocusedContainerColor = Neon.Surface,
                ),
            )
            if (mode == LibraryMode.ALL) {
                IconButton(onClick = onAddFolder) { Icon(Icons.Default.CreateNewFolder, "إضافة مجلد", tint = Neon.Magenta) }
                IconButton(onClick = onAddFiles) { Icon(Icons.Default.NoteAdd, "إضافة ملفات", tint = Neon.Cyan) }
                IconButton(onClick = vm::rescanAll) { Icon(Icons.Default.Refresh, "إعادة الفحص", tint = Neon.Cyan) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonChip("الكل", vm.systemFilter == null) { vm.systemFilter = null }
            GameSystem.entries.filter { s -> vm.games.any { it.system == s } }.forEach { s ->
                NeonChip("${s.shortLabel} (${vm.games.count { it.system == s }})", vm.systemFilter == s) { vm.systemFilter = s }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))

/** Box art from libretro-thumbnails, trying each candidate URL until one exists. */
@Composable
fun CoverImage(game: Game, urls: List<String>, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    var attempt by remember(game.uri, game.dbName, urls) { mutableIntStateOf(0) }
    val request = remember(urls, attempt) {
        ImageRequest.Builder(context)
            .data(urls.getOrNull(attempt))
            .addHeader("User-Agent", "Mozilla/5.0 (Android) Neon16-GX")
            .build()
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = game.title,
        contentScale = contentScale,
        modifier = modifier,
        error = { CoverFallback(game) },
        loading = { CoverFallback(game) },
        onError = { st ->
            if (attempt < urls.lastIndex) attempt++
            else com.neon16.gx.CrashReporter.crumb("no art for '${game.title}': ${st.result.throwable.message}")
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameCard(game: Game, modifier: Modifier = Modifier, onClick: () -> Unit, onLong: () -> Unit) {
    Column(modifier.combinedClickable(onClick = onClick, onLongClick = onLong)) {
        NeonPanel(Modifier.fillMaxWidth().aspectRatio(0.72f), radius = 14.dp) {
            val urls = remember(game.uri, game.dbName) { game.coverUrls }
            CoverImage(game, urls, Modifier.fillMaxSize())
            Text(
                game.system.shortLabel,
                Modifier.align(Alignment.TopStart).padding(6.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Neon.Bg.copy(alpha = 0.75f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                color = Neon.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            )
            if (game.favorite) Text("★", color = Neon.Magenta, fontSize = 18.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(game.title, color = Neon.Text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
    }
}

@Composable
private fun CoverFallback(game: Game) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Neon.Purple.copy(alpha = 0.55f), Neon.Bg, Neon.Cyan.copy(alpha = 0.35f)))
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            game.title, color = Neon.Text, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
            fontSize = 14.sp, modifier = Modifier.padding(10.dp), maxLines = 4, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Box art + in-game screenshot + title screen, with play / favourite / remove. */
@Composable
fun GameDetailsDialog(vm: LibraryViewModel, game: Game, onPlay: (Game) -> Unit) {
    Dialog(onDismissRequest = { vm.details = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NeonPanel(Modifier.fillMaxWidth(0.94f).heightIn(max = 620.dp), glow = true) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(130.dp).aspectRatio(0.72f).clip(RoundedCornerShape(12.dp))) {
                        CoverImage(game, remember(game.uri) { game.coverUrls }, Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(game.title, color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("${game.system.label} • محرك ${game.system.core.label}", color = Neon.Cyan, fontSize = 12.sp)
                        Text(game.fileName + (game.innerName?.let { " › $it" } ?: ""), color = Neon.TextDim, fontSize = 11.sp, maxLines = 2)
                        Text("CRC32: ${game.crc}" + if (game.dbName != null) " • متعرَّف عليها ✓" else "", color = Neon.TextDim, fontSize = 11.sp)
                        if (game.playCount > 0) Text("لعبتها ${game.playCount} مرة", color = Neon.TextDim, fontSize = 11.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).aspectRatio(4f / 3f).clip(RoundedCornerShape(10.dp))) {
                        CoverImage(game, remember(game.uri) { game.titleUrls }, Modifier.fillMaxSize(), ContentScale.Fit)
                    }
                    Box(Modifier.weight(1f).aspectRatio(4f / 3f).clip(RoundedCornerShape(10.dp))) {
                        CoverImage(game, remember(game.uri) { game.snapUrls }, Modifier.fillMaxSize(), ContentScale.Fit)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { vm.details = null; onPlay(game) },
                        colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
                    ) { Icon(Icons.Default.PlayArrow, null, tint = Neon.Bg); Text("تشغيل", color = Neon.Bg, fontWeight = FontWeight.Bold) }
                    OutlinedButton(onClick = { vm.toggleFavorite(game) }) {
                        Text(if (game.favorite) "★ مفضلة" else "☆ للمفضلة", color = Neon.Magenta)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { vm.remove(game) }) { Text("إزالة", color = Neon.TextDim) }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onAddFolder: () -> Unit, onAddFiles: () -> Unit) {
    NeonPanel(Modifier.fillMaxWidth().padding(top = 24.dp), glow = true) {
        Column(Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.SportsEsports, null, tint = Neon.Magenta, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(12.dp))
            Text("المكتبة فارغة", color = Neon.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(
                "اختر المجلد اللي بيه ألعابك، والتطبيق يطلّع كل الألعاب اللي بداخله (وبالمجلدات الفرعية) ويتعرف عليها ويجيب أغلفتها تلقائياً.\n" +
                    "SNES: sfc smc • NES: nes fds • سيجا: md gen bin smd sms gg sg • و zip",
                color = Neon.TextDim, textAlign = TextAlign.Center, fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onAddFolder, colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) {
                    Text("اختيار مجلد الألعاب", color = Neon.Bg, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onAddFiles) { Text("اختيار ملفات", color = Neon.Cyan) }
            }
        }
    }
}

@Composable
private fun ScanBar(current: String, modifier: Modifier) {
    NeonPanel(modifier.padding(16.dp).fillMaxWidth(), radius = 14.dp) {
        Column(Modifier.padding(12.dp)) {
            Text("جاري فحص الألعاب…", color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(current, color = Neon.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Magenta, trackColor = Neon.Surface)
        }
    }
}

@Composable
private fun LoadingOverlay(title: String) {
    Box(Modifier.fillMaxSize().background(Neon.Bg.copy(alpha = 0.85f)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Neon.Cyan)
            Spacer(Modifier.height(12.dp))
            Text(title, color = Neon.Text)
        }
    }
}

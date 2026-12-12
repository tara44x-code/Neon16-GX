package com.neon16.gx.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neon16.gx.data.Game
import com.neon16.gx.data.GameSystem
import com.neon16.gx.data.LibraryRepository
import com.neon16.gx.data.Settings
import com.neon16.gx.device.DeviceProfile
import com.neon16.gx.device.DeviceProfiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = LibraryRepository(app)
    val settings = Settings(app)

    var games by mutableStateOf<List<Game>>(emptyList()); private set
    var scanning by mutableStateOf<String?>(null); private set
    var loadingGame by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null)
    var profile by mutableStateOf<DeviceProfile?>(null); private set
    var query by mutableStateOf("")
    var systemFilter by mutableStateOf<GameSystem?>(null)

    val visibleGames: List<Game>
        get() = games
            .filter { systemFilter == null || it.system == systemFilter }
            .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }

    val recent: List<Game> get() = games.filter { it.lastPlayed > 0 }.sortedByDescending { it.lastPlayed }.take(8)
    val favorites: List<Game> get() = games.filter { it.favorite }
    val history: List<Game> get() = games.filter { it.lastPlayed > 0 }.sortedByDescending { it.lastPlayed }

    /** Game whose details sheet is open. */
    var details by mutableStateOf<Game?>(null)

    private var prefetching: kotlinx.coroutines.Job? = null

    /** Saves every game's box art on the phone in the background, so the library works offline. */
    private fun prefetchCovers() {
        if (prefetching?.isActive == true) return
        val list = games
        prefetching = viewModelScope.launch(Dispatchers.IO) {
            com.neon16.gx.data.CoverStore.prefetch(getApplication(), list)
        }
    }

    /** Single files picked with the document picker (no folder needed). */
    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        uris.forEach { runCatching { app.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        viewModelScope.launch {
            scanning = "…"
            val added = repo.addFiles(uris)
            games = withContext(Dispatchers.IO) { repo.load() }
            scanning = null
            prefetchCovers()
            error = if (added.isEmpty()) "ما لكينا ألعاب مدعومة بالملفات المختارة" else "تمت إضافة ${added.size} لعبة 🎮"
        }
    }

    fun toggleFavorite(game: Game) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.update(game.uri) { it.copy(favorite = !it.favorite) } }
            games = games.map { if (it.uri == game.uri) it.copy(favorite = !it.favorite) else it }
            details = details?.let { d -> games.firstOrNull { it.uri == d.uri } }
        }
    }

    fun remove(game: Game) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.remove(game) }
            games = games.filterNot { it.uri == game.uri }
            details = null
        }
    }

    /** Downloads one file from a share link into the app and adds the game(s) it holds. */
    fun downloadLink(file: com.neon16.gx.net.LinkEntry.FileItem, onProgress: (Float) -> Unit, onDone: (Result<List<Game>>) -> Unit) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(app.filesDir, "roms").apply { mkdirs() }
                    val saved = com.neon16.gx.net.LinkSources.download(file, dir) { p -> viewModelScope.launch { onProgress(p) } }
                    val added = repo.addDownloaded(saved, com.neon16.gx.data.TitleMatch.base(saved.name))
                    if (added.isEmpty() && saved.exists()) {
                        saved.delete()
                        throw IllegalStateException("الملف مو لعبة مدعومة")
                    }
                    added
                }
            }
            if (r.isSuccess) {
                games = withContext(Dispatchers.IO) { repo.load() }
                prefetchCovers()
            }
            onDone(r)
        }
    }

    /** True if a file with this name was already downloaded into the app. */
    fun isDownloaded(name: String): Boolean =
        games.any { it.isLocal && (it.fileName.equals(name, true) || it.fileName.equals(name.substringBeforeLast('.') + ".zip", true)) }

    init {
        viewModelScope.launch {
            games = withContext(Dispatchers.IO) { repo.load() }
            profile = withContext(Dispatchers.Default) { DeviceProfiler.get(getApplication()) }
            prefetchCovers()
        }
    }

    fun addFolder(uri: Uri) {
        val app = getApplication<Application>()
        app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        settings.romFolders = settings.romFolders + uri.toString()
        scan(listOf(uri), quiet = false)
    }

    /** Manual refresh: also re-identifies games that weren't recognized before. */
    fun rescanAll() = scan(settings.romFolders.map(Uri::parse), quiet = false)

    /** Runs silently whenever the app comes to the foreground: picks up new / deleted games. */
    fun autoScan() = scan(settings.romFolders.map(Uri::parse), quiet = true)

    private var busy = false

    private fun scan(folders: List<Uri>, quiet: Boolean = false) {
        if (busy || folders.isEmpty()) return
        busy = true
        viewModelScope.launch {
            if (!quiet) scanning = "…"
            val before = withContext(Dispatchers.IO) { repo.load().map { it.uri }.toSet() }
            try {
                folders.forEach { f ->
                    games = repo.scan(f, reidentify = !quiet) { name -> scanning = name }
                }
                val added = games.count { it.uri !in before }
                if (quiet && added > 0) error = "تمت إضافة $added لعبة جديدة 🎮"
            } catch (e: Exception) {
                if (!quiet) error = "تعذر فحص المجلد: ${e.message}"
            } finally {
                scanning = null
                busy = false
            }
            prefetchCovers()
        }
    }

    /** Game waiting for the "continue / start over" choice. */
    var resumePrompt by mutableStateOf<Pair<Game, Long>?>(null)

    /** Opens a game; if it has a saved resume point, asks first. */
    fun play(game: Game, onReady: (Game, File, Boolean) -> Unit) {
        val auto = com.neon16.gx.game.GameActivity.stateFile(getApplication(), game, com.neon16.gx.game.GameActivity.AUTO_SLOT)
        if (settings.autoResume && auto.exists() && auto.length() > 0) resumePrompt = game to auto.lastModified()
        else launch(game, resume = false, onReady = onReady)
    }

    fun launch(game: Game, resume: Boolean, onReady: (Game, File, Boolean) -> Unit) {
        if (loadingGame != null) return
        com.neon16.gx.data.BiosStore.missingMessage(getApplication(), game.system)?.let { error = it; return }
        if (game.system == GameSystem.NEO_GEO && game.setName == null &&
            com.neon16.gx.data.NeoGeo.resolveSet(getApplication(), game.fileName) == null) {
            error = "ما عرفنا لعبة Neo Geo من اسم الملف «${game.fileName}». محاكي FinalBurn Neo يحتاج اسم المجموعة الأصلي مثل mslug.zip أو kof98.zip — رجّع اسم الملف الأصلي."
            return
        }
        viewModelScope.launch {
            loadingGame = game.title
            try {
                val rom = repo.prepareRom(game)
                withContext(Dispatchers.IO) { repo.markPlayed(game) }
                games = games.map { if (it.uri == game.uri) it.copy(lastPlayed = System.currentTimeMillis()) else it }
                onReady(game, rom, resume)
            } catch (e: Exception) {
                error = "تعذر فتح اللعبة: ${e.message}"
            } finally {
                loadingGame = null
            }
        }
    }
}

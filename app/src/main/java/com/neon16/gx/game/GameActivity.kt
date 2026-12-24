package com.neon16.gx.game

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.neon16.gx.CrashReporter
import com.neon16.gx.data.AspectMode
import com.neon16.gx.data.CheatRepository
import com.neon16.gx.data.Game
import com.neon16.gx.data.GameSystem
import com.neon16.gx.data.PadTarget
import com.neon16.gx.data.Settings
import com.neon16.gx.data.TouchMode
import com.neon16.gx.device.DeviceProfile
import com.neon16.gx.device.DeviceProfiler
import com.neon16.gx.device.Tier
import com.neon16.gx.ui.Neon
import com.neon16.gx.ui.NeonTheme
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.LibretroDroid
import com.swordfish.libretrodroid.Variable
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.view.PixelCopy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.neon16.gx.data.MediaSaver
import com.neon16.gx.data.TitleMatch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.File

class GameActivity : ComponentActivity(), InputManager.InputDeviceListener {

    companion object {
        private const val EXTRA_GAME = "game"
        private const val EXTRA_ROM = "rom"
        const val AUTO_SLOT = 0

        private const val EXTRA_RESUME = "resume"

        /** [resume]: continue from the last exit point (true) or start the game fresh (false). */
        fun start(context: Context, game: Game, rom: File, resume: Boolean = false) {
            context.startActivity(
                Intent(context, GameActivity::class.java)
                    .putExtra(EXTRA_GAME, game.toJson().toString())
                    .putExtra(EXTRA_ROM, rom.absolutePath)
                    .putExtra(EXTRA_RESUME, resume)
            )
        }

        /** The widescreen core is not used: LibretroDroid draws its wider frames incorrectly (split picture). */
        @Suppress("UNUSED_PARAMETER")
        fun usesWideCore(settings: Settings, game: Game) = false

        fun statesDir(context: Context) = File(context.filesDir, "states").apply { mkdirs() }

        /** Thumbnail saved next to a state file. */
        fun thumbFile(state: File) = File(state.path + ".png")

        /** States from the normal and the widescreen core are not compatible, so they are stored apart. */
        fun stateFile(context: Context, game: Game, slot: Int, wide: Boolean = usesWideCore(Settings(context), game)) =
            File(statesDir(context), "${game.crc}${if (wide) "_w" else ""}_$slot.state")
    }

    private lateinit var retroView: GLRetroView
    private lateinit var game: Game
    private lateinit var romPath: String
    private lateinit var settings: Settings
    private lateinit var profile: DeviceProfile
    private lateinit var cheats: CheatRepository
    private lateinit var sramFile: File
    private var wideCore = false

    @Volatile private var coreReady = false
    private var rewindEnabled = false
    private val rewindBuffer = ArrayDeque<ByteArray>()
    private var rewindMax = 30
    @Volatile private var rewinding = false

    private var fastForward by mutableStateOf(false)
    private var gamepadName by mutableStateOf<String?>(null)
    private var touchOverride by mutableStateOf<Boolean?>(null)   // set from the pause menu for this session

    // ---------- Move buttons (macros) ----------
    private var macros by mutableStateOf<List<com.neon16.gx.data.Macro>>(emptyList())
    private var activeFighter by mutableStateOf("")
    private var fighterPicker by mutableStateOf(false)
    private val activeMacros get() = macros.filter { it.fighter == activeFighter }

    private fun setActiveFighter(f: String) {
        activeFighter = f
        com.neon16.gx.data.MacroStore.saveActive(this, game.crc, f)
    }
    private var macroPanelOpen by mutableStateOf(false)
    private var facingRight by mutableStateOf(true)
    private var playingMacro by mutableStateOf<String?>(null)
    private var recordingMacro by mutableStateOf(false)
    private var recordedMacro by mutableStateOf<com.neon16.gx.data.Macro?>(null)
    @Volatile private var macroRecorder: MacroRecorder? = null
    private var bindCallback: ((Int) -> Unit)? = null
    private val macroPlayer by lazy {
        MacroPlayer(
            sendKey = { code, pressed ->
                if (coreReady) retroView.sendKeyEvent(if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code)
            },
            sendDpad = { x, y -> if (coreReady) retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, x, y) },
            facingRight = { facingRight },
        )
    }

    private fun playMacro(id: String) {
        val m = macros.firstOrNull { it.id == id } ?: return
        playMacro(m)
    }

    private fun playMacro(m: com.neon16.gx.data.Macro) {
        if (!coreReady || m.steps.isEmpty()) return
        playingMacro = m.id
        macroPlayer.play(m) { runOnUiThread { if (playingMacro == m.id) playingMacro = null } }
    }

    // ---------- Automatic facing ----------
    private var facingProfile by mutableStateOf(com.neon16.gx.data.FacingProfile())
    private var facingLearner by mutableStateOf<com.neon16.gx.data.FacingLearner?>(null)
    private var learnLeft by mutableStateOf(0)
    private var learnRight by mutableStateOf(0)
    @Volatile private var facingTracker: com.neon16.gx.data.FacingTracker? = null
    private val ramBuf = ByteArray(256 * 1024)
    private val ramLock = Any()

    /** Reads the console's work RAM into [ramBuf]; returns its length (0 = this core doesn't share it). */
    private fun readRam(): Int =
        if (!coreReady) 0 else runCatching { com.swordfish.libretrodroid.LibretroDroid.readMemory(2, ramBuf) }.getOrDefault(0)

    private fun saveFacing(p: com.neon16.gx.data.FacingProfile) {
        facingProfile = p
        facingTracker = if (p.learned) com.neon16.gx.data.FacingTracker(p.candidates) else null
        com.neon16.gx.data.FacingStore.save(this, game.crc, p)
    }

    private fun flipFacing() {
        facingRight = !facingRight
        // With auto on, a hand flip means the guess was wrong: teach the tracker.
        val t = facingTracker
        if (facingProfile.auto && t != null) {
            val onLeft = facingRight
            lifecycleScope.launch(Dispatchers.Default) {
                synchronized(ramLock) { val n = readRam(); if (n > 0) t.correct(ramBuf, n, onLeft) }
            }
        }
    }

    private fun facingSample(playerOnLeft: Boolean) {
        val l = facingLearner ?: return
        synchronized(ramLock) {
            val n = readRam()
            if (n <= 0) {
                facingLearner = null
                message = "هذا المحاكي ما يسمح بقراءة ذاكرة اللعبة، استعمل زر ⇄ باليد"
                return
            }
            l.add(ramBuf.copyOf(n), playerOnLeft)
        }
        learnLeft = l.leftCount; learnRight = l.rightCount
    }

    private fun finishFacingLearn(save: Boolean) {
        val l = facingLearner ?: return
        facingLearner = null
        if (save) {
            val c = l.candidates()
            if (c.isEmpty()) {
                message = "ما لكيت مكان الاتجاه — عيد التعليم، وخذ اللقطات بنفس الجولة وبأماكن مختلفة"
            } else {
                saveFacing(facingProfile.copy(candidates = c, auto = true))
                message = "✓ تعلّم الاتجاه — هسه ⇄ يقلب بروحه 🤖"
            }
        }
        macroPanelOpen = true
    }

    private fun startFacingPolling() {
        lifecycleScope.launch(Dispatchers.Default) {
            while (true) {
                kotlinx.coroutines.delay(120)
                val t = facingTracker ?: continue
                if (!facingProfile.auto || facingLearner != null || !coreReady) continue
                val side = synchronized(ramLock) {
                    val n = readRam()
                    if (n > 0) t.update(ramBuf, n) else null
                } ?: continue
                if (side != facingRight) runOnUiThread { facingRight = side }
            }
        }
    }

    private fun stopMacroRecording(save: Boolean) {
        val rec = macroRecorder ?: return
        macroRecorder = null
        recordingMacro = false
        val steps = rec.steps()
        if (save && steps.isNotEmpty()) {
            recordedMacro = com.neon16.gx.data.Macro(name = "حركة مسجّلة", steps = steps, fighter = activeFighter)
        } else if (save) {
            message = "ما تسجّل شي — اضغط الأزرار وانت تسجل"
        }
        macroPanelOpen = true
    }

    private val macroHost = object : MacroHost {
        override val system get() = game.system
        override val sixButtons get() = settings.sixButtonPad
        override val padKeys: List<Pair<String, Int>>
            get() = padItems(controlsConfig().copy(sixButtons = true, turbo = false))
                .filter { !it.turbo }.distinctBy { it.keyCode }.map { it.label to it.keyCode }
        override fun test(m: com.neon16.gx.data.Macro) = playMacro(m)
        override fun startRecording() {
            macroPanelOpen = false
            macroRecorder = MacroRecorder(facingRight)
            recordingMacro = true
            message = "⏺ سوِّ الحركة بأزرار الشاشة، وبعدين اضغط «إيقاف وحفظ»"
        }
        override fun startBind(onKey: (Int) -> Unit) { bindCallback = onKey }
        override fun bindName(keyCode: Int) = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
        override fun save(list: List<com.neon16.gx.data.Macro>) {
            macros = list
            com.neon16.gx.data.MacroStore.save(this@GameActivity, game.crc, list)
        }
        override fun close() { macroPanelOpen = false; bindCallback = null }
        override val facing get() = facingProfile
        override fun startFacingLearn() {
            macroPanelOpen = false
            facingLearner = com.neon16.gx.data.FacingLearner()
            learnLeft = 0; learnRight = 0
        }
        override fun setAutoFacing(on: Boolean) = saveFacing(facingProfile.copy(auto = on))
        override fun setFlipKey(keyCode: Int) = saveFacing(facingProfile.copy(flipKey = keyCode))
    }
    private var aspect by mutableStateOf(AspectMode.ORIGINAL)
    private var message by mutableStateOf<String?>(null)
    private var lastSram: ByteArray? = null
    private var padMap: Map<Int, PadTarget> = emptyMap()

    /** Any unexpected error in background work is reported instead of killing the game. */
    private val safe = CoroutineExceptionHandler { _, e ->
        CrashReporter.crumb("coroutine error: ${e::class.java.simpleName}: ${e.message}")
        message = "خطأ داخلي: ${e::class.java.simpleName}"
    }

    // ---- capture / editor / recording state
    private var pendingFrame: Bitmap? = null            // frame grabbed the moment the menu opened
    private var editingLayout by mutableStateOf(false)
    private var layout by mutableStateOf(ControlsLayout())
    private var selectedGroup by mutableStateOf<String?>(CtrlIds.DPAD)
    // ---- two-player (Wi-Fi netplay)
    private var netSession: com.neon16.gx.net.NetplaySession? = null
    private var netStatus by mutableStateOf<String?>(null)     // null = not in two-player mode
    private var netConnected by mutableStateOf(false)
    private var netPing by mutableStateOf(-1)
    private var netWaitingForPeer by mutableStateOf(false)
    private var sixButtonId: Int? = null
    private val inNetplay: Boolean get() = netStatus != null

    private var isRecording by mutableStateOf(false)
    private var recordStartMs by mutableStateOf(0L)
    private var recorder: GameRecorder? = null
    private var recordFile: File? = null

    /** Android 9 and older: storage permission, then run what was asked. */
    private var afterStoragePermission: (() -> Unit)? = null
    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val next = afterStoragePermission; afterStoragePermission = null
        if (ok) next?.invoke() else message = "يحتاج إذن التخزين حتى يحفظ بالمعرض"
    }

    private fun withStorage(action: () -> Unit) {
        if (MediaSaver.needsLegacyPermission(this)) {
            afterStoragePermission = action
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else action()
    }

    private val menuLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.let(::handleMenuResult)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        game = Game.fromJson(JSONObject(intent.getStringExtra(EXTRA_GAME)!!))
        macros = com.neon16.gx.data.MacroStore.load(this, game.crc)
        activeFighter = com.neon16.gx.data.MacroStore.loadActive(this, game.crc)
        com.neon16.gx.data.FacingStore.load(this, game.crc).let { p ->
            facingProfile = p
            facingTracker = if (p.learned) com.neon16.gx.data.FacingTracker(p.candidates) else null
        }
        startFacingPolling()
        romPath = intent.getStringExtra(EXTRA_ROM)!!
        settings = Settings(this)
        profile = DeviceProfiler.get(this)
        cheats = CheatRepository(this)
        rewindEnabled = settings.rewind ?: profile.rewindByDefault
        aspect = settings.aspect
        padMap = settings.padMap
        layout = settings.layout(game.system)
        wideCore = usesWideCore(settings, game)


        val savesDir = File(filesDir, "saves").apply { mkdirs() }
        val systemDir = File(filesDir, "system").apply { mkdirs() }
        sramFile = File(savesDir, "${game.crc}.srm")

        val coreName = game.system.core.library
        val core = File(applicationInfo.nativeLibraryDir, coreName)
        CrashReporter.crumb("open '${game.title}' [${game.system}] core=$coreName aspect=$aspect rewind=$rewindEnabled tier=${profile.tier}")
        if (!core.exists()) {
            Toast.makeText(this, "المحرك غير موجود داخل التطبيق: $coreName", Toast.LENGTH_LONG).show()
            finish(); return
        }

        val data = GLRetroViewData(this).apply {
            coreFilePath = core.absolutePath
            gameFilePath = romPath
            systemDirectory = systemDir.absolutePath
            savesDirectory = savesDir.absolutePath
            saveRAMState = sramFile.takeIf { it.exists() && it.length() > 0 }?.readBytes()
            shader = profile.shaderFor(settings.filter)
            rumbleEventsEnabled = false
            preferLowLatencyAudio = true
            skipDuplicateFrames = profile.skipDuplicateFrames
            variables = coreVariables() + fbneoCheatVariables()
            colorAdjust = settings.colorAdjust()
        }
        retroView = GLRetroView(this, data)
        lifecycle.addObserver(retroView)

        lifecycleScope.launch(safe) {
            retroView.getGLRetroErrors().collect { code -> onEngineError(code) }
        }
        lifecycleScope.launch(safe) {
            retroView.getGLRetroEvents().first { it == GLRetroView.GLRetroEvents.FrameRendered }
            onCoreReady()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = openMenu()
        })

        // Game controls must stay left-to-right even when the phone language is Arabic.
        setContent {
            NeonTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { GameScreen() }
            }
        }
    }

    /** Engine options for picture quality, taken from Settings (each core names them differently). */
    private fun coreVariables(): Array<Variable> {
        val color = settings.colorMode.coreValue   // disabled / rgb / svideo / composite / monochrome
        val noLimit = if (settings.noSpriteLimit) "enabled" else "disabled"
        return when (game.system.core) {
            com.neon16.gx.data.Core.GENESIS_PLUS_GX -> arrayOf(
                Variable("genesis_plus_gx_blargg_ntsc_filter", color),
                Variable("genesis_plus_gx_no_sprite_limit", noLimit),
                Variable("genesis_plus_gx_lcd_filter", if (settings.ggLcd) "enabled" else "disabled"),
            )
            com.neon16.gx.data.Core.FBNEO ->
                // Use a BIOS that the player's neogeo.zip really contains.
                com.neon16.gx.data.BiosStore.checkNeoGeo(this)?.mode
                    ?.let { arrayOf(Variable("fbneo-neogeo-mode", it)) } ?: arrayOf()
            com.neon16.gx.data.Core.PICODRIVE -> arrayOf(
                Variable("picodrive_sprlim", noLimit),
            )
            com.neon16.gx.data.Core.SNES9X -> arrayOf(
                Variable("snes9x_blargg", if (color == "svideo") "s-video" else color),
            )
            com.neon16.gx.data.Core.FCEUMM -> arrayOf(
                Variable("fceumm_ntsc_filter", color),
                Variable("fceumm_nospritelimit", noLimit),
            )
        }
    }

    /** FinalBurn Neo set name = the file name the core loads (mslug.zip -> mslug). */
    private val fbneoSet: String? get() =
        if (game.system.core == com.neon16.gx.data.Core.FBNEO) File(romPath).nameWithoutExtension.lowercase() else null

    /** Installs the game's FBNeo cheat file and returns the cheats the player turned on last time. */
    private fun fbneoCheatVariables(): Array<Variable> {
        val set = fbneoSet ?: return emptyArray()
        com.neon16.gx.data.FbneoCheats.install(this, set)
        return com.neon16.gx.data.FbneoCheats.saved(this, set).map { (k, v) -> Variable(k, v) }.toTypedArray()
    }

    /** Console picture height in lines and display ratio, for pixel-perfect (integer) scaling. */
    private val nativeLines: Int get() = game.system.lines
    private val nativeRatio: Float get() = game.system.ratio

    // ---------- Screen ----------

    @Composable
    private fun GameScreen() {
        val showTouch = editingLayout || recordingMacro || facingLearner != null || touchOverride ?: when (settings.touchMode) {
            TouchMode.AUTO -> gamepadName == null
            TouchMode.ALWAYS -> true
            TouchMode.HIDDEN -> false
        }

        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            val ratio = aspect.ratio
            val density = LocalDensity.current
            val viewModifier = when {
                aspect == AspectMode.INTEGER -> {
                    // Largest whole multiple of the console's lines that fits the screen.
                    val maxH = constraints.maxHeight; val maxW = constraints.maxWidth
                    var k = (maxH / nativeLines).coerceAtLeast(1)
                    while (k > 1 && k * nativeLines * nativeRatio > maxW) k--
                    val hPx = k * nativeLines
                    val wPx = (hPx * nativeRatio).toInt()
                    with(density) { Modifier.size(wPx.toDp(), hPx.toDp()) }
                }
                ratio != null -> Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true)
                else -> Modifier.fillMaxSize()
            }

            AndroidView(
                factory = { retroView },
                modifier = viewModifier,
                update = { applySurfaceSize(aspect) },
            )

            if (showTouch) {
                TouchControls(
                    cfg = controlsConfig(),
                    fastForward = fastForward,
                    onKey = { code, pressed ->
                        macroRecorder?.key(code, pressed)
                        if (coreReady) retroView.sendKeyEvent(if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code)
                    },
                    onDpad = { x, y ->
                        macroRecorder?.dpad(x, y)
                        if (coreReady) retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, x, y)
                    },
                    macros = activeMacros.map { it.id to it.name },
                    fighterLabel = if (macros.isEmpty()) null else activeFighter.ifEmpty { "عام" },
                    onFighter = { fighterPicker = !fighterPicker },
                    onMacro = { playMacro(it) },
                    playingMacro = playingMacro,
                    facingRight = facingRight,
                    onFlip = { flipFacing() },
                    autoFacing = facingProfile.auto && facingProfile.learned,
                    onMenu = ::openMenu,
                    onToggleFastForward = ::toggleFastForward,
                    onRewind = ::setRewinding,
                    layout = layout,
                    editing = editingLayout,
                    selected = selectedGroup,
                    onSelect = { selectedGroup = it },
                    onMove = { g, dx, dy -> val p = layout[g]; layout = layout.with(g, p.copy(dx = p.dx + dx, dy = p.dy + dy)) },
                    recording = isRecording,
                    onScreenshot = ::takeScreenshot,
                    onRecord = ::toggleRecording,
                )
                if (editingLayout) LayoutEditorPanel(Modifier.align(Alignment.Center))
                facingLearner?.let { _ ->
                    Column(
                        Modifier.align(Alignment.TopCenter).padding(top = 56.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(16.dp))
                            .background(Color(0xEE0A1020)).padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("🎓 تعليم الاتجاه", color = Neon.Cyan, fontWeight = FontWeight.Bold)
                        Text("وگّف شخصيتك يسار الخصم واضغط «أنا يسار»، وبعدين يمينه واضغط «أنا يمين». كرّرها ٣ مرات بأماكن مختلفة وبنفس الجولة.",
                            color = Neon.TextDim, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Button(onClick = { facingSample(true) },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Neon.Cyan)) {
                                Text("⬅ أنا يسار ($learnLeft)", color = Neon.Bg, fontWeight = FontWeight.Bold)
                            }
                            androidx.compose.material3.Button(onClick = { facingSample(false) },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Neon.Magenta)) {
                                Text("أنا يمين ($learnRight) ➡", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.TextButton(onClick = { finishFacingLearn(true) }, enabled = learnLeft >= 2 && learnRight >= 2) {
                                Text("✓ إنهاء", color = if (learnLeft >= 2 && learnRight >= 2) Neon.Cyan else Neon.TextDim, fontWeight = FontWeight.Bold)
                            }
                            androidx.compose.material3.TextButton(onClick = { finishFacingLearn(false) }) { Text("إلغاء", color = Neon.TextDim) }
                        }
                    }
                }
                if (recordingMacro) {
                    androidx.compose.foundation.layout.Row(
                        Modifier.align(Alignment.TopCenter).padding(top = 64.dp).clip(RoundedCornerShape(16.dp))
                            .background(Color(0xE6200010)).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("⏺ يسجّل…", color = Color(0xFFFF3B3B), fontWeight = FontWeight.Bold)
                        androidx.compose.material3.Button(
                            onClick = { stopMacroRecording(true) },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Neon.Magenta),
                        ) { Text("إيقاف وحفظ", color = Color.White) }
                        androidx.compose.material3.TextButton(onClick = { stopMacroRecording(false) }) { Text("إلغاء", color = Neon.TextDim) }
                    }
                }
            } else {
                // Controls hidden: keep a faint menu button so the player is never stuck.
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(34.dp).alpha(0.35f)
                        .clip(CircleShape).background(Neon.Surface).clickable { openMenu() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Menu, "القائمة", tint = Neon.Cyan, modifier = Modifier.size(18.dp)) }
            }

            if (fighterPicker) {
                val names = (listOf("") + macros.map { it.fighter } + activeFighter).distinct()
                Column(
                    Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 150.dp).widthIn(max = 240.dp)
                        .heightIn(max = 260.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xF00A1020))
                        .border(1.5.dp, Neon.Magenta, RoundedCornerShape(14.dp))
                        .verticalScroll(rememberScrollState()).padding(6.dp),
                ) {
                    names.forEach { f ->
                        val n = macros.count { it.fighter == f }
                        Text((if (f == activeFighter) "● " else "   ") + f.ifEmpty { "عام" } + " ($n)",
                            color = if (f == activeFighter) Neon.Magenta else Neon.Text, fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().clickable { setActiveFighter(f); fighterPicker = false }.padding(10.dp))
                    }
                    Text("＋ إضافة شخصية / حركات", color = Neon.Cyan, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth().clickable { fighterPicker = false; macroPanelOpen = true }.padding(10.dp))
                }
            }
            if (macroPanelOpen) {
                MacroPanel(macroHost, macros, recordedMacro, onRecordedUsed = { recordedMacro = null },
                    active = activeFighter, onActive = { setActiveFighter(it) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp))
            }
            if (isRecording) RecordingBadge(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 14.dp))
            if (netStatus != null) NetplayBadge(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 14.dp))

            message?.let {
                Text(
                    it, color = Neon.Text,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Neon.Surface.copy(alpha = 0.9f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LaunchedEffect(it) { delay(2200); message = null }
            }
        }
    }

    private var appliedAspect: AspectMode? = null

    /**
     * Stretch modes: the GL surface keeps the console's own ratio and Android scales it to the view,
     * whose size is the ratio the player picked (or the whole screen for FULL).
     */
    private fun applySurfaceSize(mode: AspectMode) {
        if (appliedAspect == mode) return
        appliedAspect = mode
        val holder = retroView.holder
        if (mode == AspectMode.ORIGINAL || mode == AspectMode.INTEGER) {
            holder.setSizeFromLayout()
        } else {
            val native = game.system.ratio
            val h = 960
            holder.setFixedSize((h * native).toInt(), h)
        }
    }

    // ---------- Core lifecycle ----------

    /** Only loading/GL failures are fatal. Cheat or save-state errors must never close the game. */
    private fun onEngineError(code: Int) {
        CrashReporter.crumb("engine error $code")
        when (code) {
            GLRetroView.ERROR_LOAD_LIBRARY, GLRetroView.ERROR_LOAD_GAME, GLRetroView.ERROR_GL_NOT_COMPATIBLE -> {
                Toast.makeText(this, "تعذر تشغيل اللعبة ($code) — تأكد من سلامة ملف اللعبة", Toast.LENGTH_LONG).show()
                finish()
            }
            GLRetroView.ERROR_CHEAT -> message = "أحد أكواد الجيتات غير صالح لهاي النسخة من اللعبة"
            GLRetroView.ERROR_SERIALIZATION -> {
                stateFile(this, game, AUTO_SLOT, wideCore).delete()
                message = "تعذر تحميل الحفظ"
            }
            else -> message = "تنبيه من المحرك ($code)"
        }
    }

    // ---- Crash guard: if the app dies right after resuming a state or applying cheats,
    // the next launch skips that step instead of crashing again.
    private val guardFile by lazy { File(filesDir, "guard_${game.crc}") }

    private fun recoverFromLastCrash() {
        if (!guardFile.exists()) return
        val pending = guardFile.readText()
        CrashReporter.crumb("recovering after crash during: $pending")
        if ("cheats" in pending) {
            cheats.save(game, cheats.load(game).map { it.copy(enabled = false) })
            message = "عطّلنا الجيتات لأنها سببت إغلاق اللعبة المرة السابقة"
        }
        if ("resume" in pending) stateFile(this, game, AUTO_SLOT, wideCore).delete()
        guardFile.delete()
    }

    private fun onCoreReady() {
        coreReady = true
        CrashReporter.crumb("core ready")
        recoverFromLastCrash()
        lifecycleScope.launch(Dispatchers.Default + safe) {
            if (game.system.isMegaDrive && settings.sixButtonPad) {
                runCatching {
                    val options = retroView.getControllers().firstOrNull().orEmpty()
                    options.firstOrNull { it.description?.contains("6") == true }?.let {
                        CrashReporter.crumb("controller -> ${it.description}")
                        sixButtonId = it.id
                        retroView.setControllerType(0, it.id)
                    }
                }
            }
            val auto = stateFile(this@GameActivity, game, AUTO_SLOT, wideCore)
            val willResume = intent.getBooleanExtra(EXTRA_RESUME, false) && auto.exists() && auto.length() > 0
            val enabledCheats = cheats.load(game).count { it.enabled }
            if (willResume || enabledCheats > 0) {
                guardFile.writeText(listOfNotNull("resume".takeIf { willResume }, "cheats".takeIf { enabledCheats > 0 }).joinToString(","))
            }
            if (willResume) {
                CrashReporter.crumb("auto-resume (${auto.length()} bytes)")
                if (runCatching { retroView.unserializeState(auto.readBytes()) }.getOrDefault(false)) {
                    message = "تم الاستئناف من آخر نقطة لعبت بيها"
                }
            }
            if (enabledCheats > 0) { CrashReporter.crumb("apply $enabledCheats cheats"); applyCheats() }
            delay(5_000)          // survived 5 s -> it's safe
            guardFile.delete()
            CrashReporter.crumb("running OK")
        }
        // Periodic SRAM/auto-state save + rewind capture, only while the game is on screen.
        lifecycleScope.launch(safe) {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                withContext(Dispatchers.Default) {
                    var elapsed = 0L
                    val step = if (rewindEnabled) profile.rewindIntervalMs else 1_000L
                    while (isActive) {
                        delay(step)
                        if (rewindEnabled && !rewinding && !inNetplay) captureRewind()
                        elapsed += step
                        if (elapsed >= 30_000) { elapsed = 0; saveSram(); saveAutoState() }
                    }
                }
            }
        }
    }

    private fun captureRewind() {
        val state = runCatching { retroView.serializeState() }.getOrNull() ?: return
        if (state.isEmpty()) return
        synchronized(rewindBuffer) {
            if (rewindBuffer.isEmpty()) {
                // Stay well inside the Java heap: at most 1/8 of it (and never above 64 MB).
                val budget = minOf(Runtime.getRuntime().maxMemory() / 8, 64L shl 20)
                rewindMax = (budget / state.size).toInt().coerceIn(10, 180)
                CrashReporter.crumb("rewind: state=${state.size / 1024}KB max=$rewindMax")
            }
            rewindBuffer.addLast(state)
            while (rewindBuffer.size > rewindMax) rewindBuffer.removeFirst()
        }
    }

    private fun setRewinding(on: Boolean) {
        if (!coreReady) return
        if (inNetplay) { if (on) message = "الرجوع بالزمن موقف وقت اللعب الزوجي"; return }
        rewinding = on
        if (!on) return
        lifecycleScope.launch(Dispatchers.Default + safe) {
            while (rewinding) {
                val state = synchronized(rewindBuffer) { rewindBuffer.removeLastOrNull() }
                if (state == null) { rewinding = false; break }
                retroView.unserializeState(state)
                delay(70)
            }
        }
    }

    private fun toggleFastForward() {
        if (!coreReady) return
        if (inNetplay) { message = "التسريع موقف وقت اللعب الزوجي"; return }
        fastForward = !fastForward
        retroView.frameSpeed = if (fastForward) (if (profile.tier == Tier.LOW) 2 else 3) else 1
        CrashReporter.crumb("fast-forward=$fastForward")
    }

    /** Core calls happen only while the game is running (never while it is paused). */
    private fun saveSram() {
        if (!coreReady) return
        runCatching {
            val bytes = retroView.serializeSRAM()
            if (bytes.isEmpty() || bytes.contentEquals(lastSram)) return
            lastSram = bytes
            sramFile.writeBytes(bytes)
        }
    }

    /** Snapshot used by "auto resume" next time the game is opened. */
    private fun saveAutoState() {
        if (!coreReady || guardFile.exists()) return
        runCatching {
            val bytes = retroView.serializeState()
            if (bytes.isNotEmpty()) stateFile(this, game, AUTO_SLOT, wideCore).writeBytes(bytes)
        }
    }

    /**
     * Genesis Plus GX keeps every code it receives in a fixed table of 150 entries and writes past
     * its end when it is full (native crash). So: clear the table, then send ONLY enabled cheats,
     * never more than [CheatRepository.MAX_PARTS] code parts in total.
     */
    private suspend fun applyCheats() = withContext(Dispatchers.Default) {
        if (inNetplay) return@withContext
        val enabled = cheats.load(game).filter { it.enabled }
        onEmulationThread { LibretroDroid.resetCheat() }
        var parts = 0
        var skipped = 0
        enabled.forEachIndexed { i, c ->
            val code = c.code.uppercase().replace(" ", "")
            val p = CheatRepository.parts(code)
            if (parts + p > CheatRepository.MAX_PARTS) { skipped++; return@forEachIndexed }
            parts += p
            runCatching { retroView.setCheat(i, true, code) }
        }
        CrashReporter.crumb("cheats applied: ${enabled.size - skipped} ($parts parts), skipped $skipped")
        if (skipped > 0) message = "تم تفعيل ${enabled.size - skipped} جيت • $skipped ما تفعّل لأن المحرك وصل الحد"
    }

    /** Runs [block] on the GL/emulation thread and waits for it (same as LibretroDroid's own calls). */
    private fun onEmulationThread(block: () -> Unit) {
        val latch = java.util.concurrent.CountDownLatch(1)
        retroView.queueEvent { try { runCatching(block) } finally { latch.countDown() } }
        latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
    }

    override fun onDestroy() {
        netSession?.close(); netSession = null
        super.onDestroy()
        if (isFinishing && ::game.isInitialized) {
            guardFile.delete() // normal exit, not a crash
            CrashReporter.crumb("closed normally")
        }
    }

    // ---------- Menu ----------

    private var menuOpening = false

    /** Saves first (while the core is still running), then opens the pause menu. */
    private fun openMenu() {
        if (menuOpening) return
        menuOpening = true
        macroPlayer.stop()
        if (recordingMacro) stopMacroRecording(false)
        lifecycleScope.launch(safe) {
            pendingFrame = grabFrame()
            withContext(Dispatchers.Default) { saveSram(); saveAutoState() }
            pendingFrame?.let { f -> withContext(Dispatchers.IO) { writeThumb(f, thumbFile(stateFile(this@GameActivity, game, AUTO_SLOT, wideCore))) } }
            val coreCheats = if (fbneoSet != null) runCatching {
                org.json.JSONArray().apply {
                    retroView.getVariables().filter { com.neon16.gx.data.FbneoCheats.isCheat(it) }.forEach { v ->
                        put(org.json.JSONObject().put("k", v.key).put("v", v.value).put("d", v.description))
                    }
                }.toString()
            }.getOrNull() else null
            menuLauncher.launch(GameMenuActivity.intent(this@GameActivity, game, netStatus, netCode, coreCheats))
            menuOpening = false
        }
    }

    private fun handleMenuResult(data: Intent) {
        if (data.getBooleanExtra(GameMenuActivity.RES_FILTER_CHANGED, false)) {
            retroView.shader = profile.shaderFor(settings.filter)
        }
        if (data.getBooleanExtra(GameMenuActivity.RES_ASPECT_CHANGED, false)) {
            val newAspect = settings.aspect
            if (usesWideCore(settings, game) != wideCore) {
                // Switching to/from the widescreen core needs the engine to restart.
                CrashReporter.crumb("restart for core change")
                lifecycleScope.launch(safe) {
                    withContext(Dispatchers.Default) { saveSram() }
                    finish(); start(this@GameActivity, game, File(romPath), resume = false)
                }
                return
            }
            aspect = newAspect
        }
        if (data.getBooleanExtra(GameMenuActivity.RES_IMAGE_CHANGED, false)) {
            CrashReporter.crumb("image options: color=${settings.colorMode} noFlicker=${settings.noSpriteLimit}")
            lifecycleScope.launch(Dispatchers.Default + safe) { retroView.updateVariables(*coreVariables()) }
            retroView.colorAdjust = settings.colorAdjust()
        }
        data.getStringExtra(GameMenuActivity.RES_CORE_CHEATS)?.let { json ->
            val set = fbneoSet ?: return@let
            val o = org.json.JSONObject(json)
            val changed = o.keys().asSequence().associateWith { o.getString(it) }
            if (changed.isNotEmpty()) {
                com.neon16.gx.data.FbneoCheats.save(this, set, changed)
                retroView.updateVariables(*changed.map { (k, v) -> Variable(k, v) }.toTypedArray())
                message = "تم تحديث الجيتات"
            }
        }
        if (data.getBooleanExtra(GameMenuActivity.RES_CHEATS_CHANGED, false)) {
            lifecycleScope.launch(safe) {
                guardFile.writeText("cheats")
                CrashReporter.crumb("cheats changed")
                applyCheats(); message = "تم تحديث الجيتات"
                delay(5_000); guardFile.delete()
            }
        }
        val slot = data.getIntExtra(GameMenuActivity.RES_SLOT, 0)
        val action = data.getStringExtra(GameMenuActivity.RES_ACTION) ?: return
        if (inNetplay && action in setOf(GameMenuActivity.ACTION_SAVE, GameMenuActivity.ACTION_LOAD, GameMenuActivity.ACTION_RESET)) {
            message = "هذا موقف وقت اللعب الزوجي"; return
        }
        CrashReporter.crumb("menu action=$action slot=$slot")
        when (action) {
            GameMenuActivity.ACTION_SAVE -> lifecycleScope.launch(Dispatchers.Default + safe) {
                val file = stateFile(this@GameActivity, game, slot, wideCore)
                val ok = runCatching { file.writeBytes(retroView.serializeState()) }.isSuccess
                if (ok) pendingFrame?.let { writeThumb(it, thumbFile(file)) }
                message = if (ok) "تم الحفظ في الخانة $slot" else "فشل الحفظ"
            }
            GameMenuActivity.ACTION_LOAD -> lifecycleScope.launch(Dispatchers.Default + safe) {
                val f = stateFile(this@GameActivity, game, slot, wideCore)
                val ok = f.exists() && runCatching { retroView.unserializeState(f.readBytes()) }.getOrDefault(false)
                synchronized(rewindBuffer) { rewindBuffer.clear() }
                message = if (ok) "تم التحميل من الخانة $slot" else "الخانة $slot فارغة"
            }
            GameMenuActivity.ACTION_RESET -> lifecycleScope.launch(Dispatchers.Default + safe) {
                retroView.reset(); synchronized(rewindBuffer) { rewindBuffer.clear() }
                stateFile(this@GameActivity, game, AUTO_SLOT, wideCore).delete()
            }
            GameMenuActivity.ACTION_TOUCH -> {
                val visibleNow = touchOverride ?: (settings.touchMode == TouchMode.ALWAYS ||
                    (settings.touchMode == TouchMode.AUTO && gamepadName == null))
                touchOverride = !visibleNow
            }
            GameMenuActivity.ACTION_QUIT -> finish() // state + SRAM were saved when the menu opened
            GameMenuActivity.ACTION_NET_HOST -> startHosting()
            GameMenuActivity.ACTION_NET_JOIN -> startJoining(
                data.getStringExtra(GameMenuActivity.RES_NET_ADDRESS) ?: return,
                data.getIntExtra(GameMenuActivity.RES_NET_PORT, com.neon16.gx.net.NetplaySession.PORT),
            )
            GameMenuActivity.ACTION_NET_STOP -> stopNetplay("انتهى اللعب الزوجي")
            GameMenuActivity.ACTION_NET_HOST_ONLINE -> startHostingOnline()
            GameMenuActivity.ACTION_NET_JOIN_ONLINE -> startJoiningOnline(data.getStringExtra(GameMenuActivity.RES_NET_CODE) ?: return)
            GameMenuActivity.ACTION_NET_SHARE -> shareRoomCode()
            GameMenuActivity.ACTION_MACROS -> { macroPanelOpen = true }
            GameMenuActivity.ACTION_EDIT_LAYOUT -> { editingLayout = true; message = "اضغط أي زر واسحبه لمكانه، وغيّر حجمه من اللوحة" }
            GameMenuActivity.ACTION_SCREENSHOT -> pendingFrame?.let { saveScreenshot(it) } ?: takeScreenshot()
        }
    }

    // ---------- Screenshots, thumbnails ----------

    /** Copies the current game picture from the GL surface (game area only). */
    private suspend fun grabFrame(): Bitmap? = suspendCancellableCoroutine { cont ->
        val w = retroView.width; val h = retroView.height
        if (!coreReady || w <= 0 || h <= 0) { cont.resume(null); return@suspendCancellableCoroutine }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(retroView, bmp, { result ->
                cont.resume(if (result == PixelCopy.SUCCESS) cropToGame(bmp) else null)
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) { cont.resume(null) }
    }

    /** In "original" mode the view is full screen with black bars: keep only the game. */
    private fun cropToGame(bmp: Bitmap): Bitmap {
        if (aspect != AspectMode.ORIGINAL) return bmp
        val w = bmp.width; val h = bmp.height
        val gw = minOf(w, (h * nativeRatio).toInt()); val gh = minOf(h, (w / nativeRatio).toInt())
        return Bitmap.createBitmap(bmp, (w - gw) / 2, (h - gh) / 2, gw, gh)
    }

    private fun writeThumb(frame: Bitmap, file: File) = runCatching {
        val tw = 320; val th = (frame.height * tw / frame.width.toFloat()).toInt().coerceAtLeast(1)
        file.outputStream().use { Bitmap.createScaledBitmap(frame, tw, th, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun takeScreenshot() {
        if (MediaSaver.needsLegacyPermission(this)) { withStorage { takeScreenshot() }; return }
        lifecycleScope.launch(safe) {
            val frame = grabFrame() ?: run { message = "تعذر أخذ اللقطة"; return@launch }
            saveScreenshot(frame)
        }
    }

    private fun saveScreenshot(frame: Bitmap) {
        if (MediaSaver.needsLegacyPermission(this)) { withStorage { saveScreenshot(frame) }; return }
        lifecycleScope.launch(Dispatchers.IO + safe) {
            val name = "Neon16_" + TitleMatch.base(game.title).replace(Regex("[^A-Za-z0-9]+"), "_").take(40) + "_" + System.currentTimeMillis()
            val ok = MediaSaver.saveImage(this@GameActivity, frame, name)
            message = if (ok) "📸 تم حفظ اللقطة بالمعرض (Pictures/Neon16)" else "تعذر حفظ اللقطة"
        }
    }

    // ---------- Two-player over Wi-Fi ----------

    private var netCode by mutableStateOf<String?>(null)     // online room code (to share)

    private val netListener = object : com.neon16.gx.net.NetplaySession.Listener {
        override fun onEmulationThread(block: () -> Unit) = this@GameActivity.onEmulationThread(block)
        override fun onWaiting(info: String) { netStatus = info }
        override fun onConnected(asHost: Boolean, online: Boolean) {
            netConnected = true
            val where = if (online) "🌐 أونلاين" else "📶 وايفاي"
            netStatus = if (asHost) "$where • إنت اللاعب 1" else "$where • إنت اللاعب 2"
            message = if (asHost) "👥 دخل اللاعب الثاني! إنت اللاعب 1" else "👥 اتصلت! إنت اللاعب 2"
            CrashReporter.crumb("netplay connected host=$asHost online=$online")
            synchronized(rewindBuffer) { rewindBuffer.clear() }
        }
        override fun onPing(ms: Int) { netPing = ms }
        override fun onResync(reason: String) {
            message = "🔄 $reason"
            CrashReporter.crumb("netplay resync: $reason")
        }
        override fun onEnded(reason: String) {
            runOnUiThread {
                netSession = null; netStatus = null; netConnected = false; netPing = -1; netWaitingForPeer = false; netCode = null
                message = reason
                CrashReporter.crumb("netplay ended: $reason")
            }
        }
    }

    /** Both phones must use identical controllers before the shared start state. */
    private fun prepareNetplayCore() {
        if (game.system.isMegaDrive) {
            sixButtonId?.let { id -> runCatching { LibretroDroid.setControllerType(0, id); LibretroDroid.setControllerType(1, id) } }
        }
        if (fastForward) { fastForward = false }
        LibretroDroid.setFrameSpeed(1)
    }

    private fun newSession() = com.neon16.gx.net.NetplaySession(
        game.crc, game.title, netListener, context = applicationContext,
    )

    private fun relayUrl(): String = settings.relayUrl.ifBlank { com.neon16.gx.BuildConfig.RELAY_URL }

    /** Wi-Fi: this phone is player 1 and waits on the local network. */
    private fun startHosting() {
        if (netSession != null || !coreReady) return
        netSession = newSession().also { s ->
            netStatus = "يجهّز السيرفر…"
            s.hostLan(capture = { prepareNetplayCore(); retroView.serializeState(false) })
        }
        watchNetplay()
    }

    private fun startJoining(address: String, port: Int) {
        if (netSession != null || !coreReady) return
        netSession = newSession().also { s ->
            netStatus = "يتصل بـ $address…"
            s.joinLan(address, port) { state -> prepareNetplayCore(); retroView.unserializeState(state, false) }
        }
        watchNetplay()
    }

    /** Internet: creates a room code on the relay; the other player enters it. */
    private fun startHostingOnline() {
        if (netSession != null || !coreReady) return
        val code = com.neon16.gx.net.NetplaySession.newRoomCode()
        netCode = code
        netSession = newSession().also { s ->
            netStatus = "يتصل بسيرفر الأونلاين…"
            s.hostOnline(relayUrl(), code, capture = { prepareNetplayCore(); retroView.serializeState(false) })
        }
        message = "كود الغرفة: $code — ارسله للاعب الثاني"
        watchNetplay()
    }

    private fun startJoiningOnline(code: String) {
        if (netSession != null || !coreReady) return
        netSession = newSession().also { s ->
            netStatus = "يدخل الغرفة $code…"
            s.joinOnline(relayUrl(), code.uppercase()) { state -> prepareNetplayCore(); retroView.unserializeState(state, false) }
        }
        watchNetplay()
    }

    private fun shareRoomCode() {
        val code = netCode ?: return
        val text = "تعال نلعب ${game.title} أونلاين على Neon16 GX 🎮\nكود الغرفة: $code"
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "مشاركة كود الغرفة"))
    }

    private fun stopNetplay(reason: String) {
        netSession?.close()
        netSession = null; netStatus = null; netConnected = false; netPing = -1; netWaitingForPeer = false; netCode = null
        message = reason
    }

    /** Shows "waiting for the other player" when the game is held for them. */
    private fun watchNetplay() {
        lifecycleScope.launch(safe) {
            val st = LongArray(3)
            while (netSession != null) {
                delay(400)
                if (!netConnected) continue
                LibretroDroid.netplayStatus(st)
                netWaitingForPeer = st[2] > 40   // ~0.5 s without the other player's buttons
            }
        }
    }

    @Composable
    private fun NetplayBadge(modifier: Modifier) {
        val text = when {
            !netConnected -> "👥 ${netStatus ?: ""}"
            netWaitingForPeer -> "⏸ بانتظار اللاعب الثاني…"
            netPing >= 0 -> "👥 متصل • ${netPing}ms"
            else -> "👥 متصل"
        }
        Text(
            text + if (!netConnected && netCode != null) "  ↗" else "",
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f))
                .clickable(enabled = netCode != null && !netConnected) { shareRoomCode() }
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }

    // ---------- Recording ----------

    /** Records only the game picture + game sound (no touch buttons, no screen-capture prompt). */
    private fun toggleRecording() {
        if (recorder != null) { stopRecording(); return }
        if (!coreReady) return
        if (MediaSaver.needsLegacyPermission(this)) { withStorage { toggleRecording() }; return }
        val name = "Neon16_" + TitleMatch.base(game.title).replace(Regex("[^A-Za-z0-9]+"), "_").take(40) +
            "_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val file = File(cacheDir, "$name.mp4")
        val q = settings.recordQuality
        val lines = if (q == com.neon16.gx.data.RecordQuality.AUTO) (if (profile.tier == Tier.HIGH) 1080 else 720) else q.lines
        val rec = GameRecorder(file, lines, settings.recordAudio)
        try { rec.start() } catch (e: Exception) {
            CrashReporter.crumb("recording failed to start: ${e.message}")
            message = "تعذر بدء التسجيل"; return
        }
        recorder = rec; recordFile = file
        isRecording = true; recordStartMs = android.os.SystemClock.elapsedRealtime()
        CrashReporter.crumb("recording started")
    }

    private fun stopRecording(save: Boolean = true) {
        val rec = recorder ?: return
        recorder = null
        isRecording = false
        val file = recordFile
        lifecycleScope.launch(Dispatchers.IO + safe) {
            val ok = rec.stop()
            val saved = save && ok && file != null && MediaSaver.saveVideo(this@GameActivity, file, file.nameWithoutExtension)
            file?.delete()
            CrashReporter.crumb("recording stopped saved=$saved size=${rec.videoSize} mode=${rec.chosenMode}")
            if (save) message = if (saved) "🎬 تم حفظ الفيديو بالمعرض (Movies/Neon16)" else "تعذر حفظ الفيديو"
        }
    }

    /** Red dot + running time while recording (on screen only, never in the video). */
    @Composable
    private fun RecordingBadge(modifier: Modifier) {
        var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
        LaunchedEffect(recordStartMs) {
            while (true) { now = android.os.SystemClock.elapsedRealtime(); delay(500) }
        }
        val secs = ((now - recordStartMs) / 1000).coerceAtLeast(0)
        var blink by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) { while (true) { delay(600); blink = !blink } }
        Row(
            modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (blink) Color(0xFFFF3B3B) else Color(0x55FF3B3B)))
            Spacer(Modifier.width(6.dp))
            Text("%02d:%02d".format(secs / 60, secs % 60), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }

    // ---------- Touch layout editor ----------

    private fun controlsConfig() = ControlsConfig(
        system = game.system,
        sixButtons = settings.sixButtonPad,
        opacity = settings.controlsOpacity,
        scale = settings.controlsScale,
        haptics = settings.haptics,
        rewindEnabled = rewindEnabled,
        turbo = settings.turboButtons,
    )

    /** Edit every single button: drag to move, size slider, hide / show, reset. */
    @Composable
    private fun LayoutEditorPanel(modifier: Modifier) {
        val cfg = controlsConfig()
        val id = selectedGroup ?: CtrlIds.DPAD
        val pos = layout[id]
        var opacity by remember { mutableStateOf(settings.controlsOpacity) }
        androidx.compose.foundation.layout.Column(
            modifier.widthIn(max = 380.dp).clip(RoundedCornerShape(16.dp))
                .background(Neon.Surface.copy(alpha = 0.95f)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("تعديل أماكن الأزرار", color = Neon.Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            val idLabel = macros.firstOrNull { MACRO_PREFIX + it.id == id }?.let { "زر ${it.name}" } ?: controlLabel(cfg, id)
            Text("المحدد: $idLabel • اضغط أي زر حتى تحدده واسحبه لمكانه", color = Neon.TextDim, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الحجم", color = Neon.Text, fontSize = 13.sp)
                androidx.compose.material3.Slider(
                    value = pos.scale,
                    onValueChange = { v -> layout = layout.with(id, layout[id].copy(scale = v)) },
                    valueRange = 0.5f..2.2f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text("${(pos.scale * 100).toInt()}%", color = Neon.TextDim, fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الشفافية", color = Neon.Text, fontSize = 13.sp)
                androidx.compose.material3.Slider(
                    value = opacity,
                    onValueChange = { v -> opacity = v; settings.controlsOpacity = v },
                    valueRange = 0.2f..1f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text("${(opacity * 100).toInt()}%", color = Neon.TextDim, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.OutlinedButton(onClick = { layout = layout.with(id, pos.copy(hidden = !pos.hidden)) }) {
                    Text(if (pos.hidden) "إظهار الزر" else "إخفاء الزر", color = Neon.Cyan, fontSize = 12.sp)
                }
                androidx.compose.material3.OutlinedButton(onClick = { layout = layout.with(id, GroupPos()) }) {
                    Text("إرجاع هذا الزر", color = Neon.Cyan, fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.Button(
                    onClick = { settings.setLayout(game.system, layout); editingLayout = false; message = "تم حفظ أماكن الأزرار" },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Neon.Cyan),
                ) { Text("حفظ", color = Neon.Bg, fontWeight = FontWeight.Bold) }
                androidx.compose.material3.OutlinedButton(onClick = { layout = ControlsLayout() }) {
                    Text("الكل افتراضي", color = Neon.Magenta, fontSize = 12.sp)
                }
                androidx.compose.material3.TextButton(onClick = { layout = settings.layout(game.system); editingLayout = false }) {
                    Text("إلغاء", color = Neon.TextDim)
                }
            }
        }
    }

    // ---------- Physical controllers ----------

    private val inputManager by lazy { getSystemService(Context.INPUT_SERVICE) as InputManager }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        padMap = settings.padMap
        refreshGamepads(announce = false)
        inputManager.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))
    }

    override fun onPause() {
        inputManager.unregisterInputDeviceListener(this)
        if (isFinishing) stopRecording()
        super.onPause()
    }

    override fun onInputDeviceAdded(deviceId: Int) = refreshGamepads(announce = true)
    override fun onInputDeviceRemoved(deviceId: Int) = refreshGamepads(announce = true)
    override fun onInputDeviceChanged(deviceId: Int) = refreshGamepads(announce = false)

    private fun refreshGamepads(announce: Boolean) {
        val before = gamepadName
        gamepadName = InputDevice.getDeviceIds().asSequence()
            .mapNotNull { InputDevice.getDevice(it) }
            .firstOrNull { !it.isVirtual && isGamepad(it.sources) }?.name
        if (announce && before != gamepadName) {
            message = gamepadName?.let { "تم توصيل: $it 🎮" } ?: "تم فصل الجويستك"
            CrashReporter.crumb("gamepad=${gamepadName ?: "none"}")
        }
    }

    private fun has(source: Int, flag: Int) = (source and flag) == flag

    private fun isGamepad(source: Int) =
        has(source, InputDevice.SOURCE_GAMEPAD) || has(source, InputDevice.SOURCE_JOYSTICK)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Waiting for a gamepad button to link to a move button.
        bindCallback?.let { cb ->
            if (isGamepad(event.source) && event.keyCode != KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) { bindCallback = null; cb(event.keyCode) }
                return true
            }
        }
        if (::retroView.isInitialized && isGamepad(event.source)) {
            // A gamepad button linked to ⇄ flips the facing.
            if (facingProfile.flipKey >= 0 && event.keyCode == facingProfile.flipKey) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) flipFacing()
                return true
            }
            // A gamepad button linked to a move button plays the whole move.
            activeMacros.firstOrNull { it.bindKey == event.keyCode }?.let { m ->
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) playMacro(m)
                return true
            }
            if (gamepadName == null) gamepadName = event.device?.name ?: "Gamepad"
            val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)

            // 1) Custom mapping chosen by the player
            padMap[event.keyCode]?.let { target ->
                if (target == PadTarget.MENU) {
                    if (event.action == KeyEvent.ACTION_UP) openMenu()
                } else if (coreReady && event.repeatCount == 0) {
                    retroView.sendKeyEvent(event.action, target.keyCode, port)
                }
                return true
            }
            // 2) Default: MODE/BACK opens the menu, everything else goes to the core
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE || event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) openMenu()
                return true
            }
            if (!coreReady) return true
            val handled = if (event.action == KeyEvent.ACTION_DOWN) retroView.onKeyDown(event.keyCode, event)
                          else retroView.onKeyUp(event.keyCode, event)
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::retroView.isInitialized && coreReady && isGamepad(event.source) && retroView.onGenericMotionEvent(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    private fun hideSystemBars() {
        // True full screen: draw under the camera notch / punch hole too.
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

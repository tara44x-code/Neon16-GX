package com.neon16.gx

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.neon16.gx.data.Cheat
import com.neon16.gx.data.Cheats
import com.neon16.gx.data.Game
import com.neon16.gx.data.GameLibrary
import com.neon16.gx.data.Settings
import com.neon16.gx.data.Storage
import com.neon16.gx.net.LanHost
import com.neon16.gx.net.LanLink
import com.neon16.gx.net.ServerClient
import com.neon16.gx.ui.NeonTheme
import com.neon16.gx.ui.PadKey
import com.neon16.gx.ui.VirtualGamepad
import com.neon16.gx.ui.neonPanel
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class GameActivity : ComponentActivity() {

    private lateinit var retroView: GLRetroView
    private lateinit var game: Game
    private val settings by lazy { Settings(this) }

    @Volatile private var ready = false
    private var lanHost: LanHost? = null

    private var menuOpen by mutableStateOf(false)
    private var fastForward by mutableStateOf(false)
    private var showPad by mutableStateOf(true)
    private var lanStatus by mutableStateOf("")
    private var errorText by mutableStateOf("")
    private var busyText by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val library = GameLibrary(this)
        val loaded = intent.getStringExtra(EXTRA_GAME_ID)?.let { library.get(it) }
        if (loaded == null) {
            Toast.makeText(this, "اللعبة غير موجودة", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        game = loaded
        library.update(game.id) { it.copy(lastPlayed = System.currentTimeMillis(), playCount = it.playCount + 1) }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val sramFile = Storage.sramFile(this, game.id)
        val data = GLRetroViewData(this).apply {
            coreFilePath = game.system.coreLibrary
            gameFilePath = game.path
            systemDirectory = Storage.systemDir(this@GameActivity).absolutePath
            savesDirectory = File(filesDir, "saves").apply { mkdirs() }.absolutePath
            saveRAMState = sramFile.takeIf { it.exists() && it.length() > 0 }?.readBytes()
            shader = shaderFor(settings.shader)
            variables = coreVariables()
            rumbleEventsEnabled = false
            preferLowLatencyAudio = true
        }
        retroView = GLRetroView(this, data)
        retroView.audioEnabled = settings.audio
        lifecycle.addObserver(retroView)

        lifecycleScope.launch {
            retroView.getGLRetroEvents().filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>().first()
            ready = true
            withContext(Dispatchers.IO) {
                applyCheats(Cheats.load(this@GameActivity, game.id))
                val auto = Storage.stateFile(this@GameActivity, game.id, AUTO_SLOT)
                if (settings.autoSave && auto.exists() &&
                    runCatching { retroView.unserializeState(auto.readBytes()) }.getOrDefault(false)
                ) toast("تم استئناف آخر جلسة")
            }
        }
        lifecycleScope.launch {
            retroView.getGLRetroErrors().collect { code ->
                errorText = when (code) {
                    GLRetroView.ERROR_LOAD_LIBRARY -> "تعذر تحميل محرك ${game.system.coreName}. تأكد أن الـ APK مبني مع المحركات."
                    GLRetroView.ERROR_LOAD_GAME -> "تعذر تشغيل ملف اللعبة. قد يكون الملف تالفاً أو يحتاج BIOS."
                    GLRetroView.ERROR_GL_NOT_COMPATIBLE -> "جهازك لا يدعم OpenGL ES المطلوب."
                    GLRetroView.ERROR_SERIALIZATION -> "فشل الحفظ/الاستئناف."
                    GLRetroView.ERROR_CHEAT -> "كود الغش غير صالح لهذه اللعبة."
                    else -> "خطأ غير متوقع في المحاكي ($code)"
                }
            }
        }
        // Periodic battery-save (SRAM) flush so progress survives crashes.
        lifecycleScope.launch {
            while (isActive) {
                delay(30_000)
                if (ready && !menuOpen) withContext(Dispatchers.IO) { persistSram(useEmulationThread = true) }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = setMenu(!menuOpen)
        })

        val accent = Color(Settings.THEMES[settings.theme].second)
        val pad = game.system.faceButtonsFor(game.extension)
        setContent {
            NeonTheme(accent) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(factory = { retroView }, modifier = Modifier.fillMaxSize())
                    if (showPad && !menuOpen) {
                        VirtualGamepad(
                            faceButtons = pad,
                            shoulders = game.system.hasShoulders,
                            accent = accent,
                            opacity = settings.padOpacity,
                            vibrate = settings.vibration,
                            onKey = { action, key -> retroView.sendKeyEvent(action, key, 0) },
                        ) {
                            Row(Modifier.align(Alignment.TopCenter), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TopChip("☰ القائمة", accent) { setMenu(true) }
                                TopChip(if (fastForward) "⏩ x3" else "⏩", if (fastForward) Color(0xFFFFD700) else accent) { toggleFastForward() }
                            }
                        }
                    } else if (!menuOpen) {
                        Row(Modifier.align(Alignment.TopCenter).padding(12.dp)) { TopChip("☰", accent) { setMenu(true) } }
                    }
                    if (menuOpen) GameMenu(accent)
                    if (errorText.isNotEmpty()) {
                        Column(
                            Modifier.align(Alignment.Center).widthIn(max = 460.dp).neonPanel(Color(0xFFFF1744)).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(errorText, color = Color.White)
                            Spacer(Modifier.height(12.dp))
                            Row {
                                TextButton(onClick = { errorText = "" }) { Text("متابعة") }
                                TextButton(onClick = { finish() }) { Text("خروج") }
                            }
                        }
                    }
                    if (busyText.isNotEmpty()) {
                        Text(busyText, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp).neonPanel(accent).padding(10.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun TopChip(label: String, color: Color, onClick: () -> Unit) {
        PadKey(label, 0, color, false, { action, _ -> if (action == KeyEvent.ACTION_UP) onClick() }, Modifier, 92.dp, 34.dp, RoundedCornerShape(17.dp))
    }

    @Composable
    private fun GameMenu(accent: Color) {
        var page by remember { mutableStateOf("main") }
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(520.dp).padding(16.dp).neonPanel(accent).padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(game.title, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${game.system.arabicName} • ${game.system.coreName}", color = Color.LightGray, fontSize = 12.sp)
                when (page) {
                    "main" -> {
                        MenuRow("▶ متابعة اللعب") { setMenu(false) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..3).forEach { slot ->
                                OutlinedButton(onClick = { saveState(slot) }, modifier = Modifier.weight(1f)) { Text("حفظ $slot") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..3).forEach { slot ->
                                val exists = Storage.stateFile(this@GameActivity, game.id, slot).exists()
                                OutlinedButton(onClick = { loadState(slot) }, enabled = exists, modifier = Modifier.weight(1f)) { Text("تحميل $slot") }
                            }
                        }
                        MenuRow(if (fastForward) "⏩ إيقاف التسريع" else "⏩ تسريع x3") { toggleFastForward(); setMenu(false) }
                        MenuRow(if (showPad) "🎮 إخفاء أزرار اللمس" else "🎮 إظهار أزرار اللمس") { showPad = !showPad; setMenu(false) }
                        MenuRow("🖥 فلتر الصورة: ${Settings.SHADERS[settings.shader.coerceIn(0, 3)]}") {
                            settings.shader = (settings.shader + 1) % Settings.SHADERS.size
                            retroView.shader = shaderFor(settings.shader)
                        }
                        MenuRow("⌘ أكواد الغش") { page = "cheats" }
                        MenuRow(if (lanHost == null) "📶 استقبال لاعب ثانٍ عبر Wi-Fi" else "📶 إيقاف اللاعب الثاني") { toggleLan() }
                        if (lanStatus.isNotEmpty()) Text(lanStatus, color = accent, fontSize = 13.sp)
                        if (settings.serverUrl.isNotEmpty()) {
                            MenuRow("☁ رفع الحفظ إلى السيرفر") { cloudUpload() }
                            MenuRow("☁ تنزيل الحفظ من السيرفر") { cloudDownload() }
                        }
                        MenuRow("↺ إعادة تشغيل اللعبة") { retroView.reset(); setMenu(false) }
                        MenuRow("⏏ خروج") { exitGame() }
                    }
                    "cheats" -> CheatsPage(accent) { page = "main" }
                }
            }
        }
    }

    @Composable
    private fun MenuRow(label: String, onClick: () -> Unit) {
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }
    }

    @Composable
    private fun CheatsPage(accent: Color, back: () -> Unit) {
        val cheats = remember { mutableStateListOf<Cheat>().apply { addAll(Cheats.load(this@GameActivity, game.id)) } }
        var name by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        fun commit() {
            val snapshot = cheats.toList()
            Cheats.save(this@GameActivity, game.id, snapshot)
            lifecycleScope.launch(Dispatchers.IO) { applyCheats(snapshot) }
        }
        Text("أدخل أكواد Game Genie / Pro Action Replay. يمكن فصل عدة أكواد بعلامة +", color = Color.LightGray, fontSize = 12.sp)
        cheats.forEachIndexed { i, c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = c.enabled, onCheckedChange = { cheats[i] = c.copy(enabled = it); commit() })
                Column(Modifier.weight(1f)) {
                    Text(c.name.ifEmpty { "كود ${i + 1}" }, color = Color.White)
                    Text(c.code, color = Color.Gray, fontSize = 12.sp)
                }
                TextButton(onClick = { cheats.removeAt(i); commit() }) { Text("حذف") }
            }
        }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("الكود") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (code.isNotBlank()) {
                    cheats.add(Cheat(name.trim(), code.trim(), true)); name = ""; code = ""; commit()
                }
            }) { Text("إضافة") }
            OutlinedButton(onClick = back) { Text("رجوع") }
        }
        Spacer(Modifier.size(4.dp))
        Text("قد تحتاج بعض الأكواد إلى إعادة تشغيل اللعبة.", color = accent, fontSize = 12.sp)
    }

    // ---- emulator actions -------------------------------------------------------------------

    private fun setMenu(open: Boolean) {
        menuOpen = open
        if (!ready) return
        if (open) {
            retroView.frameSpeed = 0
            retroView.audioEnabled = false
        } else {
            retroView.frameSpeed = if (fastForward) 3 else 1
            retroView.audioEnabled = settings.audio
        }
    }

    private fun toggleFastForward() {
        fastForward = !fastForward
        if (ready && !menuOpen) retroView.frameSpeed = if (fastForward) 3 else 1
    }

    /** Blocking (waits for the emulation thread) — call off the main thread. */
    private fun applyCheats(cheats: List<Cheat>) {
        if (!ready) return
        synchronized(this) {
            // Turn off what we enabled last time (indices shift when a cheat is deleted), then apply.
            appliedCheats.forEachIndexed { i, c ->
                if (c.enabled && c.code.isNotBlank()) runCatching { retroView.setCheat(i, false, c.code.trim()) }
            }
            cheats.forEachIndexed { i, c ->
                if (c.enabled && c.code.isNotBlank()) runCatching { retroView.setCheat(i, true, c.code.trim()) }
            }
            appliedCheats = cheats
        }
    }
    private var appliedCheats: List<Cheat> = emptyList()

    private fun saveState(slot: Int) {
        if (!ready) return toast("انتظر بدء اللعبة")
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                Storage.stateFile(this@GameActivity, game.id, slot).writeBytes(retroView.serializeState())
            }.isSuccess
            toast(if (ok) "تم الحفظ في الخانة $slot" else "فشل الحفظ")
        }
    }

    private fun loadState(slot: Int) {
        if (!ready) return
        lifecycleScope.launch(Dispatchers.IO) {
            val f = Storage.stateFile(this@GameActivity, game.id, slot)
            val ok = f.exists() && runCatching { retroView.unserializeState(f.readBytes()) }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                toast(if (ok) "تم تحميل الخانة $slot" else "فشل التحميل")
                if (ok) setMenu(false)
            }
        }
    }

    private fun persistSram(useEmulationThread: Boolean) {
        if (!ready) return
        runCatching {
            val bytes = retroView.serializeSRAM(useEmulationThread)
            if (bytes.isNotEmpty()) Storage.sramFile(this, game.id).writeBytes(bytes)
        }
    }

    private fun persistAutoState(useEmulationThread: Boolean) {
        if (!ready || !settings.autoSave) return
        runCatching {
            val bytes = retroView.serializeState(useEmulationThread)
            if (bytes.isNotEmpty()) Storage.stateFile(this, game.id, AUTO_SLOT).writeBytes(bytes)
        }
    }

    private fun exitGame() {
        persistSram(useEmulationThread = true)
        persistAutoState(useEmulationThread = true)
        finish()
    }

    private fun toggleLan() {
        val current = lanHost
        if (current != null) {
            current.stop(); lanHost = null; lanStatus = ""
            return
        }
        val host = LanHost(
            title = game.title,
            onInput = { action, key -> retroView.sendKeyEvent(action, key, 1) },
            onStatus = { runOnUiThread { lanStatus = it + "\nعنوانك: ${LanLink.localIp(this) ?: "غير متصل بـ Wi-Fi"}" } },
        )
        host.start()
        lanHost = host
        lanStatus = "عنوانك: ${LanLink.localIp(this) ?: "غير متصل بـ Wi-Fi"} — افتح «يد تحكم لاسلكية» في الجهاز الثاني"
    }

    private fun cloudUpload() {
        if (!ready) return
        busyText = "جارٍ الرفع…"
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val client = ServerClient(settings.serverUrl, settings.serverToken)
                client.uploadSave(game.id, "state", retroView.serializeState())
                val sram = retroView.serializeSRAM()
                if (sram.isNotEmpty()) client.uploadSave(game.id, "sram", sram)
            }
            withContext(Dispatchers.Main) {
                busyText = ""
                toast(result.fold({ "تم رفع الحفظ إلى السيرفر" }, { "فشل الرفع: ${it.message}" }))
            }
        }
    }

    private fun cloudDownload() {
        if (!ready) return
        busyText = "جارٍ التنزيل…"
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val bytes = ServerClient(settings.serverUrl, settings.serverToken).downloadSave(game.id, "state")
                check(retroView.unserializeState(bytes)) { "الملف لا يطابق هذه اللعبة" }
            }
            withContext(Dispatchers.Main) {
                busyText = ""
                toast(result.fold({ "تم تحميل الحفظ من السيرفر" }, { "فشل التنزيل: ${it.message}" }))
                if (result.isSuccess) setMenu(false)
            }
        }
    }

    // ---- lifecycle ---------------------------------------------------------------------------

    override fun onStop() {
        // The emulation thread is already paused here, so serialize directly.
        if (::retroView.isInitialized && ready) {
            persistSram(useEmulationThread = false)
            persistAutoState(useEmulationThread = false)
        }
        super.onStop()
    }

    override fun onDestroy() {
        lanHost?.stop()
        super.onDestroy()
    }

    // ---- physical controllers / keyboards ----------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::retroView.isInitialized || menuOpen) return super.dispatchKeyEvent(event)
        val key = mapKey(event.keyCode)
        if (key != null && (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)) {
            if (event.repeatCount == 0) {
                val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
                retroView.sendKeyEvent(event.action, key, port)
            }
            if (showPad && (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) showPad = false
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE && event.action == KeyEvent.ACTION_UP) {
            setMenu(true); return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::retroView.isInitialized && (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
            retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y), port)
            retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y), port)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun mapKey(code: Int): Int? = when (code) {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> code
        // Keyboard fallback (Bluetooth keyboards, emulators, Chromebooks)
        KeyEvent.KEYCODE_X -> KeyEvent.KEYCODE_BUTTON_A
        KeyEvent.KEYCODE_Z -> KeyEvent.KEYCODE_BUTTON_B
        KeyEvent.KEYCODE_S -> KeyEvent.KEYCODE_BUTTON_X
        KeyEvent.KEYCODE_A -> KeyEvent.KEYCODE_BUTTON_Y
        KeyEvent.KEYCODE_Q -> KeyEvent.KEYCODE_BUTTON_L1
        KeyEvent.KEYCODE_W -> KeyEvent.KEYCODE_BUTTON_R1
        KeyEvent.KEYCODE_ENTER -> KeyEvent.KEYCODE_BUTTON_START
        KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_SHIFT_RIGHT -> KeyEvent.KEYCODE_BUTTON_SELECT
        else -> null
    }

    private fun coreVariables(): Array<Variable> = when (game.system) {
        com.neon16.gx.core.ConsoleSystem.SEGA -> arrayOf(
            Variable("genesis_plus_gx_bram", "per game"),
            Variable("genesis_plus_gx_render", "single field"),
        )
        com.neon16.gx.core.ConsoleSystem.NES -> arrayOf(
            Variable("fceumm_palette", "default"),
        )
        com.neon16.gx.core.ConsoleSystem.SNES -> arrayOf()
    }

    private fun toast(msg: String) = runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }

    companion object {
        const val EXTRA_GAME_ID = "game_id"
        const val AUTO_SLOT = 0

        fun shaderFor(index: Int): ShaderConfig = when (index) {
            0 -> ShaderConfig.Default
            1 -> ShaderConfig.CRT
            2 -> ShaderConfig.LCD
            else -> ShaderConfig.Sharp
        }

        fun launch(context: Context, gameId: String) {
            context.startActivity(Intent(context, GameActivity::class.java).putExtra(EXTRA_GAME_ID, gameId))
        }
    }
}

package com.neon16.gx

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import org.json.JSONArray
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("neon", MODE_PRIVATE)
        setContent {
            var name by remember { mutableStateOf(prefs.getString("name", "NEON16 GX") ?: "NEON16 GX") }
            var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0).coerceIn(0, 5)) }
            var screen by remember { mutableStateOf("") }
            var query by remember { mutableStateOf("") }
            var games by remember { mutableStateOf(runCatching {
                val arr = JSONArray(prefs.getString("games", "[]"))
                List(arr.length()) { arr.getString(it) }
            }.getOrDefault(emptyList())) }
            var notice by remember { mutableStateOf("") }
            fun store(list: List<String>) {
                games = list
                prefs.edit().putString("games", JSONArray(list).toString()).apply()
            }
            fun title(uri: String): String = runCatching {
                contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else uri
                } ?: uri
            }.getOrDefault(uri)
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                val valid = uris.filter { u ->
                    val n = title(u.toString()).lowercase()
                    (n.endsWith(".sfc") || n.endsWith(".smc")) && runCatching {
                        contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }.isSuccess
                }
                store((games + valid.map { it.toString() }).distinct())
                notice = if (valid.isEmpty()) "لم يتم استيراد ملفات SNES" else "تم استيراد ${valid.size} ملف"
                screen = "المكتبة"
            }
            val colors = listOf(Color(0xFFE040FB), Color(0xFF00E5FF), Color(0xFF39FF14), Color(0xFFFF1744), Color(0xFFFFD700), Color(0xFFEEEEFF))
            val accent = colors[theme]
            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = Color(0xFF080A14))) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(16.dp)) {
                    Text(name, color = accent, style = MaterialTheme.typography.headlineMedium)
                    Text("16-BIT  /  ${games.size} ROMs", color = Color.LightGray)
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = accent.copy(alpha = .5f))
                    Spacer(Modifier.height(16.dp))
                    if (screen.isEmpty()) {
                        val items = listOf("تشغيل لعبة", "المكتبة", "اللعب أونلاين", "Wi-Fi LAN", "أكواد الغش", "الحفظ", "الثيمات", "الإعدادات")
                        LazyVerticalGrid(columns = GridCells.Adaptive(145.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(items.size) { i ->
                                val c = if (theme == 0) colors[i % colors.size] else accent
                                Box(Modifier.fillMaxWidth().height(116.dp).background(Brush.verticalGradient(listOf(c.copy(alpha = .24f), Color(0xFF101525))), RoundedCornerShape(16.dp)).border(2.dp, Brush.linearGradient(listOf(c, c.copy(alpha = .25f), c)), RoundedCornerShape(16.dp)).clickable { screen = items[i] }.padding(12.dp), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(listOf("▶", "▤", "◎", "◉", "⌘", "▣", "◈", "⚙")[i], color = c, style = MaterialTheme.typography.headlineMedium)
                                        Text(items[i], color = c)
                                    }
                                }
                            }
                        }
                    } else {
                        TextButton(onClick = { screen = "" }) { Text("رجوع") }
                        Text(screen, color = accent)
                        if (screen == "الثيمات" || screen == "الإعدادات") {
                            OutlinedTextField(value = name, onValueChange = { name = it; prefs.edit().putString("name", it).apply() }, label = { Text("اسم الواجهة") })
                            listOf("RGB", "Cyber Blue", "Green", "Red", "Gold", "Ice").forEachIndexed { i, label ->
                                TextButton(onClick = { theme = i; prefs.edit().putInt("theme", i).apply() }) { Text(label, color = colors[i]) }
                            }
                        } else if (screen == "المكتبة" || screen == "تشغيل لعبة") {
                            Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text("استيراد ملفات SFC / SMC") }
                            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("بحث") })
                            Text(notice, color = accent)
                            LazyVerticalGrid(columns = GridCells.Adaptive(180.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val filtered = games.filter { title(it).contains(query, ignoreCase = true) }
                                items(filtered.size) { i ->
                                    val uri = filtered[i]
                                    Card(Modifier.padding(4.dp)) {
                                        Column(Modifier.padding(12.dp)) {
                                            Text(title(uri))
                                            TextButton(onClick = { notice = "محرك المحاكاة غير مدمج بعد" }) { Text("تشغيل") }
                                            TextButton(onClick = { store(games - uri) }) { Text("إزالة من المكتبة") }
                                        }
                                    }
                                }
                            }
                        } else Text("قيد التطوير — محرك المحاكاة غير مدمج بعد")
                    }
                }
            }
        }
    }
}

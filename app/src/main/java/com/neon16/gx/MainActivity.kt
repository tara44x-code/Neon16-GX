package com.neon16.gx

import android.os.Bundle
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
            val colors = listOf(Color(0xFFE040FB), Color(0xFF00E5FF), Color(0xFF39FF14), Color(0xFFFF1744), Color(0xFFFFD700), Color(0xFFEEEEFF))
            val accent = colors[theme]
            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = Color(0xFF080A14))) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(16.dp)) {
                    Text(name, color = accent, style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(16.dp))
                    if (screen.isEmpty()) {
                        val items = listOf("تشغيل لعبة", "المكتبة", "اللعب أونلاين", "Wi-Fi LAN", "أكواد الغش", "الحفظ", "الثيمات", "الإعدادات")
                        LazyVerticalGrid(columns = GridCells.Adaptive(145.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(items.size) { i ->
                                val c = if (theme == 0) colors[i % colors.size] else accent
                                Box(Modifier.fillMaxWidth().height(90.dp).border(2.dp, c, RoundedCornerShape(16.dp)).clickable { screen = items[i] }.padding(16.dp)) { Text(items[i], color = c) }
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
                        } else Text("قيد التطوير — محرك المحاكاة غير مدمج بعد")
                    }
                }
            }
        }
    }
}

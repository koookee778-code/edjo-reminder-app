package com.edjo.reminder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val deepToken = intent?.data?.getQueryParameter("token").orEmpty()
        val deepUrl = intent?.data?.getQueryParameter("url").orEmpty()
        val deepCode = intent?.data?.getQueryParameter("code").orEmpty()

        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requestPermissions.launch(perms.toTypedArray())

        if (Prefs.isPaired(this)) {
            startForegroundStream()
        }

        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                var themeId by remember { mutableStateOf(Prefs.themeId(this@MainActivity)) }
                val preset = presetById(themeId)
                var paired by remember { mutableStateOf(Prefs.isPaired(this@MainActivity)) }

                AppleGlassBackdrop(preset) {
                    if (!paired) {
                        PairingScreen(
                            preset = preset,
                            initialToken = deepToken,
                            initialUrl = deepUrl.ifBlank { Prefs.serverUrl(this@MainActivity) },
                            initialCode = deepCode,
                            onPaired = {
                                paired = true
                                startForegroundStream()
                            },
                            onOpenOverlayPerm = { openOverlaySettings() }
                        )
                    } else {
                        MainDashboard(
                            preset = preset,
                            onThemeChanged = { id ->
                                Prefs.setThemeId(this@MainActivity, id)
                                themeId = id
                            },
                            onOpenOverlayPerm = { openOverlaySettings() },
                            onOpenBatterySettings = { openBatteryOptimization() },
                            onUnpair = {
                                Prefs.clearPairing(this@MainActivity)
                                stopService(Intent(this@MainActivity, EdjoStreamService::class.java))
                                paired = false
                            }
                        )
                    }
                }
            }
        }
    }

    private fun startForegroundStream() {
        val svc = Intent(this, EdjoStreamService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
    }

    private fun openOverlaySettings() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun openBatteryOptimization() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
    }

    @Composable
    private fun PairingScreen(
        preset: AppleGlassPreset,
        initialToken: String,
        initialUrl: String,
        initialCode: String,
        onPaired: () -> Unit,
        onOpenOverlayPerm: () -> Unit
    ) {
        var unifiedToken by remember { mutableStateOf(initialToken) }
        var showManual by remember { mutableStateOf(initialToken.isBlank() && initialUrl.isNotBlank() && initialCode.isNotBlank()) }
        var serverUrl by remember { mutableStateOf(initialUrl) }
        var code by remember { mutableStateOf(initialCode) }
        var loading by remember { mutableStateOf(false) }
        var errMsg by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()

        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(Modifier.height(12.dp))
                Text("تذكير Edjo", color = preset.textPrimary, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(
                    "ثيمات أبل الشفافة • تذكيرات عائمة • مكالمات صوتية عبر Groq",
                    color = preset.textSecondary,
                    fontSize = 14.sp
                )
            }

            item {
                AppleGlassCard(preset = preset) {
                    Text("ربط سريع بمفتاح واحد", color = preset.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "انسخ رسالة التوكن اللي بعتها إدجو على الواتساب والصقها هنا مرة واحدة بس.",
                        color = preset.textSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = unifiedToken,
                        onValueChange = { unifiedToken = it.trim() },
                        label = { Text("توكن الربط (EDJO1...)") },
                        placeholder = { Text("الصق التوكن هنا...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { showManual = !showManual }) {
                        Text(if (showManual) "إخفاء الإدخال اليدوي" else "أو إدخال رابط السيرفر والكود يدوياً", color = preset.accent, fontSize = 12.sp)
                    }
                    if (showManual) {
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("رابط السيرفر (Server URL)") },
                            placeholder = { Text("https://....app.lhr.life") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.uppercase() },
                            label = { Text("كود التفعيل (مثال: EDJO-7K9P)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (errMsg.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(errMsg, color = Color(0xFFFF453A), fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        enabled = !loading,
                        onClick = {
                            val decoded = if (unifiedToken.isNotBlank()) ApiClient.decodePairingToken(unifiedToken) else null
                            val targetUrl = decoded?.first ?: serverUrl.trim()
                            val targetCode = decoded?.second ?: code.trim()
                            if (unifiedToken.isNotBlank() && decoded == null) {
                                errMsg = "صيغة التوكن غير صحيحة — انسخ رسالة التوكن بالكامل من الواتساب"
                                return@Button
                            }
                            if (targetUrl.isBlank() || targetCode.isBlank()) {
                                errMsg = "الصق توكن الربط (EDJO1...) أولاً"
                                return@Button
                            }
                            loading = true
                            errMsg = ""
                            scope.launch {
                                val res = ApiClient.pair(targetUrl, targetCode, Build.MODEL ?: "Android")
                                loading = false
                                if (res.ok) {
                                    Prefs.savePairing(this@MainActivity, targetUrl, res.deviceToken, res.agentName)
                                    onPaired()
                                } else {
                                    errMsg = res.error
                                }
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = preset.accent),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        if (loading) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(22.dp))
                        else Text("ربط وتفعيل الآن", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            item {
                AppleGlassCard(preset = preset) {
                    Text("صلاحيات الظهور والمكالمات", color = preset.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenOverlayPerm,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تفعيل الظهور فوق التطبيقات (Overlay)")
                    }
                }
            }
        }
    }

    @Composable
    private fun MainDashboard(
        preset: AppleGlassPreset,
        onThemeChanged: (String) -> Unit,
        onOpenOverlayPerm: () -> Unit,
        onOpenBatterySettings: () -> Unit,
        onUnpair: () -> Unit
    ) {
        var tab by remember { mutableIntStateOf(0) }
        val connected by StreamStatus.connected.collectAsState()
        val statusMsg by StreamStatus.lastSyncMessage.collectAsState()
        val evVersion by StreamStatus.eventsVersion.collectAsState()
        val events = remember(evVersion) { Prefs.loadEvents(this@MainActivity) }
        val scope = rememberCoroutineScope()

        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(containerColor = preset.cardFill) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Rounded.NotificationsActive, null) },
                        label = { Text("التذكيرات") }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Rounded.Mic, null) },
                        label = { Text("أمر لـ Edjo") }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Rounded.Palette, null) },
                        label = { Text("الثيمات") }
                    )
                }
            }
        ) { inner ->
            when (tab) {
                0 -> HomeTab(
                    preset = preset,
                    modifier = Modifier.padding(inner),
                    connected = connected,
                    statusMsg = statusMsg,
                    events = events,
                    onCallEdjo = {
                        startActivity(Intent(this@MainActivity, CallActivity::class.java).apply {
                            putExtra("incoming", false)
                            putExtra("reason", "مكالمة صوتية مع Edjo عبر Groq")
                        })
                    },
                    onTestOverlay = {
                        if (!Settings.canDrawOverlays(this@MainActivity)) {
                            onOpenOverlayPerm()
                        } else {
                            startService(Intent(this@MainActivity, OverlayReminderService::class.java).apply {
                                putExtra("event_id", "local_test")
                                putExtra("kind", "medicine")
                                putExtra("title", "ميعاد الدواء 💊")
                                putExtra("body", "معاد الجرعة اليومية — ثيم أبل الزجاجي شغال!")
                                putExtra("snooze_minutes", 10)
                            })
                        }
                    },
                    onTestIncomingCall = {
                        startActivity(Intent(this@MainActivity, CallActivity::class.java).apply {
                            putExtra("incoming", true)
                            putExtra("reason", "تذكير مهم من Edjo (معاينة)")
                            putExtra("opening_line", "أهلاً يا ميدو! أنا برن عليك أفكرك بميعادك دلوقتي.")
                        })
                    },
                    onAck = { id, act ->
                        scope.launch {
                            ApiClient.ack(Prefs.serverUrl(this@MainActivity), Prefs.deviceToken(this@MainActivity), id, act)
                            val updated = Prefs.loadEvents(this@MainActivity).map { if (it.id == id) it.copy(status = act) else it }
                            Prefs.saveEvents(this@MainActivity, updated)
                            StreamStatus.eventsVersion.value++
                        }
                    }
                )

                1 -> QuickCommandTab(preset = preset, modifier = Modifier.padding(inner))

                2 -> ThemesSettingsTab(
                    preset = preset,
                    modifier = Modifier.padding(inner),
                    onThemeChanged = onThemeChanged,
                    onOpenOverlayPerm = onOpenOverlayPerm,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onUnpair = onUnpair
                )
            }
        }
    }

    @Composable
    private fun HomeTab(
        preset: AppleGlassPreset,
        modifier: Modifier,
        connected: Boolean,
        statusMsg: String,
        events: List<ReminderItem>,
        onCallEdjo: () -> Unit,
        onTestOverlay: () -> Unit,
        onTestIncomingCall: () -> Unit,
        onAck: (String, String) -> Unit
    ) {
        LazyColumn(
            modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("تذكير Edjo", color = preset.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(statusMsg, color = preset.textSecondary, fontSize = 12.sp)
                    }
                    Surface(
                        shape = CircleShape,
                        color = (if (connected) Color(0xFF30D158) else Color(0xFFFF9F0A)).copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, if (connected) Color(0xFF30D158) else Color(0xFFFF9F0A))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(8.dp).background(if (connected) Color(0xFF30D158) else Color(0xFFFF9F0A), CircleShape)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (connected) "متصل" else "جاري الربط",
                                color = preset.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            item {
                AppleGlassCard(preset = preset) {
                    Text("اتصال صوتي مباشر", color = preset.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("اتكلم مع Edjo مباشرة باستخدام Groq وأدواته حتى بدون واتساب", color = preset.textSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onCallEdjo,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = preset.secondaryAccent),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Call, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("اتصل بـ Edjo الآن", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onTestOverlay,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("تجربة مستطيل عائم", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onTestIncomingCall,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("تجربة رنة واردة", fontSize = 12.sp)
                        }
                    }
                }
            }

            item {
                Text("التذكيرات والتنبيهات الأخيرة", color = preset.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }

            if (events.isEmpty()) {
                item {
                    AppleGlassCard(preset = preset) {
                        Text(
                            "لا توجد تذكيرات مسجلة بعد. اطلب من Edjo يظبطلك تذكير دواء أو متابعة قناة أو ميعاد، وهينور هنا وفي المستطيل العائم!",
                            color = preset.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(events, key = { it.id }) { ev ->
                    AppleGlassCard(preset = preset) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(ev.title, color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(ev.status, color = preset.accent, fontSize = 12.sp)
                        }
                        if (ev.body.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(ev.body, color = preset.textSecondary, fontSize = 13.sp)
                        }
                        if (ev.status == "pending") {
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onAck(ev.id, "snoozed") }, shape = RoundedCornerShape(12.dp)) {
                                    Text("تأجيل ${ev.snoozeMinutes}د", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { onAck(ev.id, "dismissed") }, shape = RoundedCornerShape(12.dp)) {
                                    Text("إغلاق", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    @Composable
    private fun QuickCommandTab(preset: AppleGlassPreset, modifier: Modifier) {
        var input by remember { mutableStateOf("") }
        var reply by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("أمر مباشر لـ Edjo", color = preset.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            AppleGlassCard(preset = preset) {
                Text(
                    "اكتب تذكير، طلب متابعة موقع/قناة، أو أي مهمة — Edjo هينفذها ويرد عليك صوت وكتابة.",
                    color = preset.textSecondary,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("مثال: فكرني كل يوم الساعة 9 بالدواء") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !busy && input.isNotBlank(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val res = ApiClient.sendTextCommand(
                                Prefs.serverUrl(this@MainActivity),
                                Prefs.deviceToken(this@MainActivity),
                                input,
                                Prefs.voiceGender(this@MainActivity)
                            )
                            busy = false
                            if (res.ok) {
                                reply = res.replyText
                                res.audioBytes?.let { GentleAudio.playMp3Bytes(this@MainActivity, it) }
                            } else {
                                reply = "خطأ: ${res.error}"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = preset.accent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                    else Text("إرسال وتنفيذ", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            if (reply.isNotBlank()) {
                AppleGlassCard(preset = preset) {
                    Text("رد Edjo:", color = preset.accent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(reply, color = preset.textPrimary, fontSize = 14.sp)
                }
            }
        }
    }

    @Composable
    private fun ThemesSettingsTab(
        preset: AppleGlassPreset,
        modifier: Modifier,
        onThemeChanged: (String) -> Unit,
        onOpenOverlayPerm: () -> Unit,
        onOpenBatterySettings: () -> Unit,
        onUnpair: () -> Unit
    ) {
        var alpha by remember { mutableFloatStateOf(Prefs.overlayAlpha(this@MainActivity)) }
        var gentle by remember { mutableStateOf(Prefs.gentleToneEnabled(this@MainActivity)) }
        var voice by remember { mutableStateOf(Prefs.voiceGender(this@MainActivity)) }

        LazyColumn(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("ثيمات أبل الشفافة والإعدادات", color = preset.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            item {
                AppleGlassCard(preset = preset) {
                    Text("اختر ثيم التطبيق والنافذة العائمة", color = preset.textPrimary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    APPLE_GLASS_PRESETS.forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onThemeChanged(p.id) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(20.dp).background(p.accent, CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(p.labelAr, color = preset.textPrimary, modifier = Modifier.weight(1f))
                            RadioButton(selected = preset.id == p.id, onClick = { onThemeChanged(p.id) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("شفافية المستطيل العائم (${(alpha * 100).toInt()}%)", color = preset.textSecondary, fontSize = 13.sp)
                    Slider(
                        value = alpha,
                        onValueChange = {
                            alpha = it
                            Prefs.setOverlayAlpha(this@MainActivity, it)
                        },
                        valueRange = 0.45f..0.96f
                    )
                }
            }
            item {
                AppleGlassCard(preset = preset) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("نغمة تنبيه هادئة (غير مزعجة)", color = preset.textPrimary, modifier = Modifier.weight(1f))
                        Switch(checked = gentle, onCheckedChange = {
                            gentle = it
                            Prefs.setGentleToneEnabled(this@MainActivity, it)
                        })
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("صوت Edjo في المكالمات:", color = preset.textSecondary, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = voice == "male", onClick = {
                            voice = "male"; Prefs.setVoiceGender(this@MainActivity, "male")
                        }, label = { Text("مصري (رجل)") })
                        FilterChip(selected = voice == "female", onClick = {
                            voice = "female"; Prefs.setVoiceGender(this@MainActivity, "female")
                        }, label = { Text("مصري (سيدة)") })
                    }
                }
            }
            item {
                AppleGlassCard(preset = preset) {
                    Text("الصلاحيات والاتصال", color = preset.textPrimary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenOverlayPerm, modifier = Modifier.fillMaxWidth()) {
                        Text(if (Settings.canDrawOverlays(this@MainActivity)) "صلاحية الظهور فوق الشاشة: مفعلة ✅" else "تفعيل الظهور فوق التطبيقات")
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) {
                        Text("السماح بالعمل في الخلفية بدون توقف")
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("السيرفر: ${Prefs.serverUrl(this@MainActivity)}", color = preset.textSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onUnpair) {
                        Text("إلغاء ربط الجهاز وإدخال كود جديد", color = Color(0xFFFF453A))
                    }
                }
            }
        }
    }
}

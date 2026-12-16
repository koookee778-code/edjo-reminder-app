package com.edjo.reminder

import android.Manifest
import android.app.AlarmManager
import android.content.Context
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var permRefreshTick = mutableIntStateOf(0)

    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permRefreshTick.intValue++
    }

    override fun onResume() {
        super.onResume()
        AppState.foreground = true
        permRefreshTick.intValue++
    }

    override fun onPause() {
        AppState.foreground = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTestIntents(intent)
    }

    /** Test hooks driven by adb/CI: they work whether the app was cold or already open. */
    private fun handleTestIntents(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("test_payment", false)) {
            ApprovalNotifier.showTest(this)
        }
        intent.getStringExtra("test_set_pin")?.let { pin ->
            if (pin.isBlank()) Prefs.setPin(this, null) else Prefs.setPin(this, pin)
        }
        if (intent.getBooleanExtra("test_overlay", false)) {
            OverlayReminderService.showTestApproval(this)
        }
        if (intent.getBooleanExtra("test_unpair", false)) {
            Prefs.clearPairing(this)
        }
        if (intent.getBooleanExtra("test_gate_passed", false)) {
            Prefs.setPermissionsGatePassed(this, true)
        }
        // CI pairing hook: the same ApiClient.pair() the pairing screen calls, without the UI.
        val hookUrl = intent.getStringExtra("test_pair_url").orEmpty()
        val hookCode = intent.getStringExtra("test_pair_code").orEmpty()
        if (hookUrl.isNotBlank() && hookCode.isNotBlank()) {
            Thread {
                val res = kotlinx.coroutines.runBlocking {
                    ApiClient.pair(hookUrl, hookCode, android.os.Build.MODEL ?: "Android")
                }
                android.util.Log.i(
                    "EdjoVoice",
                    "test-pair ok=${res.ok} tokenLen=${res.deviceToken.length} err=${res.error}"
                )
                if (res.ok) {
                    Prefs.savePairing(this, hookUrl, res.deviceToken, res.agentName, "")
                    startForegroundStream()
                }
            }.start()
        }
        // Lets CI point the app at a test agent and open the call screen.
        if (intent.hasExtra("test_server_url") || intent.hasExtra("test_token")) {
            Prefs.savePairing(
                this,
                intent.getStringExtra("test_server_url").orEmpty(),
                intent.getStringExtra("test_token").orEmpty(),
                "إدجو",
                ""
            )
        }
        if (intent.getBooleanExtra("call_now", false)) {
            startActivity(Intent(this, CallActivity::class.java).apply {
                putExtra("incoming", false)
                putExtra("reason", "مكالمة تجريبية من CI")
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val deepToken = intent?.data?.getQueryParameter("token").orEmpty()
        val deepUrl = intent?.data?.getQueryParameter("url").orEmpty()
        val deepCode = intent?.data?.getQueryParameter("code").orEmpty()

        // Lets a test or `adb` post a real payment notification or the floating card without touching the UI.
        handleTestIntents(intent)

        if (Prefs.isPaired(this)) {
            startForegroundStream()
        }

        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                var themeId by remember { mutableStateOf(Prefs.themeId(this@MainActivity)) }
                val preset = presetById(themeId)
                var paired by remember { mutableStateOf(Prefs.isPaired(this@MainActivity)) }
                val tick by permRefreshTick
                val allCoreGranted = remember(tick) { hasCorePermissions() }
                var gatePassed by remember { mutableStateOf(Prefs.permissionsGatePassed(this@MainActivity) && allCoreGranted) }
                var suggestPin by remember {
                    mutableStateOf(Prefs.pinSuggestionPending(this@MainActivity) && !Prefs.hasPin(this@MainActivity))
                }

                ProGlassBackdrop(preset) {
                    if (!gatePassed) {
                        PermissionsGateScreen(
                            preset = preset,
                            refreshTick = tick,
                            onGrantNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    requestPermissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                                }
                            },
                            onGrantMic = {
                                requestPermissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            },
                            onGrantOverlay = { openOverlaySettings() },
                            onGrantExactAlarm = { openExactAlarmSettings() },
                            onGrantBattery = { openBatteryOptimization() },
                            onContinue = {
                                Prefs.setPermissionsGatePassed(this@MainActivity, true)
                                gatePassed = true
                            }
                        )
                    } else if (!paired) {
                        PairingScreen(
                            preset = preset,
                            initialToken = deepToken,
                            initialUrl = deepUrl.ifBlank { Prefs.serverUrl(this@MainActivity) },
                            initialCode = deepCode,
                            onPaired = {
                                paired = true
                                startForegroundStream()
                            }
                        )
                    } else {
                        if (suggestPin) {
                            PinSetupDialog(
                                onDismiss = {
                                    suggestPin = false
                                    Prefs.setPinSuggestionPending(this@MainActivity, false)
                                },
                                onSaved = {
                                    suggestPin = false
                                    Prefs.setPinSuggestionPending(this@MainActivity, false)
                                },
                                title = "تحمي تأكيد الدفع برمز؟",
                                intro = "أكدت دفع من غير رمز. تحب تضيف رمز PIN (4-8 أرقام) يتطلب منك قبل أي تأكيد دفع؟"
                            )
                        }
                        MainDashboard(
                            preset = preset,
                            onThemeChanged = { id ->
                                Prefs.setThemeId(this@MainActivity, id)
                                themeId = id
                            },
                            onOpenPermissions = { gatePassed = false },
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

    private fun hasNotificationsPerm(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun hasMicPerm(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun hasOverlayPerm(): Boolean = Settings.canDrawOverlays(this)

    private fun hasExactAlarmPerm(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    private fun hasBatteryExempt(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun hasCorePermissions(): Boolean = hasNotificationsPerm() && hasMicPerm() && hasOverlayPerm()

    private fun startForegroundStream() {
        val svc = Intent(this, EdjoStreamService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
    }

    private fun openOverlaySettings() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun openBatteryOptimization() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
    }

    @Composable
    private fun PermissionsGateScreen(
        preset: ProGlassPreset,
        refreshTick: Int,
        onGrantNotifications: () -> Unit,
        onGrantMic: () -> Unit,
        onGrantOverlay: () -> Unit,
        onGrantExactAlarm: () -> Unit,
        onGrantBattery: () -> Unit,
        onContinue: () -> Unit
    ) {
        val notifOk = remember(refreshTick) { hasNotificationsPerm() }
        val overlayOk = remember(refreshTick) { hasOverlayPerm() }
        val micOk = remember(refreshTick) { hasMicPerm() }
        val alarmOk = remember(refreshTick) { hasExactAlarmPerm() }
        val batteryOk = remember(refreshTick) { hasBatteryExempt() }
        val coreReady = notifOk && overlayOk && micOk

        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(Modifier.height(8.dp))
                Text("إعداد الصلاحيات المطلوبة", color = preset.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "عشان تطبيق إدجو يشتغل بكفاءة زي Truecaller (مستطيل عائم + مكالمات + منبه الفجر بدون نت)، لازم توافق على الصلاحيات التالية:",
                    color = preset.textSecondary,
                    fontSize = 13.sp
                )
            }

            item {
                PermCard(
                    preset = preset,
                    icon = Icons.Rounded.NotificationsActive,
                    title = "إذن الإشعارات والتنبيهات التفاعلية",
                    why = "لعرض تذكيرات الدواء والدروس، والأسئلة التفاعلية بأزرار (نعم / لا / عام / خاص) وإشعارات انتهاء المهام.",
                    granted = notifOk,
                    required = true,
                    onClick = onGrantNotifications
                )
            }
            item {
                PermCard(
                    preset = preset,
                    icon = Icons.Rounded.Layers,
                    title = "الظهور فوق التطبيقات (Overlay)",
                    why = "لعرض مستطيل التذكير العائم في أعلى الشاشة فوق أي تطبيق زي Truecaller، وشاشة المكالمة الفورية.",
                    granted = overlayOk,
                    required = true,
                    onClick = onGrantOverlay
                )
            }
            item {
                PermCard(
                    preset = preset,
                    icon = Icons.Rounded.Mic,
                    title = "إذن الميكروفون",
                    why = "عشان تقدر تتكلم مع إدجو لايف في المكالمات الصوتية عبر Groq وتديه أوامر مباشرة.",
                    granted = micOk,
                    required = true,
                    onClick = onGrantMic
                )
            }
            item {
                PermCard(
                    preset = preset,
                    icon = Icons.Rounded.Alarm,
                    title = "المنبهات الدقيقة (بدون إنترنت)",
                    why = "لتشغيل منبهات صلاة الفجر والتذكيرات الإجبارية في ثوانيها حتى لو الإنترنت فاصل أو السيرفر مقفول.",
                    granted = alarmOk,
                    required = false,
                    onClick = onGrantExactAlarm
                )
            }
            item {
                PermCard(
                    preset = preset,
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "استثناء البطارية (عدم الإيقاف بالخلفية)",
                    why = "عشان جلسة السيرفر ما تفصلش أبداً ويوصلّك أي رن أو إشعار والموبايل مقفول.",
                    granted = batteryOk,
                    required = false,
                    onClick = onGrantBattery
                )
            }

            item {
                Spacer(Modifier.height(6.dp))
                Button(
                    enabled = coreReady,
                    onClick = onContinue,
                    colors = ButtonDefaults.buttonColors(containerColor = preset.accent),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Text(
                        if (coreReady) "متابعة إلى التطبيق" else "فعّل الصلاحيات الثلاثة الأساسية أولاً",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    @Composable
    private fun PermCard(
        preset: ProGlassPreset,
        icon: ImageVector,
        title: String,
        why: String,
        granted: Boolean,
        required: Boolean,
        onClick: () -> Unit
    ) {
        ProGlassCard(preset = preset) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = (if (granted) Color(0xFF1ED760) else preset.accent).copy(alpha = 0.20f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = if (granted) Color(0xFF1ED760) else preset.accent)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(if (required) "إلزامي" else "موصى به جداً", color = preset.accent, fontSize = 11.sp)
                }
                if (granted) {
                    Text("مفعل ✅", color = Color(0xFF1ED760), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                } else {
                    Button(
                        onClick = onClick,
                        colors = ButtonDefaults.buttonColors(containerColor = preset.accent),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("منح الإذن", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(why, color = preset.textSecondary, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }

    @Composable
    private fun PairingScreen(
        preset: ProGlassPreset,
        initialToken: String,
        initialUrl: String,
        initialCode: String,
        onPaired: () -> Unit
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
                Spacer(Modifier.height(14.dp))
                Text("إدجو", color = preset.textPrimary, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text("نسخة احترافية • تنبيهات تروكولر العائمة • مكالمات صوتية عبر Groq", color = preset.textSecondary, fontSize = 13.sp)
            }

            item {
                ProGlassCard(preset = preset) {
                    Text("ربط مباشر بمفتاح واحد", color = preset.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "انسخ رسالة التوكن المستقلة اللي بعتها إدجو على الواتساب والصقها هنا مرة واحدة.",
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
                        Text(if (showManual) "إخفاء الإدخال اليدوي" else "إدخال يدوي (الرابط + الكود)", color = preset.accent, fontSize = 12.sp)
                    }
                    if (showManual) {
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("رابط السيرفر") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.uppercase() },
                            label = { Text("كود التفعيل") },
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
                            val targetUrl = decoded?.serverUrl ?: serverUrl.trim()
                            val targetLocal = decoded?.localUrl ?: ""
                            val targetCode = decoded?.code ?: code.trim()
                            if (unifiedToken.isNotBlank() && decoded == null) {
                                errMsg = "صيغة التوكن غير صحيحة — انسخ التوكن بالكامل من الواتساب"
                                return@Button
                            }
                            if (targetUrl.isBlank() || targetCode.isBlank()) {
                                errMsg = "الصق توكن الربط (EDJO1...) أولاً"
                                return@Button
                            }
                            loading = true
                            errMsg = ""
                            scope.launch {
                                val res = ApiClient.pair(targetUrl, targetCode, Build.MODEL ?: "Android", targetLocal)
                                loading = false
                                if (res.ok) {
                                    Prefs.savePairing(
                                        this@MainActivity,
                                        targetUrl.ifBlank { res.matchedUrl },
                                        res.deviceToken,
                                        res.agentName,
                                        targetLocal
                                    )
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
        }
    }

    @Composable
    private fun MainDashboard(
        preset: ProGlassPreset,
        onThemeChanged: (String) -> Unit,
        onOpenPermissions: () -> Unit,
        onUnpair: () -> Unit
    ) {
        // A link or a notification can open the chat directly: edjo://app?tab=chat
        var tab by remember {
            mutableIntStateOf(
                when (intent?.getStringExtra("tab")) {
                    "chat" -> 3
                    "downloads" -> 4
                    "settings" -> 2
                    else -> 0
                }
            )
        }
        val connected by StreamStatus.connected.collectAsState()
        val statusMsg by StreamStatus.lastSyncMessage.collectAsState()
        val evVersion by StreamStatus.eventsVersion.collectAsState()
        val voiceVersion by StreamStatus.voiceVersion.collectAsState()
        val events = remember(evVersion) { Prefs.loadEvents(this@MainActivity) }
        val scope = rememberCoroutineScope()

        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                Box(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = if (preset.isDark) Color(0xF00B0B0E) else Color(0xF5FFFFFF),
                        border = BorderStroke(1.dp, preset.cardBorder),
                        shadowElevation = 10.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            BottomTabItem(preset, "الرئيسية", Icons.Rounded.NotificationsActive, tab == 0) { tab = 0 }
                            BottomTabItem(preset, "الأوامر", Icons.Rounded.Mic, tab == 1) { tab = 1 }
                            BottomTabItem(preset, "الأصوات", Icons.Rounded.Tune, tab == 2) { tab = 2 }
                            BottomTabItem(preset, "الدردشة", Icons.Rounded.Chat, tab == 3) { tab = 3 }
                            BottomTabItem(preset, "تحميلات", Icons.Rounded.Download, tab == 4) { tab = 4 }
                        }
                    }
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
                            putExtra("reason", "مكالمة صوتية مباشرة مع إدجو")
                        })
                    },
                    onTestOverlay = {
                        startService(Intent(this@MainActivity, OverlayReminderService::class.java).apply {
                            putExtra("event_id", "local_test")
                            putExtra("kind", "ask")
                            putExtra("title", "سؤال تفاعلي من إدجو")
                            putExtra("body", "بحثت عن المطاعم القريبة — تحب أعمل بحث أعمق على خرائط جوجل؟")
                            putExtra("actions_json", """[{"id":"yes","label":"نعم، بحث أعمق"},{"id":"no","label":"لا"}]""")
                        })
                    },
                    onTestMandatoryCall = {
                        startActivity(Intent(this@MainActivity, CallActivity::class.java).apply {
                            putExtra("incoming", true)
                            putExtra("mandatory", true)
                            putExtra("snooze_minutes", 5)
                            putExtra("reason", "تذكير صلاة الفجر (إجباري)")
                            putExtra("opening_line", "أهلاً يا ميدو، حان الآن موعد صلاة الفجر، قم توضأ وصلي.")
                        })
                    },
                    onAck = { id, act, actId, actLabel ->
                        if (actId == "approve" && Prefs.hasPin(this@MainActivity)) {
                            // Same PIN gate as the notification action.
                            startActivity(Intent(this@MainActivity, PinGateActivity::class.java).apply {
                                putExtra("event_id", id)
                                putExtra("action_id", actId)
                                putExtra("action_label", actLabel)
                            })
                        } else {
                            EventAck.send(this@MainActivity, id, act, actId, actLabel, null)
                        }
                    }
                )

                1 -> QuickCommandTab(preset = preset, modifier = Modifier.padding(inner))

                3 -> ChatTab(preset = preset, modifier = Modifier.padding(inner))
                4 -> DownloadsTab(preset = preset, modifier = Modifier.padding(inner))
                2 -> VoicesAndThemesTab(
                    preset = preset,
                    modifier = Modifier.padding(inner),
                    voiceVersion = voiceVersion,
                    onThemeChanged = onThemeChanged,
                    onOpenPermissions = onOpenPermissions,
                    onUnpair = onUnpair
                )
            }
        }
    }

    @Composable
    private fun BottomTabItem(
        preset: ProGlassPreset,
        label: String,
        icon: ImageVector,
        selected: Boolean,
        onClick: () -> Unit
    ) {
        // the neon is the mark, not the surface: a tinted pill with a cyan icon and label
        val fg = if (selected) preset.accent else preset.textSecondary
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (selected) preset.accent.copy(alpha = 0.12f) else Color.Transparent,
            modifier = Modifier.clickable(onClick = onClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = fg, modifier = Modifier.size(if (selected) 18.dp else 20.dp))
                if (selected) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        label,
                        color = fg,
                        fontSize = 11.sp,
                        maxLines = 1,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    @Composable
    private fun HomeTab(
        preset: ProGlassPreset,
        modifier: Modifier,
        connected: Boolean,
        statusMsg: String,
        events: List<ReminderItem>,
        onCallEdjo: () -> Unit,
        onTestOverlay: () -> Unit,
        onTestMandatoryCall: () -> Unit,
        onAck: (String, String, String?, String?) -> Unit
    ) {
        val overlayOk = Settings.canDrawOverlays(this@MainActivity)
        val overlayBlocked = Prefs.overlayBlockedReason(this@MainActivity)
        LazyColumn(
            modifier = modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(Modifier.height(6.dp)) }
            if (!overlayOk || overlayBlocked.isNotBlank()) {
                item {
                    OverlayNoticeCard(
                        preset = preset,
                        overlayOk = overlayOk,
                        blockedReason = overlayBlocked,
                        connected = connected,
                        onOpenSettings = { openOverlaySettings() }
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("إدجو", color = preset.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(statusMsg, color = preset.textSecondary, fontSize = 12.sp)
                    }
                    Surface(
                        shape = CircleShape,
                        color = (if (connected) Color(0xFF1ED760) else Color(0xFFFF9500)).copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, if (connected) Color(0xFF1ED760) else Color(0xFFFF9500))
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(if (connected) Color(0xFF1ED760) else Color(0xFFFF9500), CircleShape))
                            Spacer(Modifier.width(6.dp))
                            Text(if (connected) "متصل" else "غير متصل", color = preset.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                ProGlassCard(preset = preset) {
                    Text("اتصال تروكولر صوتي مباشر", color = preset.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "اتكلم مع إدجو لايف بسرعة فائقة بصوت ${Prefs.activeVoice(this@MainActivity)} العربي عبر Groq",
                        color = preset.textSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onCallEdjo,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = preset.secondaryAccent),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Call, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("اتصل بـ إدجو الآن", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onTestOverlay,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, preset.cardBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("معاينة عائم تفاعلي", color = preset.textPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onTestMandatoryCall,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, preset.cardBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("معاينة منبه إجباري", color = preset.textPrimary, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { ApprovalNotifier.showTest(this@MainActivity) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_payment),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("تجربة إشعار دفع", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }

            item {
                val offlineAlarms = Prefs.loadOfflineAlarms(this@MainActivity)
                if (offlineAlarms.isNotEmpty()) {
                    ProGlassCard(preset = preset) {
                        Text("منبهات أوفلاين نشطة (${offlineAlarms.size})", color = preset.secondaryAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.height(4.dp))
                        offlineAlarms.take(3).forEach { a ->
                            Text("⏰ ${a.title} — ${a.body}", color = preset.textPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }

            item {
                Text("التذكيرات والأسئلة التفاعلية", color = preset.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            if (events.isEmpty()) {
                item {
                    ProGlassCard(preset = preset) {
                        Text(
                            "لا توجد تنبيهات بعد. قُل لإدجو مثلاً: \"صحيني أصلي الفجر إجباري\" أو \"فكرني بميعاد الدرس\".",
                            color = preset.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(events, key = { it.id }) { ev ->
                    ProGlassCard(preset = preset) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(ev.title, color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(ev.status, color = preset.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (ev.body.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(ev.body, color = preset.textSecondary, fontSize = 13.sp)
                        }
                        if (ev.status == "pending") {
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (ev.actions.isNotEmpty()) {
                                    ev.actions.forEachIndexed { idx, act ->
                                        Button(
                                            onClick = { onAck(ev.id, "action", act.id, act.label) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (idx == 0) preset.accent else preset.cardFill
                                            ),
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(act.label, color = Color.White, fontSize = 12.sp)
                                        }
                                    }
                                } else {
                                    OutlinedButton(onClick = { onAck(ev.id, "snoozed", null, null) }, shape = RoundedCornerShape(12.dp)) {
                                        Text("تأجيل ${ev.snoozeMinutes}د", color = preset.textPrimary, fontSize = 12.sp)
                                    }
                                    OutlinedButton(onClick = { onAck(ev.id, "dismissed", null, null) }, shape = RoundedCornerShape(12.dp)) {
                                        Text(if (ev.mandatory) "قمت ✅" else "إغلاق", color = preset.textPrimary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
    }

    @Composable
    private fun QuickCommandTab(preset: ProGlassPreset, modifier: Modifier) {
        var input by remember { mutableStateOf("") }
        var reply by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        Column(modifier = modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("أمر مباشر لـ إدجو", color = preset.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            ProGlassCard(preset = preset) {
                Text("نفذ مهام، جدولة، أو تغيير الصوت مباشرة بدون واتساب", color = preset.textSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("مثال: صحيني لصلاة الفجر الساعة 5:05 إجباري") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !busy && input.isNotBlank(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val u = ApiClient.activeUrl(this@MainActivity)
                            val res = ApiClient.sendTextCommand(
                                u,
                                Prefs.deviceToken(this@MainActivity),
                                input,
                                Prefs.activeVoice(this@MainActivity)
                            )
                            busy = false
                            if (res.ok) {
                                reply = res.replyText
                                res.audioBytes?.let { GentleAudio.playMp3Bytes(this@MainActivity, it) }
                            } else {
                                reply = res.error
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = preset.accent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                    else Text("إرسال وتنفيذ", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            if (reply.isNotBlank()) {
                ProGlassCard(preset = preset) {
                    Text("رد إدجو:", color = preset.accent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(reply, color = preset.textPrimary, fontSize = 14.sp)
                }
            }
        }
    }

    @Composable
    private fun VoicesAndThemesTab(
        preset: ProGlassPreset,
        modifier: Modifier,
        voiceVersion: Int,
        onThemeChanged: (String) -> Unit,
        onOpenPermissions: () -> Unit,
        onUnpair: () -> Unit
    ) {
        var alpha by remember { mutableFloatStateOf(Prefs.overlayAlpha(this@MainActivity)) }
        var gentle by remember { mutableStateOf(Prefs.gentleToneEnabled(this@MainActivity)) }
        // no built-in list: the screen shows what the chosen provider returns, or says it cannot
        var voices by remember { mutableStateOf<List<GroqVoiceOption>>(emptyList()) }
        var activeVoice by remember(voiceVersion) { mutableStateOf(Prefs.activeVoice(this@MainActivity)) }
        var testingVoiceId by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()

        var voicesStatus by remember { mutableStateOf(ApiClient.VoicesStatus.NOT_PAIRED) }
        var voicesNote by remember { mutableStateOf("") }
        var voicesProvider by remember { mutableStateOf("") }
        var voicesLoads by remember { mutableIntStateOf(0) }
        LaunchedEffect(voicesLoads) {
            val url = ApiClient.activeUrl(this@MainActivity)
            val token = Prefs.deviceToken(this@MainActivity)
            val r = ApiClient.fetchVoices(url, token)
            voicesStatus = r.status
            voicesNote = r.note
            voicesProvider = r.provider
            voices = r.voices
            if (r.activeVoice.isNotBlank()) {
                activeVoice = r.activeVoice
                Prefs.setActiveVoice(this@MainActivity, r.activeVoice)
            }
        }

        LazyColumn(
            modifier = modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(Modifier.height(6.dp))
                Text("الأصوات العربية والمظهر", color = preset.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }

            item {
                ProGlassCard(preset = preset) {
                    Text(
                        if (voicesProvider.isBlank()) "أصوات المزوّد" else "أصوات " + voicesProvider,
                        color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when (voicesStatus) {
                            ApiClient.VoicesStatus.OK -> "الأصوات دي جاية من المزوّد المختار في الإعدادات، مش قايمة ثابتة."
                            ApiClient.VoicesStatus.NOT_PAIRED -> "مفيش اقتران بالسيرفر، فمش عارف أعرض أصوات."
                            ApiClient.VoicesStatus.UNREACHABLE -> "مش قادر أوصل للسيرفر، فمش عارف أعرض أصوات."
                            ApiClient.VoicesStatus.EMPTY -> "المزوّد رد من غير أي صوت."
                        },
                        color = preset.textSecondary, fontSize = 12.sp
                    )
                    if (voicesStatus != ApiClient.VoicesStatus.OK) {
                        if (voicesNote.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(voicesNote, color = Color(0xFFFFB020), fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { voicesLoads++ }, shape = RoundedCornerShape(10.dp)) {
                            Text("حاول تاني", color = preset.accent, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    voices.forEach { v ->
                        val isSelected = activeVoice == v.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) preset.accent.copy(alpha = 0.24f) else Color.Transparent,
                            border = BorderStroke(1.dp, if (isSelected) preset.accent else preset.cardBorder.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                activeVoice = v.id
                                Prefs.setActiveVoice(this@MainActivity, v.id)
                                scope.launch {
                                    ApiClient.setVoice(ApiClient.activeUrl(this@MainActivity), Prefs.deviceToken(this@MainActivity), v.id)
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(v.nameAr, color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(if (v.gender == "male") "صوت رجالي • Groq Arabic" else "صوت نسائي • Groq Arabic", color = preset.textSecondary, fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    enabled = testingVoiceId != v.id,
                                    onClick = {
                                        testingVoiceId = v.id
                                        scope.launch {
                                            val bytes = ApiClient.synthesizeTts(
                                                ApiClient.activeUrl(this@MainActivity),
                                                Prefs.deviceToken(this@MainActivity),
                                                v.sampleText,
                                                v.id
                                            )
                                            testingVoiceId = ""
                                            if (bytes != null) GentleAudio.playMp3Bytes(this@MainActivity, bytes)
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = preset.textPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (testingVoiceId == v.id) "..." else "تجربة", color = preset.textPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            item {
                ProGlassCard(preset = preset) {
                    Text("ثيم التطبيق والمستطيل العائم", color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(8.dp))
                    PRO_GLASS_PRESETS.forEach { p ->
                        val selected = preset.id == p.id
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) p.accent.copy(alpha = 0.22f) else Color.Transparent,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onThemeChanged(p.id) }
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp).background(p.accent, CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Text(p.labelAr, color = preset.textPrimary, modifier = Modifier.weight(1f), fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                                if (selected) Text("مفعل ✓", color = preset.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("شفافية المستطيل العائم (${(alpha * 100).toInt()}%)", color = preset.textSecondary, fontSize = 13.sp)
                    Slider(
                        value = alpha,
                        onValueChange = { alpha = it; Prefs.setOverlayAlpha(this@MainActivity, it) },
                        valueRange = 0.55f..0.98f,
                        colors = SliderDefaults.colors(thumbColor = preset.accent, activeTrackColor = preset.accent)
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("نغمة تنبيه هادئة", color = preset.textPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = gentle,
                            onCheckedChange = { gentle = it; Prefs.setGentleToneEnabled(this@MainActivity, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = preset.accent)
                        )
                    }
                }
            }

            item { PaymentSecurityCard(preset) }
            item { AlarmSoundCard(preset) }
            item { StorageCard(preset) }

            item {
                ProGlassCard(preset = preset) {
                    Text("الصلاحيات والاتصال بالسيرفر", color = preset.textPrimary, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenPermissions, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("مراجعة وإدارة جميع أذونات التطبيق", color = preset.textPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("السيرفر السحابي: ${Prefs.serverUrl(this@MainActivity)}", color = preset.textSecondary, fontSize = 12.sp)
                    if (Prefs.localUrl(this@MainActivity).isNotBlank()) {
                        Text("الشبكة المحلية السريعة: ${Prefs.localUrl(this@MainActivity)}", color = preset.textSecondary, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onUnpair) {
                        Text("إلغاء الربط وإدخال توكن جديد", color = Color(0xFFFF453A))
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
    }

    @Composable
    private fun OverlayNoticeCard(
        preset: ProGlassPreset,
        overlayOk: Boolean,
        blockedReason: String,
        connected: Boolean,
        onOpenSettings: () -> Unit
    ) {
        ProGlassCard(preset = preset) {
            Text("البطاقة العائمة لطلبات الدفع", color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                if (!overlayOk)
                    "غير مفعّلة: أندرويد لا يسمح لـ إدجو بالظهور فوق التطبيقات الأخرى، فلن تظهر بطاقة تأكيد الدفع فوق الشاشة."
                else
                    blockedReason.ifBlank { "البطاقة العائمة لم تظهر في آخر طلب." },
                color = Color(0xFFFFB020),
                fontSize = 13.sp
            )
            if (!connected) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "كمان خدمة إدجو في الخلفية متوقفة — لن يظهر أي تنبيه حتى ترجع.",
                    color = Color(0xFFFF6B6B),
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("فتح إعدادات «العرض فوق التطبيقات»", color = preset.textPrimary)
            }
        }
    }

    @Composable
    private fun PaymentSecurityCard(preset: ProGlassPreset) {
        var hasPin by remember { mutableStateOf(Prefs.hasPin(this@MainActivity)) }
        var showDialog by remember { mutableStateOf(false) }
        var draft by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        var soundOn by remember { mutableStateOf(Prefs.paymentSoundEnabled(this@MainActivity)) }

        ProGlassCard(preset = preset) {
            Text("تأكيد الدفع والأمان", color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                "إشعارات الدفع تصلك بأزرار «تأكيد الدفع» و«تأكيد عدم الدفع» مع صوت، بدل الرسائل على واتساب.",
                color = preset.textSecondary,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (hasPin) "رمز التأكيد (PIN): مفعل" else "رمز التأكيد (PIN): غير مفعل",
                        color = preset.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (hasPin) "يُطلب قبل تأكيد أي دفع" else "اختياري — يقفل زر تأكيد الدفع",
                        color = preset.textSecondary,
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = { draft = ""; err = ""; showDialog = true }) {
                    Text(if (hasPin) "تغيير" else "تعيين", color = preset.accent, fontWeight = FontWeight.Bold)
                }
                if (hasPin) {
                    TextButton(onClick = {
                        Prefs.setPin(this@MainActivity, null)
                        hasPin = false
                    }) {
                        Text("إزالة", color = Color(0xFFFF453A), fontSize = 12.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("صوت إشعار الدفع", color = preset.textPrimary, modifier = Modifier.weight(1f), fontSize = 14.sp)
                Switch(
                    checked = soundOn,
                    onCheckedChange = {
                        soundOn = it
                        Prefs.setPaymentSoundEnabled(this@MainActivity, it)
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = preset.accent)
                )
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { ApprovalNotifier.showTest(this@MainActivity) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("تجربة إشعار دفع الآن", color = Color.White, fontWeight = FontWeight.Bold)
            }
            val lastAck = Prefs.lastAck(this@MainActivity)
            if (lastAck.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "آخر تأكيد: " + lastAck.split("|").lastOrNull().orEmpty(),
                    color = preset.textSecondary,
                    fontSize = 11.sp
                )
            }
        }

        if (showDialog) {
            PinSetupDialog(
                onDismiss = { showDialog = false },
                onSaved = {
                    hasPin = true
                    showDialog = false
                },
                title = if (hasPin) "تغيير رمز التأكيد" else "تعيين رمز التأكيد"
            )
        }
    }

    @Composable
    private fun AlarmSoundCard(preset: ProGlassPreset) {
        var current by remember { mutableStateOf(Prefs.alarmSoundUri(this@MainActivity)) }
        var showPicker by remember { mutableStateOf(false) }
        ProGlassCard(preset = preset) {
            Text("صوت المنبه", color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                "إدجو بيرن بالصوت اللي تختاره، وبأعلى درجة صوت المنبه في التليفون. تقدر تسمعه قبل ما تختاره.",
                color = preset.textSecondary,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("الصوت الحالي", color = preset.textSecondary, fontSize = 11.sp)
                    Text(
                        AlarmSounds.nameOf(this@MainActivity, current),
                        color = preset.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                TextButton(onClick = { showPicker = true }) {
                    Text("تغيير", color = preset.accent, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = { AlarmSounds.preview(this@MainActivity, current) }) {
                    Text("اسمع", color = preset.accent, fontSize = 12.sp)
                }
            }
        }
        if (showPicker) {
            val sounds = remember { AlarmSounds.list(this@MainActivity) }
            AlertDialog(
                onDismissRequest = { AlarmSounds.stopPreview(); showPicker = false },
                title = { Text("اختار صوت المنبه") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        sounds.forEach { snd ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    snd.name,
                                    color = if (snd.uri == current) preset.accent else preset.textPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { AlarmSounds.preview(this@MainActivity, snd.uri) }) {
                                    Text("اسمع", color = preset.accent, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    Prefs.setAlarmSoundUri(this@MainActivity, snd.uri)
                                    current = snd.uri
                                    AlarmSounds.stopPreview()
                                    showPicker = false
                                }) {
                                    Text(if (snd.uri == current) "مختار ✓" else "اختار", color = preset.textPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { AlarmSounds.stopPreview(); showPicker = false }) { Text("تم") }
                }
            )
        }
    }

    @Composable
    private fun StorageCard(preset: ProGlassPreset) {
        val ctx = this@MainActivity
        var report by remember { mutableStateOf<StorageReport?>(null) }
        var open by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { report = withContext(kotlinx.coroutines.Dispatchers.IO) { StorageAdvisor.report(ctx) } }
        ProGlassCard(preset = preset) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("مساحة التليفون", color = preset.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    val r0 = report
                    Text(
                        if (r0 == null) "بيقرا المساحة…"
                        else "فاضي ${StorageAdvisor.humanSize(r0.freeBytes)} من ${StorageAdvisor.humanSize(r0.totalBytes)}",
                        color = preset.textSecondary,
                        fontSize = 12.sp
                    )
                }
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "إخفاء" else "شوف التفاصيل", color = preset.accent, fontSize = 12.sp)
                }
            }
            val r = report
            if (open && r != null) {
                Spacer(Modifier.height(8.dp))
                Text(r.note, color = preset.textSecondary, fontSize = 11.sp)
                if (!r.usageAccess) {
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { StorageAdvisor.openUsageAccessSettings(ctx) },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("افتح إذن الوصول للاستخدام", color = Color.White, fontSize = 12.sp) }
                }
                if (r.bigApps.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("أكبر التطبيقات", color = preset.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    r.bigApps.forEach { app ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(app.label, color = preset.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text(StorageAdvisor.humanSize(app.sizeBytes), color = preset.textSecondary, fontSize = 11.sp)
                            TextButton(onClick = { StorageAdvisor.openAppSettings(ctx, app.packageName) }) {
                                Text("افتح", color = preset.accent, fontSize = 11.sp)
                            }
                        }
                    }
                }
                if (r.unusedApps.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("مش مستخدمة من فترة", color = preset.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    r.unusedApps.forEach { app ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, color = preset.textPrimary, fontSize = 12.sp)
                                Text(
                                    if (app.lastUsedDays < 0) "مفتوحش من زمان" else "آخر استخدام من ${app.lastUsedDays} يوم",
                                    color = preset.textSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            TextButton(onClick = { StorageAdvisor.openAppSettings(ctx, app.packageName) }) {
                                Text("افتح", color = preset.accent, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DownloadsTab(preset: ProGlassPreset, modifier: Modifier) {
        val ctx = this@MainActivity
        var records by remember { mutableStateOf(DownloadStore.all(ctx)) }
        var tick by remember { mutableIntStateOf(0) }

        LaunchedEffect(tick) {
            repeat(20) {
                records = DownloadStore.all(ctx)
                kotlinx.coroutines.delay(1500)
            }
        }

        Column(modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "التحميلات",
                    color = preset.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { tick++ }) {
                    Text("تحديث", color = preset.accent, fontSize = 12.sp)
                }
            }
            if (records.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        "مفيش تحميلات لسه. قول لإدجو «نزّل لي …» وهتلاقي كل حاجة هنا بحالتها.",
                        color = preset.textSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(records) { r -> DownloadRow(preset, r) }
                }
            }
        }
    }

    @Composable
    private fun DownloadRow(preset: ProGlassPreset, r: DownloadRecord) {
        val statusText = when (r.status) {
            "done" -> "خلص ✓"
            "running" -> "جاري"
            "failed" -> "فشل"
            "on_computer" -> "بيتنزّل على الكمبيوتر"
            "queued" -> "في الانتظار"
            else -> r.status
        }
        val statusColor = when (r.status) {
            "done" -> Color(0xFF3DDC84)
            "failed" -> Color(0xFFFF6B6B)
            "on_computer" -> Color(0xFFFFB020)
            else -> preset.accent
        }
        ProGlassCard(preset = preset, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.fileName.ifBlank { r.url }, color = preset.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        statusText + " · " + (if (r.target == DownloadTarget.COMPUTER) "على الكمبيوتر" else "على التليفون"),
                        color = statusColor,
                        fontSize = 11.sp
                    )
                }
                if (r.status == "done") {
                    TextButton(onClick = { DownloadReceiver.openFile(this@MainActivity, r) }) {
                        Text("افتح", color = preset.accent, fontSize = 12.sp)
                    }
                }
            }
            if (r.totalBytes > 0 && r.status != "done") {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { r.progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = preset.accent
                )
                Text(
                    StorageAdvisor.humanSize(r.bytes) + " من " + StorageAdvisor.humanSize(r.totalBytes) + " · " + r.progress + "%",
                    color = preset.textSecondary,
                    fontSize = 10.sp
                )
            }
            if (r.status == "on_computer") {
                Text(
                    "التنزيل ده بينفّذه إدجو على الكمبيوتر، مش التطبيق — التطبيق بيعرض حالته بس.",
                    color = preset.textSecondary,
                    fontSize = 10.sp
                )
            }
            if (r.lastError.isNotBlank()) {
                Text("آخر خطأ: " + r.lastError + " · محاولات " + r.attempts, color = Color(0xFFFFB020), fontSize = 10.sp)
            }
        }
    }

    @Composable
    private fun ChatTab(preset: ProGlassPreset, modifier: Modifier) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        var messages by remember { mutableStateOf(ChatStore.cached(ctx)) }
        var draft by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        // the turn clock the face reads: when the message left, when the answer landed, and a
        // ticker so the "done" moment can end on its own without anything else changing
        var sentAt by remember { mutableStateOf(0L) }
        var repliedAt by remember { mutableStateOf(0L) }
        var replyChars by remember { mutableStateOf(0) }
        var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                nowMs = System.currentTimeMillis()
                kotlinx.coroutines.delay(250)
            }
        }

        suspend fun refresh() {
            val r = ChatStore.sync(ctx)
            messages = ChatStore.cached(ctx)
            note = r.message
        }

        LaunchedEffect(Unit) {
            busy = true
            refresh()
            busy = false
        }

        // The face follows the real state of the conversation, never a timer.
        // The robot follows the real state of the conversation, never a timer.
        val lastReply = messages.lastOrNull()?.takeIf { it.role == "edjo" }?.text.orEmpty()
        val device = rememberDeviceState()
        var showLicence by remember { mutableStateOf(false) }
        // the task line: one line above the conversation, refreshed once a second from the mirror
        var taskLine by remember { mutableStateOf<String?>(null) }
        var activeTasks by remember { mutableStateOf<List<EdjoTask>>(emptyList()) }
        var showTasks by remember { mutableStateOf(false) }
        val licenceCtx = LocalContext.current
        LaunchedEffect(Unit) {
            EdjoTasks.load(licenceCtx)
            while (true) {
                EdjoTasks.syncFromDownloads(licenceCtx)
                taskLine = EdjoTasks.headline()
                activeTasks = EdjoTasks.active()
                kotlinx.coroutines.delay(1_000)
            }
        }
        val licenceText = remember(licenceCtx) {
            runCatching {
                licenceCtx.assets.open("face/NOTICE.txt").bufferedReader().use { it.readText() }
            }.getOrDefault("agent-face — MIT License — https://github.com/oyekamal/agent-face")
        }
        val phase = EdjoFaceFlow.phaseAt(
            now = nowMs,
            sentAt = sentAt,
            repliedAt = repliedAt,
            speakMs = EdjoFaceFlow.speakMs(replyChars),
            audioPlaying = false
        )
        val mood = when {
            phase == EdjoFaceFlow.Phase.THINKING || busy -> EdjoMood.thinking
            phase == EdjoFaceFlow.Phase.SPEAKING -> EdjoMood.speaking
            phase == EdjoFaceFlow.Phase.DONE -> EdjoMood.done
            draft.isNotBlank() -> EdjoMood.greeting
            lastReply.isNotBlank() -> moodFromReply(lastReply)
            // nothing to say, so the face shows the phone itself instead of an error message
            device.charging -> EdjoMood.charging
            device.batteryPercent in 0..14 -> EdjoMood.low_battery
            !device.online -> EdjoMood.offline
            else -> EdjoMood.idle
        }
        val moodLine = when (mood) {
            EdjoMood.thinking -> "إدجو بيفكر…"
            EdjoMood.greeting -> "إدجو بيسمعك…"
            EdjoMood.listen -> "إدجو بيسمعك…"
            EdjoMood.speaking -> "إدجو بيتكلم…"
            EdjoMood.happy -> "إدجو مبسوط"
            EdjoMood.love -> "إدجو بيحبك"
            EdjoMood.sad -> "إدجو متأثر"
            EdjoMood.angry -> "إدجو مش مبسوط"
            EdjoMood.done -> "تم بنجاح"
            EdjoMood.error -> "حصلت مشكلة"
            EdjoMood.loading -> "بيحمّل…"
            EdjoMood.browsing -> "بيدوّر…"
            EdjoMood.reading -> "بيقرا ملف…"
            EdjoMood.charging -> "إدجو بيشحن"
            EdjoMood.low_battery -> "البطارية بتخلص"
            EdjoMood.offline -> "إدجو مش متصل"
            EdjoMood.sleep -> "إدجو نايم"
            EdjoMood.approval_wait -> "مستني تأكيد الدفع"
            EdjoMood.idle -> "إدجو معاك"
            else -> "إدجو معاك"
        }

        Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            // a light header: the name and its state, nothing else
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        Prefs.agentName(this@MainActivity),
                        color = preset.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(moodLine, color = preset.textSecondary, fontSize = 11.sp)
                }
                TextButton(onClick = {
                    scope.launch { busy = true; refresh(); busy = false }
                }) { Text(if (busy) "بيزامن…" else "تحديث", color = preset.textSecondary, fontSize = 12.sp) }
            }
            // one quiet line while Edjo is working on something: never blocks the conversation,
            // and it slides in and out instead of popping
            val line = taskLine
            AnimatedVisibility(
                visible = line != null,
                enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { -it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 }
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(preset.cardFill, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).background(preset.accent, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text("بشتغل على: ${line.orEmpty()}", color = preset.textPrimary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showTasks = true }) {
                        Text("تفاصيل", color = preset.accent, fontSize = 11.sp)
                    }
                }
            }
            if (showTasks) {
                AlertDialog(
                    onDismissRequest = { showTasks = false },
                    title = { Text("الشغل اللي شغال", color = Color.White) },
                    text = {
                        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                            activeTasks.forEach { t ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        t.label.ifBlank { t.title },
                                        color = Color(0xFFD6D6E0),
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (t.cancellable) {
                                        TextButton(onClick = {
                                            EdjoTasks.cancel(licenceCtx, t.id)
                                            activeTasks = EdjoTasks.active()
                                            taskLine = EdjoTasks.headline()
                                        }) { Text("إلغاء", color = Color(0xFFFF8A80), fontSize = 11.sp) }
                                    }
                                }
                            }
                            if (activeTasks.isEmpty()) {
                                Text("مفيش حاجة شغالة دلوقتي", color = Color(0xFFA0A0B0), fontSize = 12.sp)
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showTasks = false }) { Text("تمام") } }
                )
            }
            // the screen is the device, as in EMO: the face runs edge to edge, so the eyes keep
            // the measured share of the whole screen width instead of a card's share of a square
            Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                EdjoFaceScreen(
                    mood = mood,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    bleed = true,
                    level = 0f
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("فكرني بكرة", "نزّل لي ملف", "اتصل بي").forEach { chip ->
                    AssistChip(
                        onClick = { draft = chip },
                        label = { Text(chip, fontSize = 11.sp, color = preset.textPrimary) }
                    )
                }
            }
            if (note.isNotBlank()) {
                Text(note, color = Color(0xFFFFB020), fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            // the face pack is MIT: its notice has to be reachable inside the app
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showLicence = true }) {
                    Text("تراخيص", color = preset.textSecondary, fontSize = 11.sp)
                }
            }
            if (showLicence) {
                AlertDialog(
                    onDismissRequest = { showLicence = false },
                    title = { Text("تراخيص الأصول", color = Color.White) },
                    text = {
                        Text(
                            licenceText,
                            color = Color(0xFFD6D6E0),
                            fontSize = 11.sp,
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showLicence = false }) { Text("تمام") }
                    }
                )
            }
            if (messages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        "لسه مفيش رسائل. اكتب لإدجو من هنا، وأي رسالة بتبعتها على واتساب هتلاقيها هنا كمان.",
                        color = preset.textSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(messages.size) {
                    if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    items(messages) { m -> ChatBubble(preset, m) }
                    if (busy) {
                        item {
                            Text("إدجو بيكتب…", color = preset.accent, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                        }
                    }
                }
            }
            // one wide rounded field with the send control inside it, the way the chat apps do it
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
                    .background(Color(0xFF1A1A1F), RoundedCornerShape(26.dp))
                    .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 12.dp),
                    textStyle = TextStyle(color = preset.textPrimary, fontSize = 15.sp),
                    maxLines = 5,
                    decorationBox = { inner ->
                        if (draft.isBlank()) {
                            Text("اسأل إدجو أي حاجة…", color = preset.textSecondary, fontSize = 15.sp)
                        }
                        inner()
                    }
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(
                            if (draft.isBlank()) Color(0xFF2A2A31) else preset.accent,
                            CircleShape
                        )
                        .clickable(enabled = draft.isNotBlank()) {
                            val t = draft
                            draft = ""
                            scope.launch {
                                busy = true
                                sentAt = System.currentTimeMillis()
                                repliedAt = 0L
                                val r = ChatStore.send(ctx, t)
                                messages = ChatStore.cached(ctx)
                                if (!r.ok && r.message.isNotBlank()) note = r.message
                                val answer = ChatStore.cached(ctx).lastOrNull { it.role == "edjo" }
                                replyChars = answer?.text?.length ?: 0
                                repliedAt = System.currentTimeMillis()
                                busy = false
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Send,
                        null,
                        tint = if (draft.isBlank()) preset.textSecondary else Color(0xFF06232A),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    @Composable
    private fun ChatBubble(preset: ProGlassPreset, m: ChatMessage) {
        val mine = m.role == "user"
        // like the conversation Mido pointed at: Edjo's answer is plain text on the background,
        // the user's line is one quiet bubble. No card, no border, wide spacing.
        if (mine) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 300.dp)) {
                    Box(
                        Modifier
                            .background(Color(0xFF232329), RoundedCornerShape(20.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(m.text, color = preset.textPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                    }
                    if (m.pending) {
                        Text("بيتبعت…", color = preset.textSecondary, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Text(
                    m.text,
                    color = preset.textPrimary,
                    fontSize = 15.5.sp,
                    lineHeight = 24.sp,
                    modifier = Modifier.fillMaxWidth(0.94f)
                )
                if (m.attachments.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    m.attachments.forEach { a ->
                        AttachmentCard(preset, a)
                        Spacer(Modifier.height(6.dp))
                    }
                }
                if (m.channel == "whatsapp") {
                    Text("من واتساب", color = preset.textSecondary, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }

    @Composable
    private fun AttachmentCard(preset: ProGlassPreset, a: ChatAttachment) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        var state by remember(a.id) { mutableStateOf(ChatAttachmentStore.state(ctx, a)) }
        var askBig by remember(a.id) { mutableStateOf(false) }

        fun start() {
            scope.launch {
                withContext(Dispatchers.IO) { ChatAttachmentStore.download(ctx, a) }
                state = ChatAttachmentStore.state(ctx, a)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101016), RoundedCornerShape(12.dp))
                .border(1.dp, preset.cardBorder, RoundedCornerShape(12.dp))
                .clickable {
                    when (state.state) {
                        AttachmentState.READY -> {
                            val intent = ChatAttachmentStore.openIntent(ctx, a, state)
                            if (intent != null) runCatching { ctx.startActivity(intent) }
                        }
                        AttachmentState.DOWNLOADING -> Unit
                        else -> if (a.isBig()) askBig = true else start()
                    }
                }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val icon = when {
                a.mime.startsWith("image/") -> Icons.Rounded.Image
                a.mime.contains("pdf") -> Icons.Rounded.PictureAsPdf
                a.mime.contains("zip") || a.mime.contains("compressed") -> Icons.Rounded.FolderZip
                a.mime.startsWith("audio/") -> Icons.Rounded.VolumeUp
                else -> Icons.Rounded.InsertDriveFile
            }
            Icon(icon, null, tint = preset.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(a.name, color = preset.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                Text(
                    when (state.state) {
                        AttachmentState.READY -> a.sizeText() + " · اتفتح بالضغط"
                        AttachmentState.DOWNLOADING -> "بينزل…"
                        AttachmentState.FAILED -> "فشل التنزيل" + (if (state.error.isNotBlank()) " · " + state.error else "")
                        AttachmentState.REMOTE -> a.sizeText() + " · اضغط للتنزيل"
                    },
                    color = if (state.state == AttachmentState.FAILED) Color(0xFFFF8A80) else preset.textSecondary,
                    fontSize = 10.sp
                )
            }
            if (state.state == AttachmentState.READY) {
                Icon(Icons.Rounded.CheckCircle, null, tint = preset.accent, modifier = Modifier.size(16.dp))
            }
        }

        if (askBig) {
            AlertDialog(
                onDismissRequest = { askBig = false },
                title = { Text("الملف كبير", color = Color.White) },
                text = {
                    Text(
                        a.name + " — " + a.sizeText() + "\n" + a.mime +
                            "\n\nمحتاج أنزّله الأول عشان يفتح. تحب أنزّله دلوقتي؟",
                        color = Color(0xFFD6D6E0), fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { askBig = false; start() }) { Text("نزّله", color = preset.accent) }
                },
                dismissButton = { TextButton(onClick = { askBig = false }) { Text("لأ") } }
            )
        }
    }

    @Composable
    private fun PinSetupDialog(
        onDismiss: () -> Unit,
        onSaved: () -> Unit,
        title: String,
        intro: String = "من 4 إلى 8 أرقام. يُطلب منك قبل تأكيد الدفع."
    ) {
        var draft by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = {
                Column {
                    Text(intro, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { v ->
                            draft = v.filter { it.isDigit() }.take(8)
                            err = ""
                        },
                        label = { Text("الرمز") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (err.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(err, color = Color(0xFFFF453A), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!PinHash.isValidFormat(draft)) {
                        err = "الرمز لازم يكون من 4 إلى 8 أرقام"
                    } else {
                        Prefs.setPin(this@MainActivity, draft)
                        onSaved()
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("لاحقاً") } }
        )
    }
}

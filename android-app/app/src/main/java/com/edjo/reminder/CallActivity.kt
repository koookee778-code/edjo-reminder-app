package com.edjo.reminder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class CallActivity : ComponentActivity() {
    private var recorder: MediaRecorder? = null
    private var audioFile: File? = null

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        val eventId = intent.getStringExtra("event_id") ?: ""
        val isIncoming = intent.getBooleanExtra("incoming", false)
        val isMandatory = intent.getBooleanExtra("mandatory", false)
        val snoozeMins = intent.getIntExtra("snooze_minutes", 5)
        val reason = intent.getStringExtra("reason") ?: "مكالمة صوتية مع Edjo"
        val openingLine = intent.getStringExtra("opening_line") ?: "أهلاً يا ميدو، أنا معاك أهو، أؤمرني!"

        if (isIncoming) {
            GentleAudio.startRinging(this)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        }

        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val preset = remember { presetById(Prefs.themeId(this@CallActivity)) }
                val scope = rememberCoroutineScope()

                var callPhase by remember { mutableStateOf(if (isIncoming) "ringing" else "checking") }
                var callSeconds by remember { mutableIntStateOf(0) }
                var isRecording by remember { mutableStateOf(false) }
                var isProcessing by remember { mutableStateOf(false) }
                var speakerOn by remember { mutableStateOf(true) }
                var micMuted by remember { mutableStateOf(false) }
                var statusLabel by remember {
                    mutableStateOf(
                        if (isIncoming) {
                            if (isMandatory) "منبه إجباري • رنين مستمر" else "مكالمة واردة عبر تذكير Edjo"
                        } else {
                            "جاري الاتصال بسيرفر Edjo..."
                        }
                    )
                }
                var lastTranscript by remember { mutableStateOf("") }
                var lastReply by remember { mutableStateOf(if (isIncoming) openingLine else "") }

                fun applySpeaker(on: Boolean) {
                    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.mode = AudioManager.MODE_IN_COMMUNICATION
                    am?.isSpeakerphoneOn = on
                }

                LaunchedEffect(speakerOn) {
                    applySpeaker(speakerOn)
                }

                LaunchedEffect(Unit) {
                    if (!isIncoming) {
                        val url = Prefs.serverUrl(this@CallActivity)
                        val token = Prefs.deviceToken(this@CallActivity)
                        if (url.isBlank() || token.isBlank()) {
                            callPhase = "offline"
                            statusLabel = "التطبيق غير مربوط بسيرفر!"
                            GentleAudio.playOfflineTone()
                        } else {
                            val alive = ApiClient.checkHealth(url)
                            if (alive) {
                                callPhase = "connected"
                                statusLabel = "متصل بـ Edjo — اضغط للتحدث"
                            } else {
                                callPhase = "offline"
                                statusLabel = "السيرفر مغلق أو غير متاح حالياً"
                                lastReply = "جهاز الكمبيوتر أو سيرفر Edjo مغلق دلوقتي. لو كنت مسجل منبه أوفلاين هيشتغل لوحده في ميعاده."
                                GentleAudio.playOfflineTone()
                            }
                        }
                    }
                }

                LaunchedEffect(callPhase) {
                    if (callPhase == "connected") {
                        while (true) {
                            delay(1000)
                            callSeconds++
                        }
                    }
                }

                LaunchedEffect(callPhase) {
                    if (callPhase == "connected" && isIncoming && openingLine.isNotBlank()) {
                        val url = Prefs.serverUrl(this@CallActivity)
                        val token = Prefs.deviceToken(this@CallActivity)
                        if (url.isNotBlank() && token.isNotBlank()) {
                            statusLabel = "Edjo بيتكلم..."
                            val bytes = ApiClient.synthesizeTts(url, token, openingLine, Prefs.activeVoice(this@CallActivity))
                            if (bytes != null) {
                                GentleAudio.playMp3Bytes(this@CallActivity, bytes, speakerphone = speakerOn) {
                                    statusLabel = "اضغط المايك واتكلم..."
                                }
                            } else {
                                statusLabel = "اضغط المايك واتكلم..."
                            }
                        }
                    }
                }

                val pulse = rememberInfiniteTransition(label = "orb")
                val scale by pulse.animateFloat(
                    initialValue = 0.94f,
                    targetValue = 1.09f,
                    animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
                    label = "scale"
                )

                ProGlassBackdrop(preset) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 22.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Top Truecaller Caller ID Card
                        ProGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50.dp),
                                    color = (if (isMandatory) Color(0xFFFF3B30) else preset.accent).copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, if (isMandatory) Color(0xFFFF3B30) else preset.accent)
                                ) {
                                    Text(
                                        text = if (isMandatory) "منبه ومكالمة إجبارية" else "تذكير Edjo الذكي",
                                        color = preset.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = if (callPhase == "connected") String.format("%02d:%02d", callSeconds / 60, callSeconds % 60) else "متصل آمن",
                                    color = preset.secondaryAccent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = Prefs.agentName(this@CallActivity),
                                color = preset.textPrimary,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(text = reason, color = preset.textSecondary, fontSize = 15.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = statusLabel,
                                color = if (callPhase == "offline") Color(0xFFFF453A) else preset.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Center Caller Avatar Orb & Live Transcript
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(144.dp)
                                    .scale(if (isRecording || callPhase == "ringing") scale else 1f)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                (if (isRecording) Color(0xFFFF3B30) else if (isMandatory) Color(0xFFFF9500) else preset.accent).copy(alpha = 0.45f),
                                                Color.Transparent
                                            )
                                        ),
                                        shape = CircleShape
                                    )
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = preset.cardFill,
                                    border = BorderStroke(2.dp, preset.accent),
                                    modifier = Modifier.size(96.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isRecording) Icons.Rounded.GraphicEq else if (isMandatory) Icons.Rounded.Alarm else Icons.Rounded.PhoneInTalk,
                                            contentDescription = null,
                                            tint = if (isRecording) Color(0xFFFF3B30) else preset.textPrimary,
                                            modifier = Modifier.size(42.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(18.dp))

                            if (lastTranscript.isNotBlank() || lastReply.isNotBlank()) {
                                ProGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                                    if (lastTranscript.isNotBlank()) {
                                        Text("أنت: $lastTranscript", color = preset.textSecondary, fontSize = 13.sp)
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    if (lastReply.isNotBlank()) {
                                        Text(
                                            text = "Edjo: $lastReply",
                                            color = preset.textPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom Truecaller Action Pad
                        if (callPhase == "ringing") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                if (isMandatory) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                GentleAudio.stopRinging()
                                                if (eventId.isNotBlank()) {
                                                    Prefs.removeOfflineAlarm(this@CallActivity, eventId)
                                                    val url = Prefs.serverUrl(this@CallActivity)
                                                    val token = Prefs.deviceToken(this@CallActivity)
                                                    if (url.isNotBlank() && token.isNotBlank()) {
                                                        scope.launch { ApiClient.ack(url, token, eventId, "dismissed") }
                                                    }
                                                }
                                                finish()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) {
                                            Text("قمت / خلص ✅", color = Color.White, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                GentleAudio.stopRinging()
                                                AlarmScheduler.snoozeNow(
                                                    this@CallActivity,
                                                    eventId.ifBlank { "snooze_${System.currentTimeMillis()}" },
                                                    "تذكير مؤجل",
                                                    reason,
                                                    snoozeMins,
                                                    true
                                                )
                                                val url = Prefs.serverUrl(this@CallActivity)
                                                val token = Prefs.deviceToken(this@CallActivity)
                                                if (eventId.isNotBlank() && url.isNotBlank() && token.isNotBlank()) {
                                                    scope.launch { ApiClient.ack(url, token, eventId, "snoozed", snoozeMins) }
                                                }
                                                finish()
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) {
                                            Text("تأجيل ${snoozeMins} دقائق", color = preset.textPrimary)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                GentleAudio.stopRinging()
                                                if (isMandatory) {
                                                    // Mandatory call snoozes 1 minute if declined so it doesn't let you sleep!
                                                    AlarmScheduler.snoozeNow(
                                                        this@CallActivity,
                                                        eventId.ifBlank { "mand_${System.currentTimeMillis()}" },
                                                        "منبه إجباري",
                                                        reason,
                                                        1,
                                                        true
                                                    )
                                                } else if (eventId.isNotBlank()) {
                                                    val url = Prefs.serverUrl(this@CallActivity)
                                                    val token = Prefs.deviceToken(this@CallActivity)
                                                    if (url.isNotBlank() && token.isNotBlank()) {
                                                        scope.launch { ApiClient.ack(url, token, eventId, "declined") }
                                                    }
                                                }
                                                finish()
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                            modifier = Modifier.size(72.dp)
                                        ) {
                                            Icon(Icons.Rounded.CallEnd, null, tint = Color.White, modifier = Modifier.size(32.dp))
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(if (isMandatory) "غفوة 1د" else "رفض", color = preset.textPrimary, fontSize = 14.sp)
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                GentleAudio.stopRinging()
                                                callPhase = "connected"
                                                scope.launch {
                                                    val url = Prefs.serverUrl(this@CallActivity)
                                                    val token = Prefs.deviceToken(this@CallActivity)
                                                    if (eventId.isNotBlank() && url.isNotBlank() && token.isNotBlank()) {
                                                        ApiClient.ack(url, token, eventId, "answered")
                                                    }
                                                }
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF1ED760)),
                                            modifier = Modifier.size(72.dp)
                                        ) {
                                            Icon(Icons.Rounded.Call, null, tint = Color.White, modifier = Modifier.size(32.dp))
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text("رد وتحدث", color = preset.textPrimary, fontSize = 14.sp)
                                    }
                                }
                            }
                        } else if (callPhase == "offline" || callPhase == "checking") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                FilledIconButton(
                                    onClick = { finish() },
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                    modifier = Modifier.size(70.dp)
                                ) {
                                    Icon(Icons.Rounded.CallEnd, null, tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (callPhase == "offline") "السيرفر مغلق / غير متاح — إغلاق" else "إلغاء",
                                    color = preset.textPrimary,
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            // Truecaller Active Call Controls: Speakerphone + Mic + Mute + End
                            ProGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Speakerphone Toggle (تكبير الصوت)
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                speakerOn = !speakerOn
                                                applySpeaker(speakerOn)
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (speakerOn) preset.accent else preset.cardFill
                                            ),
                                            modifier = Modifier.size(56.dp)
                                        ) {
                                            Icon(
                                                if (speakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                                null,
                                                tint = Color.White
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            if (speakerOn) "السبيكر يعمل" else "تكبير الصوت",
                                            color = preset.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }

                                    // Center Talk Button
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            enabled = !isProcessing && !micMuted,
                                            onClick = {
                                                if (!isRecording) {
                                                    if (ContextCompat.checkSelfPermission(this@CallActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                                        requestMic.launch(Manifest.permission.RECORD_AUDIO)
                                                        return@FilledIconButton
                                                    }
                                                    GentleAudio.stopMp3()
                                                    if (startRecording()) {
                                                        isRecording = true
                                                        statusLabel = "بيسمعك الآن عبر Groq..."
                                                    }
                                                } else {
                                                    val f = stopRecording()
                                                    isRecording = false
                                                    if (f != null && f.exists()) {
                                                        isProcessing = true
                                                        statusLabel = "جاري الرد السريع..."
                                                        scope.launch {
                                                            val url = Prefs.serverUrl(this@CallActivity)
                                                            val token = Prefs.deviceToken(this@CallActivity)
                                                            val res = ApiClient.sendVoiceFile(url, token, f, Prefs.activeVoice(this@CallActivity))
                                                            f.delete()
                                                            isProcessing = false
                                                            if (res.ok) {
                                                                lastTranscript = res.transcript
                                                                lastReply = res.replyText
                                                                statusLabel = if (res.endCall) "جاري إنهاء المكالمة..." else "Edjo بيرد عليك..."
                                                                if (res.audioBytes != null) {
                                                                    GentleAudio.playMp3Bytes(this@CallActivity, res.audioBytes, speakerphone = speakerOn) {
                                                                        if (res.endCall) finish()
                                                                        else statusLabel = "اضغط المايك واتكلم..."
                                                                    }
                                                                } else {
                                                                    if (res.endCall) finish()
                                                                    else statusLabel = "اضغط المايك واتكلم..."
                                                                }
                                                            } else {
                                                                statusLabel = res.error
                                                                if (res.error.contains("مغلق")) {
                                                                    callPhase = "offline"
                                                                    GentleAudio.playOfflineTone()
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (isRecording) Color(0xFFFF3B30) else preset.secondaryAccent
                                            ),
                                            modifier = Modifier.size(74.dp)
                                        ) {
                                            if (isProcessing) {
                                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                            } else {
                                                Icon(
                                                    imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(34.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            if (isRecording) "إرسال الصوت" else "اضغط وتكلم",
                                            color = preset.textPrimary,
                                            fontSize = 12.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }

                                    // Mute Button
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                micMuted = !micMuted
                                                if (micMuted && isRecording) {
                                                    stopRecording()?.delete()
                                                    isRecording = false
                                                    statusLabel = "المايك مكتوم"
                                                }
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (micMuted) Color(0xFFFF9500) else preset.cardFill
                                            ),
                                            modifier = Modifier.size(56.dp)
                                        ) {
                                            Icon(if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.MicNone, null, tint = Color.White)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(if (micMuted) "مكتوم" else "كتم", color = preset.textSecondary, fontSize = 11.sp)
                                    }

                                    // End Call
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                stopRecording()?.delete()
                                                GentleAudio.stopRinging()
                                                GentleAudio.stopMp3()
                                                finish()
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                            modifier = Modifier.size(56.dp)
                                        ) {
                                            Icon(Icons.Rounded.CallEnd, null, tint = Color.White)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text("إغلاق", color = preset.textSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startRecording(): Boolean = try {
        val f = File.createTempFile("edjo_mic_", ".m4a", cacheDir)
        audioFile = f
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        rec.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16000)
            setAudioEncodingBitRate(64000)
            setOutputFile(f.absolutePath)
            prepare()
            start()
        }
        recorder = rec
        true
    } catch (_: Exception) {
        false
    }

    private fun stopRecording(): File? {
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        return audioFile
    }

    override fun onDestroy() {
        stopRecording()
        GentleAudio.stopRinging()
        GentleAudio.stopMp3()
        super.onDestroy()
    }
}

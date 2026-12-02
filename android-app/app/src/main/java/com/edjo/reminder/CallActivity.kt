package com.edjo.reminder

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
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
        val reason = intent.getStringExtra("reason") ?: "مكالمة صوتية مباشرة مع Edjo"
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
                var statusLabel by remember {
                    mutableStateOf(
                        if (isIncoming) "مكالمة واردة..." else "جاري الاتصال بسيرفر Edjo..."
                    )
                }
                var lastTranscript by remember { mutableStateOf("") }
                var lastReply by remember { mutableStateOf(if (!isIncoming) "" else openingLine) }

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
                                statusLabel = "متصل بـ Edjo — اضغط المايك للتحدث"
                            } else {
                                callPhase = "offline"
                                statusLabel = "السيرفر مغلق أو غير متاح حالياً"
                                lastReply = "جهاز الكمبيوتر أو سيرفر Edjo مغلق دلوقتي. شغّل Edjo وحاول ترن تاني."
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
                            val bytes = ApiClient.synthesizeTts(url, token, openingLine, Prefs.voiceGender(this@CallActivity))
                            if (bytes != null) {
                                GentleAudio.playMp3Bytes(this@CallActivity, bytes, speakerphone = true) {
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
                    targetValue = 1.08f,
                    animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
                    label = "scale"
                )

                AppleGlassBackdrop(preset) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Top Caller Header (Truecaller / Apple CallKit Glass Card)
                        AppleGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = Prefs.agentName(this@CallActivity),
                                color = preset.textPrimary,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = reason,
                                color = preset.textSecondary,
                                fontSize = 15.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            val timerText = if (callPhase == "connected") {
                                String.format("%02d:%02d  •  %s", callSeconds / 60, callSeconds % 60, statusLabel)
                            } else statusLabel
                            Text(
                                text = timerText,
                                color = preset.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Center Pulsing Liquid Glass Orb + Live Dialogue Bubble
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(148.dp)
                                    .scale(if (isRecording || callPhase == "ringing") scale else 1f)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                (if (isRecording) Color(0xFFFF453A) else preset.accent).copy(alpha = 0.45f),
                                                Color.Transparent
                                            )
                                        ),
                                        shape = CircleShape
                                    )
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = preset.cardFill,
                                    border = BorderStroke(1.5.dp, preset.cardBorder),
                                    modifier = Modifier.size(96.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isRecording) Icons.Rounded.GraphicEq else Icons.Rounded.Call,
                                            contentDescription = null,
                                            tint = if (isRecording) Color(0xFFFF453A) else preset.textPrimary,
                                            modifier = Modifier.size(42.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(20.dp))

                            if (lastTranscript.isNotBlank() || lastReply.isNotBlank()) {
                                AppleGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                                    if (lastTranscript.isNotBlank()) {
                                        Text(
                                            text = "أنت: $lastTranscript",
                                            color = preset.textSecondary,
                                            fontSize = 13.sp
                                        )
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

                        // Bottom Apple CallKit Action Controls
                        if (callPhase == "ringing") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    FilledIconButton(
                                        onClick = {
                                            GentleAudio.stopRinging()
                                            scope.launch {
                                                val url = Prefs.serverUrl(this@CallActivity)
                                                val token = Prefs.deviceToken(this@CallActivity)
                                                if (eventId.isNotBlank() && url.isNotBlank() && token.isNotBlank()) {
                                                    ApiClient.ack(url, token, eventId, "declined")
                                                }
                                                finish()
                                            }
                                        },
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                        modifier = Modifier.size(72.dp)
                                    ) {
                                        Icon(Icons.Rounded.CallEnd, contentDescription = "رفض", tint = Color.White, modifier = Modifier.size(32.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("رفض", color = preset.textPrimary, fontSize = 14.sp)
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
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF30D158)),
                                        modifier = Modifier.size(72.dp)
                                    ) {
                                        Icon(Icons.Rounded.Call, contentDescription = "رد", tint = Color.White, modifier = Modifier.size(32.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("رد", color = preset.textPrimary, fontSize = 14.sp)
                                }
                            }
                        } else if (callPhase == "offline" || callPhase == "checking") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                FilledIconButton(
                                    onClick = { finish() },
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                    modifier = Modifier.size(70.dp)
                                ) {
                                    Icon(Icons.Rounded.CallEnd, contentDescription = "إغلاق", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (callPhase == "offline") "مغلق / غير متاح — إغلاق" else "إلغاء",
                                    color = preset.textPrimary,
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    FilledIconButton(
                                        enabled = !isProcessing,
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
                                                    statusLabel = "جاري الفهم والتنفيذ..."
                                                    scope.launch {
                                                        val url = Prefs.serverUrl(this@CallActivity)
                                                        val token = Prefs.deviceToken(this@CallActivity)
                                                        if (url.isBlank() || token.isBlank()) {
                                                            statusLabel = "التطبيق غير مربوط بسيرفر!"
                                                            isProcessing = false
                                                            return@launch
                                                        }
                                                        val res = ApiClient.sendVoiceFile(
                                                            url,
                                                            token,
                                                            f,
                                                            Prefs.voiceGender(this@CallActivity)
                                                        )
                                                        f.delete()
                                                        isProcessing = false
                                                        if (res.ok) {
                                                            lastTranscript = res.transcript
                                                            lastReply = res.replyText
                                                            statusLabel = "Edjo بيرد عليك..."
                                                            if (res.audioBytes != null) {
                                                                GentleAudio.playMp3Bytes(this@CallActivity, res.audioBytes) {
                                                                    statusLabel = "اضغط المايك واتكلم تاني"
                                                                }
                                                            } else {
                                                                statusLabel = "اضغط المايك واتكلم تاني"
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
                                            containerColor = if (isRecording) Color(0xFFFF453A) else preset.accent
                                        ),
                                        modifier = Modifier.size(76.dp)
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
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = if (isRecording) "إيقاف وإرسال" else "اضغط للتحدث",
                                        color = preset.textPrimary,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    FilledIconButton(
                                        onClick = {
                                            stopRecording()?.delete()
                                            GentleAudio.stopRinging()
                                            GentleAudio.stopMp3()
                                            finish()
                                        },
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Icon(Icons.Rounded.CallEnd, contentDescription = "إنهاء", tint = Color.White, modifier = Modifier.size(28.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("إنهاء", color = preset.textPrimary, fontSize = 13.sp)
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

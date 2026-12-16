package com.edjo.reminder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap

class CallActivity : ComponentActivity() {
    private var manualRecorder: MediaRecorder? = null
    private var manualFile: File? = null
    @Volatile private var activeAudioRecord: AudioRecord? = null
    @Volatile private var liveLoopEnabled = false
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StreamStatus.callActive = true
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
        val reason = intent.getStringExtra("reason") ?: "مكالمة صوتية حية مع إدجو"
        val openingLine = intent.getStringExtra("opening_line") ?: "أهلاً يا ميدو، أنا سامعك الآن!"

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
                var autoVadMode by remember { mutableStateOf(Prefs.liveCallAutoVad(this@CallActivity)) }
                var isListening by remember { mutableStateOf(false) }
                var isHearingSpeech by remember { mutableStateOf(false) }
                var isProcessing by remember { mutableStateOf(false) }
                var isSpeakingReply by remember { mutableStateOf(false) }
                var waitingAsyncTask by remember { mutableStateOf(false) }
                var speakerOn by remember { mutableStateOf(true) }
                var micMuted by remember { mutableStateOf(false) }
                var activeTurnEpoch by remember { mutableIntStateOf(0) }
                var statusLabel by remember {
                    mutableStateOf(
                        if (isIncoming) {
                            if (isMandatory) "منبه إجباري • رنين مستمر" else "مكالمة واردة عبر إدجو"
                        } else {
                            "جاري الاتصال المباشر بـ إدجو..."
                        }
                    )
                }
                var lastTranscript by remember { mutableStateOf("") }
                var lastReply by remember { mutableStateOf(if (isIncoming) openingLine else "") }
                val deliveredTaskIds = remember { mutableSetOf<String>() }
                // Reply audio arrives as complete clips, one per sentence. They are queued here so
                // each one starts the instant the previous finishes, and a filler can jump the queue.
                val replyQueue = remember { Channel<ByteArray>(Channel.UNLIMITED) }
                var endAfterReply by remember { mutableStateOf(false) }

                // the speech engine is started now, not when the first word is needed
                LaunchedEffect(Unit) { EdjoFiller.warmUp(this@CallActivity) }

                LaunchedEffect(Unit) {
                    for (clip in replyQueue) {
                        if (clip.isEmpty()) {
                            if (endAfterReply) finish()
                            continue
                        }
                        isSpeakingReply = true
                        isProcessing = false
                        EdjoFiller.stop()
                        statusLabel = "إدجو بيرد (تقدر تقاطعه بالكلام)"
                        runCatching { GentleAudio.playMp3BytesAwait(this@CallActivity, clip, speakerOn) }
                        isSpeakingReply = false
                        if (!isProcessing && !waitingAsyncTask) {
                            statusLabel = if (autoVadMode && !micMuted) "المكالمة لايف — اتكلم عادي..." else "اضغط المايك واتكلم..."
                        }
                    }
                }

                fun clearReplyQueue() {
                    while (replyQueue.tryReceive().isSuccess) { /* drop what has not played yet */ }
                }

                fun applySpeaker(on: Boolean) {
                    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.mode = AudioManager.MODE_IN_COMMUNICATION
                    am?.isSpeakerphoneOn = on
                }

                fun interruptEdjoNow() {
                    android.util.Log.i("EdjoVoice", "playback-interrupted-by-user")
                    activeTurnEpoch++
                    clearReplyQueue()
                    GentleAudio.stopMp3()
                    ApiClient.cancelActiveVoiceCall()
                    isSpeakingReply = false
                    isProcessing = false
                    statusLabel = if (autoVadMode) "قاطعت الرد — سامعك الآن..." else "اضغط وتكلم الآن..."
                }

                fun playAudioWithStatus(bytes: ByteArray?, endAfter: Boolean) {
                    if (bytes != null && bytes.isNotEmpty()) {
                        isSpeakingReply = true
                        statusLabel = if (endAfter) "مع السلامة..." else "إدجو بيرد (تقدر تقاطعه بالكلام)"
                        scope.launch {
                            GentleAudio.playMp3Bytes(this@CallActivity, bytes, speakerphone = speakerOn) {
                                isSpeakingReply = false
                                if (endAfter) {
                                    finish()
                                } else if (!isHearingSpeech) {
                                    statusLabel = if (waitingAsyncTask) {
                                        "جاري تنفيذ طلبك في الخلفية (تقدر تكلمني)..."
                                    } else if (autoVadMode && !micMuted) {
                                        "المكالمة لايف — اتكلم عادي..."
                                    } else {
                                        "اضغط المايك واتكلم..."
                                    }
                                }
                            }
                        }
                    } else if (endAfter) {
                        finish()
                    }
                }

                fun handleLiveVoiceReply(reply: LiveVoiceReply) {
                    if (reply.taskId.isNotBlank() && !deliveredTaskIds.add(reply.taskId)) return
                    if (callPhase == "connected") {
                        waitingAsyncTask = false
                        if (!isHearingSpeech && !isProcessing) {
                            lastReply = reply.replyText
                            playAudioWithStatus(reply.audioBytes, reply.endCall)
                        }
                    }
                }

                fun submitAudioFile(file: File, mimeType: String) {
                    val myEpoch = ++activeTurnEpoch
                    isProcessing = true
                    // a slow turn must not sit in silence: one short local line after 600 ms,
                    // and only if the server has not sent its own filler by then
                    val timingId = "turn-$myEpoch"
                    EdjoTiming.start(timingId)
                    scope.launch {
                        kotlinx.coroutines.delay(EdjoFiller.AFTER_MS)
                        if (myEpoch != activeTurnEpoch) return@launch
                        val serverAudioStarted = isSpeakingReply || GentleAudio.isSpeaking
                        if (EdjoFiller.shouldSpeak(EdjoFiller.AFTER_MS, serverAudioStarted, false)) {
                            val said = EdjoFiller.speak(this@CallActivity, EdjoFiller.pick(myEpoch))
                            if (said) {
                                EdjoTiming.firstAudio(timingId, filler = true)
                                android.util.Log.i("EdjoVoice", "local-filler spoken")
                            }
                        }
                    }
                    // The moment he stops talking the screen must say Edjo is listening,
                    // never sit silent while the turn uploads and the reply is generated.
                    statusLabel = "إدجو بيسمع..."
                    android.util.Log.i("EdjoVoice", "turn-submit mime=$mimeType bytes=${file.length()}")
                    scope.launch {
                        val url = ApiClient.activeUrl(this@CallActivity)
                        val token = Prefs.deviceToken(this@CallActivity)
                        val turnStart = SystemClock.elapsedRealtime()
                        val stream = ApiClient.sendVoiceFileStreaming(
                            url, token, file, Prefs.activeVoice(this@CallActivity), mimeType
                        ) { ev ->
                            if (myEpoch != activeTurnEpoch) return@sendVoiceFileStreaming
                            val at = SystemClock.elapsedRealtime() - turnStart
                            when (ev) {
                                is VoiceStreamEvent.Filler -> {
                                    android.util.Log.i("EdjoVoice", "stream-filler serverMs=${ev.ms} appMs=$at")
                                    EdjoTiming.firstAudio(timingId, filler = true)
                                    ev.audio?.let {
                                        clearReplyQueue()
                                        GentleAudio.stopMp3()
                                        replyQueue.trySend(it)
                                    }
                                }
                                is VoiceStreamEvent.Transcript -> {
                                    android.util.Log.i("EdjoVoice", "stream-transcript serverMs=${ev.ms} appMs=$at len=${ev.text.length}")
                                    if (ev.text.isNotBlank()) lastTranscript = ev.text
                                }
                                is VoiceStreamEvent.Sentence -> {
                                    android.util.Log.i("EdjoVoice", "stream-sentence serverMs=${ev.ms} appMs=$at audioBytes=${ev.audio?.size ?: 0}")
                                    ev.audio?.let { replyQueue.trySend(it) }
                                }
                                is VoiceStreamEvent.Done -> {
                                    android.util.Log.i("EdjoVoice", "stream-done serverMs=${ev.ms} appMs=$at endCall=${ev.endCall}")
                                    if (ev.replyText.isNotBlank()) lastReply = ev.replyText
                                    endAfterReply = ev.endCall
                                    if (ev.endCall) replyQueue.trySend(ByteArray(0))
                                }
                                is VoiceStreamEvent.Failure -> {
                                    android.util.Log.i("EdjoVoice", "stream-error serverMs=${ev.ms} appMs=$at")
                                    statusLabel = ev.message
                                }
                            }
                        }
                        if (myEpoch != activeTurnEpoch) {
                            file.delete()
                            return@launch
                        }
                        if (!stream.streamed) {
                            android.util.Log.i("EdjoVoice", "stream-unavailable fallback=voice")
                            val res = ApiClient.sendVoiceFile(url, token, file, Prefs.activeVoice(this@CallActivity), mimeType)
                            android.util.Log.i("EdjoVoice", "turn-response ok=${res.ok} audioBytes=${res.audioBytes?.size ?: 0}")
                            file.delete()
                            isProcessing = false
                            if (!res.ok) {
                                statusLabel = res.error
                                if (res.error.contains("مغلق")) {
                                    callPhase = "offline"
                                    GentleAudio.playOfflineTone()
                                }
                                return@launch
                            }
                            if (res.silent) {
                                statusLabel = if (autoVadMode && !micMuted) "المكالمة لايف — اتكلم عادي..." else "اضغط المايك واتكلم..."
                                return@launch
                            }
                            lastTranscript = res.transcript
                            lastReply = res.replyText
                            res.audioBytes?.let { replyQueue.trySend(it) }
                            endAfterReply = res.endCall
                            if (res.endCall) replyQueue.trySend(ByteArray(0))
                            return@launch
                        }
                        file.delete()
                        isProcessing = false
                        if (!stream.ok) {
                            statusLabel = stream.error.ifBlank { "تعذر إكمال الرد" }
                        }
                        return@launch
                    }
                }

                @Suppress("unused")
                fun submitAudioFileLegacy(file: File, mimeType: String) {
                    val myEpoch = ++activeTurnEpoch
                    isProcessing = true
                    statusLabel = "إدجو بيسمع..."
                    scope.launch {
                        val url = ApiClient.activeUrl(this@CallActivity)
                        val token = Prefs.deviceToken(this@CallActivity)
                        val res = ApiClient.sendVoiceFile(url, token, file, Prefs.activeVoice(this@CallActivity), mimeType)
                        file.delete()
                        if (myEpoch != activeTurnEpoch) {
                            return@launch
                        }
                        isProcessing = false
                        if (!res.ok) {
                            statusLabel = res.error
                            if (res.error.contains("مغلق")) {
                                callPhase = "offline"
                                GentleAudio.playOfflineTone()
                            }
                            return@launch
                        }
                        if (res.silent) {
                            if (!isSpeakingReply) {
                                statusLabel = if (autoVadMode && !micMuted) "المكالمة لايف — اتكلم عادي..." else "اضغط المايك واتكلم..."
                            }
                            return@launch
                        }
                        lastTranscript = res.transcript
                        lastReply = res.replyText
                        val pTaskId = res.pendingTaskId
                        waitingAsyncTask = pTaskId.isNotBlank()
                        playAudioWithStatus(res.audioBytes, res.endCall)
                        if (pTaskId.isNotBlank()) {
                            scope.launch {
                                val startMs = System.currentTimeMillis()
                                while (isActive && callPhase == "connected" && !deliveredTaskIds.contains(pTaskId) && System.currentTimeMillis() - startMs < 55_000L) {
                                    delay(950)
                                    if (deliveredTaskIds.contains(pTaskId)) break
                                    val polled = ApiClient.pollVoiceTask(url, token, pTaskId)
                                    if (polled != null) {
                                        handleLiveVoiceReply(polled)
                                        break
                                    }
                                }
                            }
                        }
                    }
                }

                LaunchedEffect(speakerOn) {
                    applySpeaker(speakerOn)
                }

                // Listen for async task completions ("استنى أدور...") via SSE + deduplicated with HTTP poll
                LaunchedEffect(Unit) {
                    StreamStatus.voiceReplies.collect { reply ->
                        handleLiveVoiceReply(reply)
                    }
                }

                // Startup connection check for outgoing call
                LaunchedEffect(Unit) {
                    if (!isIncoming) {
                        val url = ApiClient.resolveBestUrl(this@CallActivity)
                        val token = Prefs.deviceToken(this@CallActivity)
                        if (url.isNullOrBlank() || token.isBlank()) {
                            callPhase = "offline"
                            statusLabel = if (token.isBlank()) "التطبيق غير مربوط بسيرفر!" else "السيرفر مغلق أو غير متاح حالياً"
                            lastReply = if (token.isBlank()) {
                                "الرجاء لصق توكن الربط من الواتساب أولاً."
                            } else {
                                "جهاز الكمبيوتر أو سيرفر إدجو مغلق دلوقتي. المنبهات المحفوظة أوفلاين هتشتغل في ميعادها."
                            }
                            GentleAudio.playOfflineTone()
                        } else {
                            callPhase = "connected"
                            statusLabel = if (autoVadMode) "مكالمة لايف شغالة — اتكلم عادي..." else "متصل — اضغط للتحدث"
                            GentleAudio.playGentleChime()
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

                // Speak opening line on answered incoming call
                LaunchedEffect(callPhase) {
                    if (callPhase == "connected" && isIncoming && openingLine.isNotBlank()) {
                        val url = ApiClient.activeUrl(this@CallActivity)
                        val token = Prefs.deviceToken(this@CallActivity)
                        if (url.isNotBlank() && token.isNotBlank()) {
                            statusLabel = "إدجو بيتكلم..."
                            val bytes = ApiClient.synthesizeTts(url, token, openingLine, Prefs.activeVoice(this@CallActivity))
                            playAudioWithStatus(bytes, false)
                        }
                    }
                }

                // Hands-free Continuous PCM 16kHz VAD + Barge-In Loop
                LaunchedEffect(callPhase, autoVadMode, micMuted) {
                    liveLoopEnabled = false
                    stopAudioRecordEngine()
                    if (callPhase == "connected" && autoVadMode && !micMuted) {
                        if (ContextCompat.checkSelfPermission(this@CallActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            requestMic.launch(Manifest.permission.RECORD_AUDIO)
                            return@LaunchedEffect
                        }
                        liveLoopEnabled = true
                        withContext(Dispatchers.IO) {
                            val sampleRate = 16000
                            val frameSamples = 320 // 20ms frame
                            val minBuf = AudioRecord.getMinBufferSize(
                                sampleRate,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT
                            ).coerceAtLeast(frameSamples * 8)

                            val rec = try {
                                AudioRecord(
                                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                                    sampleRate,
                                    AudioFormat.CHANNEL_IN_MONO,
                                    AudioFormat.ENCODING_PCM_16BIT,
                                    minBuf
                                )
                            } catch (_: Exception) {
                                null
                            } ?: return@withContext

                            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                                rec.release()
                                return@withContext
                            }

                            activeAudioRecord = rec
                            runCatching {
                                if (AcousticEchoCanceler.isAvailable()) {
                                    aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
                                }
                                if (NoiseSuppressor.isAvailable()) {
                                    ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
                                }
                            }

                            val shortBuf = ShortArray(frameSamples)
                            val preRoll = ArrayDeque<ByteArray>(20) // up to 400ms pre-roll
                            var speechStream: ByteArrayOutputStream? = null
                            var speakingStarted = false
                            var consecutiveVoice = 0
                            var bargeInFrames = 0
                            var silenceFrames = 0
                            var speechFrames = 0
                            var bargeInTriggered = false

                            runCatching { rec.startRecording() }
                            withContext(Dispatchers.Main) { isListening = true }

                            try {
                                while (isActive && liveLoopEnabled) {
                                    val read = rec.read(shortBuf, 0, frameSamples)
                                    if (read <= 0) continue

                                    // Compute RMS energy + convert frame to little-endian PCM bytes
                                    var sumSq = 0.0
                                    val byteFrame = ByteArray(read * 2)
                                    for (i in 0 until read) {
                                        val s = shortBuf[i].toInt()
                                        sumSq += s.toDouble() * s.toDouble()
                                        byteFrame[i * 2] = (s and 0xFF).toByte()
                                        byteFrame[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                                    }
                                    val rms = sqrt(sumSq / read)
                                    // the eyes follow the user's own voice too, from the real signal
                                    if (!GentleAudio.isSpeaking) {
                                        EdjoAudioLevel.set(((rms - 400.0) / 2600.0).toFloat())
                                    }

                                    val edjoBusy = GentleAudio.isSpeaking || isProcessing
                                    if (!speakingStarted) {
                                        if (preRoll.size >= 18) preRoll.removeFirst()
                                        preRoll.addLast(byteFrame)

                                        if (edjoBusy) {
                                            // Higher energy needed while Edjo plays audio to interrupt (barge-in)
                                            if (rms > 3100.0) {
                                                bargeInFrames++
                                                if (bargeInFrames >= 5) {
                                                    bargeInTriggered = true
                                                    speakingStarted = true
                                                    speechFrames = 0
                                                    silenceFrames = 0
                                                    speechStream = ByteArrayOutputStream().apply {
                                                        preRoll.forEach { write(it) }
                                                    }
                                                    withContext(Dispatchers.Main) {
                                                        interruptEdjoNow()
                                                        isHearingSpeech = true
                                                        statusLabel = "قاطعت الرد — سامعك الآن..."
                                                    }
                                                }
                                            } else {
                                                bargeInFrames = 0
                                            }
                                        } else {
                                            if (rms > 1350.0) {
                                                consecutiveVoice++
                                                if (consecutiveVoice >= 3) {
                                                    speakingStarted = true
                                                    bargeInTriggered = false
                                                    speechFrames = 0
                                                    silenceFrames = 0
                                                    speechStream = ByteArrayOutputStream().apply {
                                                        preRoll.forEach { write(it) }
                                                    }
                                                    withContext(Dispatchers.Main) {
                                                        isHearingSpeech = true
                                                        statusLabel = "بيسمعك الآن..."
                                                    }
                                                }
                                            } else {
                                                consecutiveVoice = 0
                                            }
                                        }
                                    } else {
                                        speechStream?.write(byteFrame)
                                        speechFrames++
                                        if (rms > 1050.0) {
                                            silenceFrames = 0
                                        } else {
                                            silenceFrames++
                                        }

                                        // Send once 800ms of silence passes (40 frames) or max 12s (600 frames)
                                        val doneUtterance = (silenceFrames >= 40 && speechFrames >= 12) || speechFrames >= 600
                                        if (doneUtterance) {
                                            val rawPcm = speechStream?.toByteArray() ?: ByteArray(0)
                                            speechStream = null
                                            speakingStarted = false
                                            consecutiveVoice = 0
                                            bargeInFrames = 0
                                            withContext(Dispatchers.Main) { isHearingSpeech = false }

                                            if (rawPcm.size > 6400) {
                                                val wavFile = writePcmAsWav(rawPcm, sampleRate)
                                                withContext(Dispatchers.Main) {
                                                    submitAudioFile(wavFile, "audio/wav")
                                                }
                                            } else if (bargeInTriggered) {
                                                withContext(Dispatchers.Main) {
                                                    statusLabel = "المكالمة لايف — اتكلم عادي..."
                                                }
                                            }
                                        }
                                    }
                                }
                            } finally {
                                withContext(Dispatchers.Main) {
                                    isListening = false
                                    isHearingSpeech = false
                                }
                                stopAudioRecordEngine()
                            }
                        }
                    }
                }

                // the character's own loudness, straight from the audio session
                val level by EdjoAudioLevel.level.collectAsState()
                // the answer types itself out while its voice is playing, so the words and the
                // sound land together instead of the whole sentence appearing at once
                var typed by remember { mutableStateOf("") }
                LaunchedEffect(lastReply, isSpeakingReply) {
                    if (lastReply.isBlank()) { typed = ""; return@LaunchedEffect }
                    if (!isSpeakingReply) { typed = lastReply; return@LaunchedEffect }
                    typed = ""
                    for (i in 1..lastReply.length) {
                        typed = lastReply.substring(0, i)
                        kotlinx.coroutines.delay(28)
                    }
                }
                // the face breathes with the call instead of a fixed loop: a spring per state,
                // and the voice itself pushes the size a little further on every loud frame
                val phaseScale by animateFloatAsState(
                    targetValue = when {
                        isHearingSpeech -> 1.04f
                        isSpeakingReply -> 1.02f
                        callPhase == "ringing" -> 1.05f
                        else -> 1f
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "faceScale"
                )
                val scale = phaseScale + 0.03f * level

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
                                        text = if (isMandatory) "منبه ومكالمة إجبارية" else if (autoVadMode && callPhase == "connected") "مكالمة لايف حقيقية ●" else "إدجو",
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
                            Crossfade(
                                targetState = statusLabel,
                                animationSpec = tween(240),
                                label = "status"
                            ) { line ->
                                Text(
                                    text = line,
                                    color = if (callPhase == "offline") Color(0xFFFF453A) else if (isHearingSpeech) Color(0xFF1ED760) else preset.accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        // Edjo's face: the whole character is the screen now, and tapping it
                        // still interrupts a reply.
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(200.dp)
                                    .scale(if (isHearingSpeech || isSpeakingReply || callPhase == "ringing") scale else 1f)
                                    .clickable(enabled = callPhase == "connected") {
                                        if (isSpeakingReply || isProcessing) {
                                            interruptEdjoNow()
                                        }
                                    }
                            ) {
                                if (isProcessing) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        modifier = Modifier.size(34.dp),
                                        strokeWidth = 3.dp
                                    )
                                } else {
                                    // eyes close while he listens, the mouth moves while he talks
                                    EdjoCharacter(
                                        mood = when {
                                            isSpeakingReply -> EdjoMood.speaking
                                            isHearingSpeech -> EdjoMood.listen
                                            callPhase == "ringing" -> EdjoMood.greeting
                                            else -> EdjoMood.idle
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                        level = level
                                    )
                                }
                            }

                            if (callPhase == "connected" && (isSpeakingReply || isProcessing)) {
                                Spacer(Modifier.height(6.dp))
                                AssistChip(
                                    onClick = { interruptEdjoNow() },
                                    label = { Text("اقطع الرد وتكلم فوراً", color = Color.White, fontSize = 12.sp) },
                                    leadingIcon = { Icon(Icons.Rounded.PanTool, null, tint = Color(0xFFFF9500), modifier = Modifier.size(16.dp)) }
                                )
                            }

                            Spacer(Modifier.height(14.dp))

                            if (lastTranscript.isNotBlank() || lastReply.isNotBlank()) {
                                ProGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                                    if (lastTranscript.isNotBlank()) {
                                        Text("أنت: $lastTranscript", color = preset.textSecondary, fontSize = 13.sp)
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    if (lastReply.isNotBlank()) {
                                        Text(
                                            text = "إدجو: " + typed.ifBlank { if (isSpeakingReply) "" else lastReply } +
                                                if (isSpeakingReply && typed.length < lastReply.length) "▍" else "",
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
                                                    val token = Prefs.deviceToken(this@CallActivity)
                                                    if (token.isNotBlank()) {
                                                        scope.launch {
                                                            val url = ApiClient.activeUrl(this@CallActivity)
                                                            if (url.isNotBlank()) ApiClient.ack(url, token, eventId, "dismissed")
                                                        }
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
                                                val token = Prefs.deviceToken(this@CallActivity)
                                                if (eventId.isNotBlank() && token.isNotBlank()) {
                                                    scope.launch {
                                                        val url = ApiClient.activeUrl(this@CallActivity)
                                                        if (url.isNotBlank()) ApiClient.ack(url, token, eventId, "snoozed", snoozeMins)
                                                    }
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
                                                    AlarmScheduler.snoozeNow(
                                                        this@CallActivity,
                                                        eventId.ifBlank { "mand_${System.currentTimeMillis()}" },
                                                        "منبه إجباري",
                                                        reason,
                                                        1,
                                                        true
                                                    )
                                                } else if (eventId.isNotBlank()) {
                                                    val token = Prefs.deviceToken(this@CallActivity)
                                                    if (token.isNotBlank()) {
                                                        scope.launch {
                                                            val url = ApiClient.activeUrl(this@CallActivity)
                                                            if (url.isNotBlank()) ApiClient.ack(url, token, eventId, "declined")
                                                        }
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
                                                    val token = Prefs.deviceToken(this@CallActivity)
                                                    if (eventId.isNotBlank() && token.isNotBlank()) {
                                                        val url = ApiClient.activeUrl(this@CallActivity)
                                                        if (url.isNotBlank()) ApiClient.ack(url, token, eventId, "answered")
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
                            // Truecaller Live Call Controls
                            ProGlassCard(preset = preset, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Speakerphone
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                speakerOn = !speakerOn
                                                applySpeaker(speakerOn)
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (speakerOn) preset.accent else preset.cardFill
                                            ),
                                            modifier = Modifier.size(54.dp)
                                        ) {
                                            Icon(
                                                if (speakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                                null,
                                                tint = Color.White
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(if (speakerOn) "السبيكر" else "السماعة", color = preset.textSecondary, fontSize = 11.sp)
                                    }

                                    // Auto Live VAD / Manual Mic Switch + Manual PTT
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        if (autoVadMode) {
                                            FilledIconButton(
                                                onClick = {
                                                    if (isSpeakingReply || isProcessing) {
                                                        interruptEdjoNow()
                                                    } else {
                                                        autoVadMode = false
                                                        Prefs.setLiveCallAutoVad(this@CallActivity, false)
                                                        statusLabel = "تم التبديل للوضع اليدوي — اضغط المايك"
                                                    }
                                                },
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = if (isSpeakingReply) Color(0xFFFF9500) else Color(0xFF1ED760)
                                                ),
                                                modifier = Modifier.size(68.dp)
                                            ) {
                                                Icon(
                                                    if (isSpeakingReply) Icons.Rounded.PanTool else Icons.Rounded.Hearing,
                                                    null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(32.dp)
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                if (isSpeakingReply) "اقطع الرد" else "لايف تلقائي",
                                                color = preset.textPrimary,
                                                fontSize = 11.sp
                                            )
                                        } else {
                                            var manualRec by remember { mutableStateOf(false) }
                                            FilledIconButton(
                                                enabled = !micMuted,
                                                onClick = {
                                                    if (isSpeakingReply || isProcessing) interruptEdjoNow()
                                                    if (!manualRec) {
                                                        if (startManualRecording()) {
                                                            manualRec = true
                                                            isHearingSpeech = true
                                                            statusLabel = "بيسجلك الآن — اضغط تاني للإرسال"
                                                        }
                                                    } else {
                                                        val f = stopManualRecording()
                                                        manualRec = false
                                                        isHearingSpeech = false
                                                        if (f != null && f.exists()) {
                                                            submitAudioFile(f, "audio/mp4")
                                                        }
                                                    }
                                                },
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = if (manualRec) Color(0xFFFF3B30) else preset.secondaryAccent
                                                ),
                                                modifier = Modifier.size(68.dp)
                                            ) {
                                                Icon(
                                                    if (manualRec) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                                    null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(32.dp)
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                if (manualRec) "إرسال" else "اضغط وتكلم",
                                                color = preset.textPrimary,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }

                                    // Mode toggle (Auto Live <-> Manual) or Mute
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                micMuted = !micMuted
                                                if (micMuted) {
                                                    interruptEdjoNow()
                                                    statusLabel = "المايك مكتوم"
                                                } else {
                                                    statusLabel = if (autoVadMode) "المكالمة لايف — اتكلم عادي..." else "اضغط المايك واتكلم..."
                                                }
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (micMuted) Color(0xFFFF9500) else preset.cardFill
                                            ),
                                            modifier = Modifier.size(54.dp)
                                        ) {
                                            Icon(if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.MicNone, null, tint = Color.White)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(if (micMuted) "مكتوم" else "كتم", color = preset.textSecondary, fontSize = 11.sp)
                                    }

                                    // Hangup
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        FilledIconButton(
                                            onClick = {
                                                liveLoopEnabled = false
                                                stopManualRecording()?.delete()
                                                stopAudioRecordEngine()
                                                ApiClient.cancelActiveVoiceCall()
                                                GentleAudio.stopRinging()
                                                GentleAudio.stopMp3()
                                                finish()
                                            },
                                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF3B30)),
                                            modifier = Modifier.size(54.dp)
                                        ) {
                                            Icon(Icons.Rounded.CallEnd, null, tint = Color.White)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text("إغلاق", color = preset.textSecondary, fontSize = 11.sp)
                                    }
                                }

                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    TextButton(onClick = {
                                        autoVadMode = !autoVadMode
                                        Prefs.setLiveCallAutoVad(this@CallActivity, autoVadMode)
                                        statusLabel = if (autoVadMode) "وضع المكالمة اللايف التلقائي مفعل" else "تم التحويل للوضع اليدوي"
                                    }) {
                                        Text(
                                            text = if (autoVadMode) "التبديل إلى زر الضغط اليدوي" else "تفعيل المكالمة اللايف (بدون ضغط)",
                                            color = preset.accent,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun writePcmAsWav(pcmBytes: ByteArray, sampleRate: Int): File {
        val f = File.createTempFile("edjo_vad_", ".wav", cacheDir)
        val totalDataLen = pcmBytes.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(totalDataLen)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM subchunk size
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(1.toShort()) // NumChannels = 1 (Mono)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2.toShort()) // BlockAlign
            putShort(16.toShort()) // BitsPerSample
            put("data".toByteArray())
            putInt(pcmBytes.size)
        }.array()
        f.outputStream().use {
            it.write(header)
            it.write(pcmBytes)
        }
        return f
    }

    private fun stopAudioRecordEngine() {
        runCatching { aec?.release() }
        aec = null
        runCatching { ns?.release() }
        ns = null
        runCatching {
            activeAudioRecord?.stop()
            activeAudioRecord?.release()
        }
        activeAudioRecord = null
    }

    private fun startManualRecording(): Boolean = try {
        val f = File.createTempFile("edjo_mic_", ".m4a", cacheDir)
        manualFile = f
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
        manualRecorder = rec
        true
    } catch (_: Exception) {
        false
    }

    private fun stopManualRecording(): File? {
        runCatching {
            manualRecorder?.stop()
            manualRecorder?.release()
        }
        manualRecorder = null
        return manualFile
    }

    override fun onDestroy() {
        StreamStatus.callActive = false
        liveLoopEnabled = false
        stopManualRecording()
        stopAudioRecordEngine()
        ApiClient.cancelActiveVoiceCall()
        GentleAudio.stopRinging()
        GentleAudio.stopMp3()
        super.onDestroy()
    }
}

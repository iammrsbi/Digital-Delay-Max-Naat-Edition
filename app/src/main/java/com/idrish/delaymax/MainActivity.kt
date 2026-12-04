package com.idrish.delaymax

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import kotlin.math.cos
import kotlin.math.sin

private val Night = Color(0xFF0A0A0A)
private val Panel = Color(0xFF151515)
private val PanelRaised = Color(0xFF202020)
private val Accent = Color(0xFF00FF88)
private val MicOff = Color(0xFFB83232)
private val Muted = Color(0xFF9A9A9A)

class MainActivity : ComponentActivity() {
    private var audioEngine: AudioEngine? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) audioEngine?.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioEngine = AudioEngine()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    secondary = Accent,
                    background = Night,
                    surface = Panel,
                    onPrimary = Color.Black,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = Night) {
                    DigitalDelayApp(
                        engine = audioEngine!!,
                        onMicToggle = { enabled ->
                            if (enabled) {
                                val hasPermission = ContextCompat.checkSelfPermission(
                                    this, Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasPermission) audioEngine?.start(this)
                                else permission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                audioEngine?.stop()
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        audioEngine?.release()
        audioEngine = null
        super.onDestroy()
    }
}

@Composable
private fun DigitalDelayApp(engine: AudioEngine, onMicToggle: (Boolean) -> Unit) {
    var micOn by remember { mutableStateOf(false) }
    var echoLevel by remember { mutableFloatStateOf(0.35f) }
    var delayMs by remember { mutableFloatStateOf(200f) }
    var feedback by remember { mutableFloatStateOf(0.25f) }
    var reverbMix by remember { mutableFloatStateOf(0.20f) }
    var reverbSize by remember { mutableFloatStateOf(0.65f) }
    var reverbDecay by remember { mutableFloatStateOf(0.62f) }
    var leftDelayMs by remember { mutableFloatStateOf(200f) }
    var rightDelayMs by remember { mutableFloatStateOf(350f) }
    var compressorOn by remember { mutableStateOf(false) }
    var compressorAmount by remember { mutableFloatStateOf(0.5f) }
    var noiseReduction by remember { mutableFloatStateOf(0f) }
    var outputGain by remember { mutableFloatStateOf(engine.outputGain) }
    var outputPeak by remember { mutableFloatStateOf(0f) }
    var tapBpm by remember { mutableIntStateOf(0) }
    val tapTimes = remember { mutableStateListOf<Long>() }
    var delayMode by remember { mutableStateOf(DelayProcessor.Mode.SINGLE) }
    var selectedTab by remember { mutableStateOf("Live") }
    var selectedPreset by remember { mutableStateOf<String?>(null) }
    var eq60 by remember { mutableFloatStateOf(0f) }
    var eq230 by remember { mutableFloatStateOf(0f) }
    var eq910 by remember { mutableFloatStateOf(0f) }
    var eq3600 by remember { mutableFloatStateOf(0f) }
    var eq14000 by remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var processedAudio by remember { mutableStateOf<ProcessedAudio?>(null) }
    var fileBusy by remember { mutableStateOf(false) }
    var fileMessage by remember { mutableStateOf("Choose an MP3, WAV, M4A, AAC or OGG file") }
    var previewPlayer by remember { mutableStateOf<PcmPreviewPlayer?>(null) }

    val openAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selectedAudioUri = uri
        processedAudio = null
        fileMessage = if (uri != null) "File selected: ${uri.lastPathSegment ?: "Audio"}" else "No file selected"
    }
    val saveWavLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val audio = processedAudio
        if (uri != null && audio != null) scope.launch {
            fileBusy = true
            try {
                withContext(Dispatchers.IO) {
                    AudioFileProcessor.save(context.contentResolver, uri, AudioFileProcessor.encode(audio, false))
                }
                fileMessage = "WAV export saved successfully"
            } catch (error: Exception) {
                fileMessage = "Export failed: ${error.message ?: "unknown error"}"
            } finally { fileBusy = false }
        }
    }
    val saveMp3Launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { uri ->
        val audio = processedAudio
        if (uri != null && audio != null) scope.launch {
            fileBusy = true
            try {
                withContext(Dispatchers.IO) {
                    AudioFileProcessor.save(context.contentResolver, uri, AudioFileProcessor.encode(audio, true))
                }
                fileMessage = "MP3 export saved successfully"
            } catch (error: Exception) {
                fileMessage = "Export failed: ${error.message ?: "unknown error"}"
            } finally { fileBusy = false }
        }
    }

    DisposableEffect(previewPlayer) {
        onDispose { previewPlayer?.stop() }
    }

    LaunchedEffect(delayMode, delayMs, feedback, echoLevel, reverbMix, reverbSize, reverbDecay, leftDelayMs, rightDelayMs, compressorOn, compressorAmount, noiseReduction, outputGain, eq60, eq230, eq910, eq3600, eq14000) {
        engine.setDelay(delayMode, delayMs, feedback, echoLevel)
        engine.setDualDelay(leftDelayMs, rightDelayMs)
        engine.setReverb(reverbSize, reverbMix, reverbDecay)
        engine.setCompressor(compressorOn, compressorAmount)
        engine.setNoiseReduction(noiseReduction)
        engine.setOutputGain(outputGain)
        engine.setEqualizer(Equalizer(eq60, eq230, eq910, eq3600, eq14000))
    }

    LaunchedEffect(micOn) {
        while (micOn) {
            outputPeak = engine.outputPeak
            delay(100)
        }
        outputPeak = 0f
    }

    fun registerTap() {
        val now = SystemClock.elapsedRealtime()
        tapTimes.add(now)
        while (tapTimes.size > 5) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            val intervals = tapTimes.zipWithNext { a, b -> b - a }.filter { it in 250L..2000L }
            if (intervals.isNotEmpty()) {
                val average = intervals.average()
                tapBpm = (60_000.0 / average).toInt()
                delayMs = (60_000.0 / tapBpm.coerceAtLeast(1)).toFloat().coerceIn(1f, 1000f)
            }
        }
    }

    fun applyVocalPreset(preset: VocalPreset) {
        selectedPreset = preset.name
        delayMode = DelayProcessor.Mode.SINGLE
        delayMs = preset.delayMs
        feedback = preset.feedback
        echoLevel = preset.echoLevel
        reverbMix = preset.reverbMix
        reverbDecay = preset.reverbDecay
        eq60 = preset.equalizer.hz60
        eq230 = preset.equalizer.hz230
        eq910 = preset.equalizer.hz910
        eq3600 = preset.equalizer.hz3600
        eq14000 = preset.equalizer.hz14000
        engine.applyPreset(preset)
    }

    fun applySoundStyle(style: SoundStylePreset) {
        selectedPreset = style.name
        delayMode = DelayProcessor.Mode.SINGLE
        delayMs = style.delayMs
        feedback = style.feedback
        echoLevel = style.echoLevel
        reverbMix = style.reverbMix
        reverbSize = style.roomSize
        reverbDecay = style.reverbDecay
        compressorOn = style.compressorEnabled
        compressorAmount = style.compressorAmount
        eq60 = style.equalizer.hz60
        eq230 = style.equalizer.hz230
        eq910 = style.equalizer.hz910
        eq3600 = style.equalizer.hz3600
        eq14000 = style.equalizer.hz14000
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .background(Night)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            "DIGITAL DELAY MAX",
            color = Accent,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold
        )

        Button(
            onClick = {
                micOn = !micOn
                onMicToggle(micOn)
            },
            modifier = Modifier.fillMaxWidth().height(82.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (micOn) Accent else MicOff,
                contentColor = if (micOn) Color.Black else Color.White
            )
        ) {
            Text(
                if (micOn) "●  MIC ON" else "●  MIC OFF",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
        }

        when (selectedTab) {
            "Live" -> {
                Text("EFFECT CONTROLS", color = Muted, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Panel, RoundedCornerShape(22.dp))
                        .padding(vertical = 18.dp, horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        RotaryKnob("DELAY", "${delayMs.toInt()} ms", delayMs, 0f..1000f, Modifier.weight(1f)) { delayMs = it }
                        RotaryKnob("FEEDBACK", percent(feedback), feedback, 0f..0.9f, Modifier.weight(1f)) { feedback = it }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        RotaryKnob("ECHO", percent(echoLevel), echoLevel, 0f..1f, Modifier.weight(1f)) { echoLevel = it }
                        RotaryKnob("REVERB", percent(reverbMix), reverbMix, 0f..1f, Modifier.weight(1f)) { reverbMix = it }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("DELAY MODE", color = Accent, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModeChip("Single", delayMode == DelayProcessor.Mode.SINGLE, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.SINGLE }
                        ModeChip("Dual", delayMode == DelayProcessor.Mode.DUAL, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.DUAL }
                        ModeChip("Ping Pong", delayMode == DelayProcessor.Mode.PING_PONG, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.PING_PONG }
                    }
                }

                if (delayMode == DelayProcessor.Mode.DUAL) {
                    SectionPanel("DUAL DELAY • INDEPENDENT CHANNELS") {
                        SliderControl("LEFT DELAY", "${leftDelayMs.toInt()} ms", leftDelayMs, 1f..1000f) { leftDelayMs = it }
                        SliderControl("RIGHT DELAY", "${rightDelayMs.toInt()} ms", rightDelayMs, 1f..1000f) { rightDelayMs = it }
                    }
                }
                SectionPanel("TAP TEMPO") {
                    Text(if (tapBpm > 0) "$tapBpm BPM  •  Delay ${delayMs.toInt()} ms" else "Tap in a steady rhythm to set delay time", color = Muted)
                    Button(onClick = ::registerTap, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                        Text("TAP TEMPO", fontWeight = FontWeight.ExtraBold)
                    }
                    TextButton(onClick = { tapTimes.clear(); tapBpm = 0 }) { Text("RESET TEMPO", color = Muted) }
                }
                SectionPanel("REVERB") {
                    SliderControl("SIZE", percent(reverbSize), reverbSize, 0f..1f) { reverbSize = it }
                    SliderControl("MIX", percent(reverbMix), reverbMix, 0f..1f) { reverbMix = it }
                    SliderControl("DECAY", percent(reverbDecay), reverbDecay, 0f..0.94f) { reverbDecay = it }
                }
                PresetQuickButtons(selectedPreset, ::applyVocalPreset)
                SectionPanel("MASTER OUTPUT • LEVEL MONITOR") {
                    SliderControl("OUTPUT GAIN", "${"%.1f".format(outputGain)}x", outputGain, 0.5f..3.0f) { outputGain = it }
                    Text("OUTPUT PEAK  ${(outputPeak * 100).toInt().coerceIn(0, 100)}%", color = Muted, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = outputPeak.coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = Accent,
                        trackColor = PanelRaised
                    )
                    Text("Soft clipping protection is active to reduce harsh overloads. Actual loudness also depends on device volume and microphone hardware.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            "FX" -> {
                SectionPanel("FIVE-BAND EQ  •  ±12 dB") {
                    SliderControl("60 Hz", db(eq60), eq60, -12f..12f) { eq60 = it }
                    SliderControl("230 Hz", db(eq230), eq230, -12f..12f) { eq230 = it }
                    SliderControl("910 Hz", db(eq910), eq910, -12f..12f) { eq910 = it }
                    SliderControl("3.6 kHz", db(eq3600), eq3600, -12f..12f) { eq3600 = it }
                    SliderControl("14 kHz", db(eq14000), eq14000, -12f..12f) { eq14000 = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            eq60 = 5f; eq230 = 3f; eq910 = 0f; eq3600 = 0f; eq14000 = 0f
                        }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                            Text("BASS BOOST")
                        }
                        Button(onClick = {
                            eq60 = -2f; eq230 = -1f; eq910 = 1.5f; eq3600 = 3f; eq14000 = 1.5f
                        }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                            Text("CLEAR VOICE")
                        }
                    }
                }
                SectionPanel("COMPRESSOR") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (compressorOn) "ON" else "OFF", color = if (compressorOn) Accent else Muted, fontWeight = FontWeight.Bold)
                        Switch(checked = compressorOn, onCheckedChange = { compressorOn = it })
                    }
                    SliderControl("AMOUNT", percent(compressorAmount), compressorAmount, 0f..1f) { compressorAmount = it }
                }
                SectionPanel("NOISE REDUCTION") {
                    SliderControl("ADAPTIVE REDUCTION", percent(noiseReduction), noiseReduction, 0f..1f) { noiseReduction = it }
                    Text("Combines adaptive level-based attenuation with Android noise suppression when supported by the device.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            "Presets" -> {
                Text("VOCAL PRESETS", color = Accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                PresetManager.presets.forEach { preset ->
                    PresetCard(preset, selectedPreset == preset.name) { applyVocalPreset(preset) }
                }
                Text("SOUND STYLE", color = Accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Inspired tonal starting points — not exact copies of the named hardware.", color = Muted, style = MaterialTheme.typography.bodySmall)
                PresetManager.soundStyles.forEach { style ->
                    SoundStyleCard(style, selectedPreset == style.name) { applySoundStyle(style) }
                }
            }
            "Files" -> {
                SectionPanel("FILE ECHO • IMPORT") {
                    Text(selectedAudioUri?.lastPathSegment ?: "No audio file selected", color = Color.White)
                    Button(
                        onClick = { openAudioLauncher.launch(arrayOf("audio/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
                    ) { Text("PICK AUDIO FILE") }
                    Text("Supported: MP3, WAV, M4A/AAC and OGG where the selected codec is supported.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                SectionPanel("EFFECT PREVIEW") {
                    Text(fileMessage, color = if (fileMessage.contains("failed", true)) MicOff else Muted)
                    Button(
                        onClick = {
                            val uri = selectedAudioUri
                            if (uri != null && !fileBusy) scope.launch {
                                fileBusy = true
                                fileMessage = "Processing audio…"
                                previewPlayer?.stop()
                                previewPlayer = null
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        AudioFileProcessor.decodeAndProcess(
                                            context.contentResolver, uri, delayMs, feedback, echoLevel,
                                            reverbSize, reverbMix, reverbDecay,
                                            Equalizer(eq60, eq230, eq910, eq3600, eq14000),
                                            compressorOn, compressorAmount, noiseReduction, outputGain
                                        )
                                    }
                                    processedAudio = result
                                    fileMessage = "Processed ${"%.1f".format(result.durationSeconds)} seconds • Ready to preview/export"
                                } catch (error: Exception) {
                                    processedAudio = null
                                    fileMessage = "Processing failed: ${error.message ?: "unsupported audio"}"
                                } finally { fileBusy = false }
                            }
                        },
                        enabled = selectedAudioUri != null && !fileBusy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                    ) { Text(if (fileBusy) "PROCESSING…" else "APPLY DELAY + ECHO + REVERB", fontWeight = FontWeight.Bold) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val audio = processedAudio
                                if (audio != null) {
                                    previewPlayer?.stop()
                                    previewPlayer = PcmPreviewPlayer(audio.format.sampleRate, audio.format.channels, audio.samples).also { it.play() }
                                    fileMessage = "Playing processed preview"
                                }
                            },
                            enabled = processedAudio != null && !fileBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
                        ) { Text("PLAY PREVIEW") }
                        Button(
                            onClick = {
                                previewPlayer?.stop()
                                previewPlayer = null
                                fileMessage = "Preview stopped"
                            },
                            enabled = previewPlayer != null,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Color.White)
                        ) { Text("STOP") }
                    }
                }
                SectionPanel("EXPORT PROCESSED AUDIO") {
                    Text("Export uses the processed audio samples; the original file remains unchanged.", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { saveWavLauncher.launch("DDM_MAX_Echo.wav") },
                            enabled = processedAudio != null && !fileBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                        ) { Text("SAVE WAV") }
                        Button(
                            onClick = { saveMp3Launcher.launch("DDM_MAX_Echo.mp3") },
                            enabled = processedAudio != null && !fileBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                        ) { Text("SAVE MP3") }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth()
                .background(Panel, RoundedCornerShape(16.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Live", "FX", "Presets", "Files").forEach { tab ->
                NavigationChip(tab, selectedTab == tab, Modifier.weight(1f)) { selectedTab = tab }
            }
        }
        Text("MIC → EQ → DELAY → REVERB → STEREO OUTPUT", color = Accent, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun RotaryKnob(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChange: (Float) -> Unit
) {
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val progress = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)

    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Canvas(
            modifier = Modifier.size(124.dp)
                .pointerInput(range) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val span = range.endInclusive - range.start
                        val next = (currentValue - dragAmount.y * span / 220f).coerceIn(range.start, range.endInclusive)
                        currentOnValueChange(next)
                    }
                }
        ) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.39f
            drawCircle(color = Color(0xFF303030), radius = radius + 9.dp.toPx(), center = c)
            drawCircle(color = Color(0xFF101010), radius = radius, center = c)
            drawArc(
                color = Color(0xFF454545),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(c.x - radius - 5.dp.toPx(), c.y - radius - 5.dp.toPx()),
                size = androidx.compose.ui.geometry.Size((radius + 5.dp.toPx()) * 2f, (radius + 5.dp.toPx()) * 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = Accent,
                startAngle = 135f,
                sweepAngle = 270f * progress,
                useCenter = false,
                topLeft = Offset(c.x - radius - 5.dp.toPx(), c.y - radius - 5.dp.toPx()),
                size = androidx.compose.ui.geometry.Size((radius + 5.dp.toPx()) * 2f, (radius + 5.dp.toPx()) * 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            for (i in 0..10) {
                val angle = Math.toRadians((135.0 + i * 27.0))
                val inner = radius + 13.dp.toPx()
                val outer = radius + 18.dp.toPx()
                drawLine(
                    color = if (i / 10f <= progress) Accent else Color(0xFF666666),
                    start = Offset(c.x + cos(angle).toFloat() * inner, c.y + sin(angle).toFloat() * inner),
                    end = Offset(c.x + cos(angle).toFloat() * outer, c.y + sin(angle).toFloat() * outer),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            val pointerAngle = Math.toRadians(135.0 + 270.0 * progress)
            drawLine(
                color = Accent,
                start = c,
                end = Offset(
                    c.x + cos(pointerAngle).toFloat() * radius * 0.72f,
                    c.y + sin(pointerAngle).toFloat() * radius * 0.72f
                ),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = Color(0xFF3A3A3A), radius = 5.dp.toPx(), center = c)
        }
        Text(valueLabel, color = Accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
        Text("DRAG TO ADJUST", color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun SectionPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, color = Accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SliderControl(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White)
            Text(valueLabel, color = Accent, fontWeight = FontWeight.SemiBold)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = { Text(label, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Accent,
            selectedLabelColor = Color.Black,
            labelColor = Color.White
        )
    )
}

@Composable
private fun NavigationChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Accent else Color.Transparent
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Color.Black else Color.White,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
        }
    }
}

@Composable
private fun PresetQuickButtons(selected: String?, onSelect: (VocalPreset) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("VOCAL PRESETS", color = Accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetManager.presets.take(2).forEach { preset ->
                PresetButton(preset, selected == preset.name, Modifier.weight(1f)) { onSelect(preset) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetManager.presets.drop(2).forEach { preset ->
                PresetButton(preset, selected == preset.name, Modifier.weight(1f)) { onSelect(preset) }
            }
        }
    }
}

@Composable
private fun PresetButton(preset: VocalPreset, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Accent else PanelRaised,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Accent else Color(0xFF3A3A3A))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                preset.name.uppercase(),
                color = if (selected) Color.Black else Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun PresetCard(preset: VocalPreset, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color(0xFF123A29) else PanelRaised,
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, Accent) else null
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(preset.name, color = Color.White, fontWeight = FontWeight.Bold)
                Text(
                    "${preset.delayMs.toInt()} ms  •  FB ${(preset.feedback * 100).toInt()}%  •  RV ${(preset.reverbMix * 100).toInt()}%",
                    color = Muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(if (selected) "APPLIED ✓" else "APPLY", color = Accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SoundStyleCard(style: SoundStylePreset, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color(0xFF123A29) else PanelRaised,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Accent else Color(0xFF3A3A3A))
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(style.name, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (selected) "ACTIVE ✓" else "APPLY", color = Accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Text(style.description, color = Muted, style = MaterialTheme.typography.bodySmall)
            Text(
                "Delay ${style.delayMs.toInt()} ms  •  Echo ${(style.echoLevel * 100).toInt()}%  •  Reverb ${(style.reverbMix * 100).toInt()}%",
                color = Accent,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

private fun percent(value: Float) = "${(value * 100).toInt()}%"
private fun db(value: Float) = "${if (value > 0) "+" else ""}${"%.1f".format(value)} dB"

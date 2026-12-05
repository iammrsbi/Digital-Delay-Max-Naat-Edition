package com.idrish.delaymax

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.media.AudioManager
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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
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

private val Night = Color(0xFF030817)
private val Panel = Color(0xFF0A1930)
private val PanelRaised = Color(0xFF123653)
private val Accent = Color(0xFF25E8FF)
private val MicOff = Color(0xFFD83F69)
private val Muted = Color(0xFF9AB8CE)
private val Titanium = Color(0xFF10213D)
private val NeonBlue = Color(0xFF25E8FF)
private val IslamicGold = Color(0xFFF4C76B)
private val DelayModeMinRanges = linkedMapOf("S" to 12.5f, "M" to 50f, "L" to 200f)
private val DelayModeRanges = linkedMapOf("S" to 50f, "M" to 200f, "L" to 800f)

class MainActivity : ComponentActivity() {
    private var audioEngine: AudioEngine? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) audioEngine?.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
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
    val context = LocalContext.current
    var micOn by remember { mutableStateOf(false) }
    var outputMenuOpen by remember { mutableStateOf(false) }
    var voiceMenuOpen by remember { mutableStateOf(false) }
    var selectedOutputRoute by remember { mutableStateOf("SPEAKER") }
    var outputRouteMessage by remember { mutableStateOf("Phone speaker selected") }
    val audioManager = remember(context) {
        context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
    }
    var echoLevel by remember { mutableFloatStateOf(0.40f) }
    var delayMs by remember { mutableFloatStateOf(200f) }
    var selectedDelayMode by remember { mutableStateOf("M") }
    var screenLocked by remember { mutableStateOf(false) }
    var bypassOn by remember { mutableStateOf(false) }
    var holdActive by remember { mutableStateOf(false) }
    var holdRecording by remember { mutableStateOf(false) }
    var holdReady by remember { mutableStateOf(false) }
    val delayMinMs = DelayModeMinRanges[selectedDelayMode] ?: 200f
    val delayMaxMs = DelayModeRanges[selectedDelayMode] ?: 800f
    var feedback by remember { mutableFloatStateOf(0.30f) }
    var reverbMix by remember { mutableFloatStateOf(0.30f) }
    var reverbTypeLabel by remember { mutableStateOf("HALL") }
    var reverbSize by remember { mutableFloatStateOf(0.75f) }
    var reverbDecaySeconds by remember { mutableFloatStateOf(2.8f) }
    var leftDelayMs by remember { mutableFloatStateOf(320f) }
    var dualFeedback by remember { mutableFloatStateOf(0.35f) }
    var dualMix by remember { mutableFloatStateOf(0.40f) }
    var rightDelayMs by remember { mutableFloatStateOf(450f) }
    var compressorOn by remember { mutableStateOf(false) }
    var compressorAmount by remember { mutableFloatStateOf(0.5f) }
    var noiseReduction by remember { mutableFloatStateOf(0.25f) }
    var noiseGateOn by remember { mutableStateOf(false) }
    var outputGain by remember { mutableFloatStateOf(engine.outputGain) }
    var outputPeak by remember { mutableFloatStateOf(0f) }
    var tapBpm by remember { mutableIntStateOf(0) }
    var tapDivision by remember { mutableStateOf("Quarter") }
    val tapTimes = remember { mutableStateListOf<Long>() }
    var selectedTab by remember { mutableStateOf("Live") }
    var selectedPreset by remember { mutableStateOf<String?>(null) }
    var eq60 by remember { mutableFloatStateOf(0f) }
    var eq230 by remember { mutableFloatStateOf(0f) }
    var eq910 by remember { mutableFloatStateOf(0f) }
    var eq3600 by remember { mutableFloatStateOf(0f) }
    var eq14000 by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var selectedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var processedAudio by remember { mutableStateOf<ProcessedAudio?>(null) }
    var fileBusy by remember { mutableStateOf(false) }
    var fileMessage by remember { mutableStateOf("Choose an audio file (MP3, WAV, M4A, AAC or OGG; device codec support required)") }
    var previewPlayer by remember { mutableStateOf<PcmPreviewPlayer?>(null) }
    var previewPaused by remember { mutableStateOf(false) }
    var previewPositionMs by remember { mutableLongStateOf(0L) }
    var previewStatus by remember { mutableStateOf("Select a file, then apply effects") }
    // TEMP DEBUG: bhul kaa code — remove after final device validation.
    var bhulKaaCodeMessage by remember { mutableStateOf<String?>(null) }

    val openAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { /* Some document providers do not offer persistable grants. */ }
        }
        previewPlayer?.stop()
        previewPlayer = null
        previewPaused = false
        previewPositionMs = 0L
        processedAudio = null
        selectedAudioUri = uri
        previewStatus = if (uri != null) "File selected • Apply effects to prepare preview" else "No file selected"
        fileMessage = previewStatus
    }
    val saveWavLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val audio = processedAudio
        if (uri != null && audio != null) scope.launch {
            fileBusy = true
            try {
                withContext(Dispatchers.IO) {
                    AudioFileProcessor.save(context.contentResolver, uri, AudioFileProcessor.encodeWav(audio))
                }
                fileMessage = "WAV export saved successfully"
            } catch (error: Exception) {
                fileMessage = "Export failed: ${error.message ?: "unknown error"}"
            } finally { fileBusy = false }
        }
    }

    bhulKaaCodeMessage?.let { diagnostic ->
        AlertDialog(
            onDismissRequest = { bhulKaaCodeMessage = null },
            title = { Text("bhul kaa code • Diagnostic") },
            text = { Text(diagnostic) },
            confirmButton = { TextButton(onClick = { bhulKaaCodeMessage = null }) { Text("OK") } }
        )
    }

    DisposableEffect(previewPlayer) {
        onDispose { previewPlayer?.stop() }
    }

    LaunchedEffect(selectedDelayMode, delayMs, feedback, echoLevel, reverbMix, reverbSize, reverbDecaySeconds, leftDelayMs, rightDelayMs, dualFeedback, dualMix, compressorOn, compressorAmount, noiseReduction, noiseGateOn, outputGain, eq60, eq230, eq910, eq3600, eq14000, holdRecording, holdActive) {
        engine.setDualDelay(leftDelayMs, rightDelayMs, dualFeedback, dualMix)
        if (selectedDelayMode != "HOLD" && !holdRecording && !holdActive) engine.setPingPong(delayMs, feedback, echoLevel)
        // S/M/L are time ranges, not DSP modes. Do not switch out of HOLD while a loop is being captured/repeated.
        engine.setHallReverb(reverbSize, reverbMix, reverbDecaySeconds)
        engine.setCompressor(compressorOn, compressorAmount)
        engine.setNoiseReduction(if (noiseGateOn) noiseReduction else 0f)
        engine.noiseSuppressorEnabled = noiseGateOn
        engine.outputGain = outputGain
        engine.setEqualizer(Equalizer(eq60, eq230, eq910, eq3600, eq14000))
    }

    LaunchedEffect(micOn) {
        while (micOn) {
            outputPeak = engine.outputPeak
            delay(100)
        }
        outputPeak = 0f
    }

    LaunchedEffect(micOn, selectedOutputRoute) {
        while (micOn && selectedOutputRoute == "BLUETOOTH") {
            val bluetoothAvailable = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (android.os.Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
            outputRouteMessage = if (bluetoothAvailable) {
                "Bluetooth output device available • phone mic remains selected"
            } else {
                "Bluetooth disconnected • reconnect to use Bluetooth output"
            }
            delay(1000)
        }
    }

    LaunchedEffect(holdRecording, micOn) {
        while (holdRecording && micOn && !holdReady) {
            holdReady = engine.isHoldReady()
            if (!holdReady) delay(50)
        }
    }

    fun updateDelayFromTap() {
        if (tapBpm <= 0) return
        val beatMs = 60_000f / tapBpm.coerceAtLeast(1)
        val multiplier = when (tapDivision) {
            "Dotted 8th" -> 0.75f
            "Triplet" -> 2f / 3f
            else -> 1f
        }
        delayMs = (beatMs * multiplier).coerceIn(delayMinMs, delayMaxMs)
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
                updateDelayFromTap()
            }
        }
    }

    fun applyVocalPreset(preset: VocalPreset) {
        selectedPreset = preset.name
        selectedDelayMode = when {
            preset.delayMs <= 50f -> "S"
            preset.delayMs <= 200f -> "M"
            else -> "L"
        }
        delayMs = preset.delayMs.coerceIn(DelayModeMinRanges[selectedDelayMode]!!, DelayModeRanges[selectedDelayMode]!!)
        feedback = preset.feedback
        echoLevel = preset.echoLevel
        reverbMix = preset.reverbMix
        reverbSize = preset.roomSize
        reverbTypeLabel = preset.reverbTypeLabel
        reverbDecaySeconds = 0.4f + preset.reverbDecay * 3.3f
        eq60 = preset.equalizer.hz60
        eq230 = preset.equalizer.hz230
        eq910 = preset.equalizer.hz910
        eq3600 = preset.equalizer.hz3600
        eq14000 = preset.equalizer.hz14000
        engine.applyPreset(preset)
    }

    fun applySoundStyle(style: SoundStylePreset) {
        selectedPreset = style.name
        selectedDelayMode = when {
            style.delayMs <= 50f -> "S"
            style.delayMs <= 200f -> "M"
            else -> "L"
        }
        delayMs = style.delayMs.coerceIn(DelayModeMinRanges[selectedDelayMode]!!, DelayModeRanges[selectedDelayMode]!!)
        feedback = style.feedback
        echoLevel = style.echoLevel
        reverbMix = style.reverbMix
        reverbSize = style.roomSize
        reverbDecaySeconds = 0.4f + style.reverbDecay * 3.3f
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
            .background(Brush.verticalGradient(listOf(Color(0xFF020611), Color(0xFF071B34), Color(0xFF03101F))))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 66.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0B2948),
            shadowElevation = 22.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, IslamicGold.copy(alpha = 0.72f))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFF2B6A8D), Color(0xFF102E50), Color(0xFF061326))), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("DDM MAX", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
                    Text("IDRISH  •  DIGITAL DELAY PROCESSOR", color = NeonBlue, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(if (micOn) "● LIVE ACTIVE" else "● STANDBY", color = if (micOn) NeonBlue else Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text("۞  NEON ISLAMIC 3D GLOSSY  ۞", color = IslamicGold, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NavigationChip("LIVE", selectedTab == "Live", Modifier.weight(1f)) { selectedTab = "Live" }
            NavigationChip("FX", selectedTab == "FX", Modifier.weight(1f)) { selectedTab = "FX" }
            NavigationChip("PRESETS", selectedTab == "Presets", Modifier.weight(1f)) { selectedTab = "Presets" }
        }

        if (selectedTab == "Live") {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Panel.copy(alpha = 0.82f), RoundedCornerShape(18.dp))
                        .border(1.dp, IslamicGold.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text("LIVE MIC", color = NeonBlue, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    micOn = !micOn
                    onMicToggle(micOn)
                },
                modifier = Modifier.weight(1.2f).height(42.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (micOn) Accent else MicOff,
                    contentColor = if (micOn) Color.Black else Color.White
                ),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text(
                    if (micOn) "●  LIVE MIC ON" else "●  LIVE MIC OFF",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    onClick = { voiceMenuOpen = true },
                    enabled = selectedTab == "Live",
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF101F30),
                    border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("VOICE", color = NeonBlue, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelMedium)
                            Text("▾", color = NeonBlue, fontWeight = FontWeight.Black)
                        }
                        Text(
                            selectedPreset ?: "SELECT NAAT KHAWAN",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                        Box(Modifier.fillMaxWidth().height(3.dp).background(PanelRaised, RoundedCornerShape(3.dp))) {
                            Box(
                                Modifier.fillMaxWidth(if (selectedPreset == null) 0.12f else 1f)
                                    .height(3.dp).background(NeonBlue, RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
                DropdownMenu(expanded = voiceMenuOpen, onDismissRequest = { voiceMenuOpen = false }) {
                    PresetManager.naatKhawans.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.name) },
                            onClick = {
                                applyVocalPreset(preset)
                                voiceMenuOpen = false
                            }
                        )
                    }
                }
            }
        }
        if (selectedTab == "Live") {
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { outputMenuOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent)
                ) { Text("OUTPUT • " + if (selectedOutputRoute == "BLUETOOTH") "BLUETOOTH" else "PHONE SPEAKER") }
                DropdownMenu(expanded = outputMenuOpen, onDismissRequest = { outputMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("PHONE SPEAKER") },
                        onClick = {
                            selectedOutputRoute = "SPEAKER"
                            engine.outputRoute = "SPEAKER"
                            outputRouteMessage = "Phone speaker selected"
                            outputMenuOpen = false
                            if (micOn) { engine.stop(); engine.start(context) }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("BLUETOOTH") },
                        onClick = {
                            val bluetoothAvailable = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                    (android.os.Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER)
                            }
                            if (bluetoothAvailable) {
                                selectedOutputRoute = "BLUETOOTH"
                                engine.outputRoute = "BLUETOOTH"
                                outputRouteMessage = "Bluetooth output requested • Phone mic remains selected"
                                if (micOn) { engine.stop(); engine.start(context) }
                            } else {
                                outputRouteMessage = "No Bluetooth audio device connected"
                            }
                            outputMenuOpen = false
                        }
                    )
                }
                Text(outputRouteMessage, color = if (outputRouteMessage.startsWith("No Bluetooth")) IslamicGold else Muted, style = MaterialTheme.typography.labelSmall)
            }
        }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { bypassOn = !bypassOn; engine.setBypass(bypassOn) }, modifier = Modifier.weight(1.35f).height(42.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = if (bypassOn) Color(0xFFFFB000) else Accent, contentColor = Color.Black)) { Text(if (bypassOn) "BYPASS ON" else "PEDAL BYPASS", fontWeight = FontWeight.Black) }
                    Surface(modifier = Modifier.weight(1f).height(42.dp).pointerInput(screenLocked) { detectTapGestures(onLongPress = { screenLocked = !screenLocked }) }, shape = RoundedCornerShape(12.dp), color = if (screenLocked) Color(0xFF7A2D2D) else Titanium, border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Text(if (screenLocked) "LOCKED" else "HOLD TO LOCK", color = Color.White, fontWeight = FontWeight.Bold); Text("SCREEN LOCK", color = NeonBlue, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                if (screenLocked) {
                    Text("CONTROLS LOCKED • Emergency Pedal Bypass remains active. Press and hold SCREEN LOCK to unlock.", color = NeonBlue, style = MaterialTheme.typography.bodyMedium)
                } else {
                SectionPanel("DD-6 MODE SELECTOR • D.TIME RANGE") {
                    Text("Selected: $selectedDelayMode  •  D.TIME ${delayMinMs}–${delayMaxMs.toInt()} ms", color = NeonBlue, fontWeight = FontWeight.Bold)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(listOf("S", "M", "L", "HOLD")).forEach { rowModes ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowModes.forEach { mode ->
                                    val selected = selectedDelayMode == mode
                                    Button(onClick = { selectedDelayMode = mode; if (mode != "HOLD") { delayMs = delayMs.coerceIn(DelayModeMinRanges.getValue(mode), DelayModeRanges.getValue(mode)); holdActive = false; holdRecording = false; holdReady = false; engine.stopHoldRecording() } }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 3.dp, vertical = 10.dp), colors = ButtonDefaults.buttonColors(containerColor = if (selected) NeonBlue else PanelRaised, contentColor = if (selected) Color.Black else Color.White)) { Text(when (mode) { "S" -> "S • SHORT"; "M" -> "M • MEDIUM ★"; "L" -> "L • LONG"; "HOLD" -> "HOLD • LOOP"; else -> mode }, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }
                    if (selectedDelayMode != "HOLD") {
                        DigitalRangeControl("D.TIME", "${delayMs.toInt()} ms", delayMs, delayMinMs..delayMaxMs, maxOf(0.5f, delayMaxMs / 100f), Modifier.fillMaxWidth()) { delayMs = it }
                    }
                    if (selectedDelayMode == "HOLD") {
                        CollapsiblePanel("SHORT LOOP • RECORD / HOLD / REPEAT / STOP") {
                            Text(
                                when {
                                    !micOn -> "Turn MIC ON before recording the loop"
                                    holdActive -> "LOOP REPEATING • ${delayMs.toInt()} ms segment"
                                    holdReady -> "ONE DELAY PERIOD RECORDED • READY TO REPEAT"
                                    holdRecording -> "RECORDING • waiting for one full delay period"
                                    else -> "Press RECORD, then HOLD / REPEAT"
                                },
                                color = if (holdReady || holdActive) Accent else Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        holdActive = false
                                        holdReady = false
                                        holdRecording = true
                                        engine.beginHoldRecording(delayMs)
                                    },
                                    enabled = micOn,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
                                ) { Text("RECORD", fontWeight = FontWeight.Bold) }
                                Button(
                                    onClick = { engine.setHold(true); holdActive = true },
                                    enabled = holdReady && !holdActive,
                                    modifier = Modifier.weight(1.2f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = if (holdActive) Color(0xFFFFB000) else Accent, contentColor = Color.Black)
                                ) { Text(if (holdActive) "REPEATING" else "HOLD / REPEAT", fontWeight = FontWeight.Bold) }
                                Button(
                                    onClick = {
                                        engine.stopHoldRecording()
                                        holdActive = false
                                        holdRecording = false
                                        holdReady = false
                                    },
                                    modifier = Modifier.weight(0.8f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Color.White)
                                ) { Text("STOP", fontWeight = FontWeight.Bold) }
                            }
                            Text("Only one complete D.TIME segment is repeated; the unused maximum buffer is never looped.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("EFFECT CONTROLS", color = Muted, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Brush.linearGradient(listOf(Color(0xFF17456A), Color(0xFF0A1B31), Color(0xFF06101F))), RoundedCornerShape(20.dp))
                        .border(1.dp, IslamicGold.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        DigitalRangeControl("FEEDBACK", percent(feedback), feedback, 0f..0.9f, 0.05f, Modifier.weight(1f)) { feedback = it }
                        DigitalRangeControl("E.LEVEL", percent(echoLevel), echoLevel, 0f..1f, 0.05f, Modifier.weight(1f)) { echoLevel = it }
                    }
                }

                
                
                CollapsiblePanel("TAP TEMPO") {
                    Text(if (tapBpm > 0) "$tapBpm BPM  •  ${tapDivision.uppercase()} • ${delayMs.toInt()} ms" else "Tap in a steady rhythm to set delay time", color = Muted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ModeChip("QUARTER", tapDivision == "Quarter", Modifier.weight(1f)) { tapDivision = "Quarter"; updateDelayFromTap() }
                        ModeChip("DOTTED 8TH", tapDivision == "Dotted 8th", Modifier.weight(1f)) { tapDivision = "Dotted 8th"; updateDelayFromTap() }
                        ModeChip("TRIPLET", tapDivision == "Triplet", Modifier.weight(1f)) { tapDivision = "Triplet"; updateDelayFromTap() }
                    }
                    Button(onClick = ::registerTap, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                        Text("TAP TEMPO", fontWeight = FontWeight.ExtraBold)
                    }
                    TextButton(onClick = { tapTimes.clear(); tapBpm = 0 }) { Text("RESET TEMPO", color = Muted) }
                }
                
                
                
            }
                
                }
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Panel.copy(alpha = 0.82f), RoundedCornerShape(18.dp))
                        .border(1.dp, IslamicGold.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text("PICK FILE", color = IslamicGold, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)

                SectionPanel("FILE ECHO • IMPORT") {
                    Text(selectedAudioUri?.lastPathSegment ?: "No audio file selected", color = Color.White)
                    Button(
                        onClick = { openAudioLauncher.launch(arrayOf("audio/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
                    ) { Text("PICK AUDIO FILE") }
                    Text("Supported input: MP3, WAV, M4A/AAC and OGG where Android provides a decoder. Export: WAV only.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                SectionPanel("EFFECT PREVIEW") {
                    Text(
                        previewStatus,
                        color = when {
                            previewStatus.contains("error", true) || previewStatus.contains("failed", true) -> MicOff
                            previewStatus.startsWith("Playing") -> Accent
                            else -> Muted
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                    processedAudio?.let { audio ->
                        val durationMs = (audio.durationSeconds * 1000.0).toLong()
                        Text(
                            "${formatAudioTime(previewPositionMs.toDouble())} / ${formatAudioTime(durationMs.toDouble())}",
                            color = Accent,
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            progress = { if (durationMs > 0) (previewPositionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = Accent,
                            trackColor = PanelRaised
                        )
                    }
                    Button(
                        onClick = {
                            val uri = selectedAudioUri
                            if (uri == null) {
                                bhulKaaCodeMessage = "FILE PREVIEW NOT STARTED\\nReason: No audio file is selected. Tap PICK AUDIO FILE first, choose an MP3/WAV/M4A/AAC/OGG file, then tap APPLY FULL EFFECT CHAIN."
                            } else if (!fileBusy) {
                                bhulKaaCodeMessage = "APPLY FULL EFFECT CHAIN PRESSED\\nFile: ${uri.lastPathSegment ?: "Selected audio"}\\nStatus: Processing started. Keep this screen open; the result or exact error will appear here."
                                scope.launch {
                                fileBusy = true
                                previewStatus = "Processing audio…"
                                fileMessage = "Processing audio…"
                                previewPlayer?.stop()
                                previewPlayer = null
                                previewPaused = false
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        AudioFileProcessor.decodeAndProcess(
                                            context.contentResolver, uri, leftDelayMs, rightDelayMs, dualFeedback, dualMix,
                                            delayMs, feedback, echoLevel, reverbSize, reverbMix, reverbDecaySeconds,
                                            Equalizer(eq60, eq230, eq910, eq3600, eq14000),
                                            compressorOn, compressorAmount, if (noiseGateOn) noiseReduction else 0f, outputGain
                                        )
                                    }
                                    previewPlayer?.stop()
                                    previewPlayer = null
                                    previewPaused = false
                                    previewPositionMs = 0L
                                    processedAudio = result
                                    previewStatus = "Ready to play • ${formatAudioTime(result.durationSeconds * 1000.0)}"
                                    fileMessage = previewStatus
                                    bhulKaaCodeMessage = "FILE EFFECT PROCESSING SUCCESS ✓\\nDuration: ${formatAudioTime(result.durationSeconds * 1000.0)}\\nDecoded peak: ${(result.decodedStats.peak * 100f).toInt()}%\\nProcessed peak: ${(result.processedStats.peak * 100f).toInt()}%\\nProcessed RMS: ${"%.4f".format(result.processedStats.rms)}\\nNext: Tap PLAY PREVIEW and check the selected output."
                                } catch (error: Exception) {
                                    processedAudio = null
                                    previewStatus = "Processing failed • ${error.message ?: "Unsupported audio"}"
                                    fileMessage = previewStatus
                                    val root = generateSequence(error as Throwable?) { it.cause }.last()
                                    bhulKaaCodeMessage = "FILE EFFECT PROCESSING FAILED ✕\\nType: ${error.javaClass.name}\\nMessage: ${error.message ?: "No error message"}\\nRoot cause: ${root.javaClass.name}: ${root.message ?: "No details"}\\n\\nPossible checks: file permission, Android codec support, unsupported PCM format, or preview memory limit."
                                } finally { fileBusy = false }
                                }
                            }
                        },
                        enabled = !fileBusy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                    ) { Text(if (fileBusy) "PROCESSING…" else "APPLY FULL EFFECT CHAIN", fontWeight = FontWeight.Bold) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val audio = processedAudio
                                if (audio != null) {
                                    previewPlayer?.stop()
                                    previewPaused = false
                                    previewPositionMs = 0L
                                    previewStatus = "Playing preview"
                                    fileMessage = previewStatus
                                    try {
                                        val previewOutputDevice = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                                            if (selectedOutputRoute == "BLUETOOTH") {
                                                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                                    (android.os.Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER)
                                            } else {
                                                it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                                            }
                                        } ?: throw IllegalStateException(
                                            if (selectedOutputRoute == "BLUETOOTH") "Connect a Bluetooth audio device first"
                                            else "Phone speaker is not available"
                                        )
                                        previewPlayer = PcmPreviewPlayer(
                                            audio.format.sampleRate,
                                            audio.format.channels,
                                            audio.samples,
                                            preferredOutputDevice = previewOutputDevice,
                                            onProgress = { position ->
                                                scope.launch { previewPositionMs = position }
                                            },
                                            onComplete = {
                                                scope.launch {
                                                    previewPlayer = null
                                                    previewPaused = false
                                                    previewPositionMs = (audio.durationSeconds * 1000.0).toLong()
                                                    previewStatus = "Playback complete"
                                                    fileMessage = previewStatus
                                                }
                                            },
                                            onError = { message ->
                                                scope.launch {
                                                    previewPaused = false
                                                    previewStatus = "Playback error • $message"
                                                    fileMessage = previewStatus
                                                }
                                            }
                                        ).also { it.play() }
                                    } catch (error: Exception) {
                                        previewStatus = "Preview could not start • ${error.message ?: error.javaClass.simpleName}"
                                        fileMessage = previewStatus
                                        bhulKaaCodeMessage = "PLAY PREVIEW FAILED ✕\\n${error.javaClass.name}: ${error.message ?: "No details"}\\nSelected output: $selectedOutputRoute\\nCheck Bluetooth connection or phone speaker availability."
                                    }
                                }
                            },
                            enabled = processedAudio != null && !fileBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
                        ) { Text("PLAY PREVIEW") }
                        Button(
                            onClick = {
                                if (previewPaused) {
                                    previewPlayer?.resume()
                                    previewPaused = false
                                    previewStatus = "Playing preview"
                                } else {
                                    previewPlayer?.pause()
                                    previewPaused = true
                                    previewStatus = "Preview paused"
                                }
                                fileMessage = previewStatus
                            },
                            enabled = previewPlayer != null,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
                        ) { Text(if (previewPaused) "RESUME" else "PAUSE") }
                        Button(
                            onClick = {
                                previewPlayer?.stop()
                                previewPlayer = null
                                previewPaused = false
                                previewPositionMs = 0L
                                previewStatus = "Preview stopped"
                                fileMessage = previewStatus
                            },
                            enabled = previewPlayer != null,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Color.White)
                        ) { Text("STOP") }
                    }
                }
                CollapsiblePanel("ECHO CONTROLS • FILE MODE") {
                    Text("These are linked to Live Pedal settings. Changes here also update Page 1.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    SliderControl("D.TIME", "${delayMs.toInt()} ms", delayMs, delayMinMs..delayMaxMs) { delayMs = it }
                    SliderControl("FEEDBACK", percent(feedback), feedback, 0f..0.9f) { feedback = it }
                    SliderControl("E.LEVEL", percent(echoLevel), echoLevel, 0f..1f) { echoLevel = it }
                }
                CollapsiblePanel("EXPORT PROCESSED AUDIO") {
                    Text("WAV export only for now. MP3 export is temporarily unavailable; the original file remains unchanged.", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { saveWavLauncher.launch("DDM_MAX_Echo.wav") },
                            enabled = processedAudio != null && !fileBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                        ) { Text("SAVE WAV") }

                    }
                }
                CollapsiblePanel("MIC ANC / NOISE SUPPRESSION • FILE GATE") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (noiseGateOn) "MIC ANC ON" else "MIC ANC OFF", color = if (noiseGateOn) Accent else Muted, fontWeight = FontWeight.Bold)
                        Switch(checked = noiseGateOn, onCheckedChange = { noiseGateOn = it })
                    }
                    DigitalLevelControl("ANC LEVEL", noiseReduction, 0.05f) { noiseReduction = it }
                    Text("Mic: Android NoiseSuppressor when supported. Files: software noise reduction during processing. This is not headphone ANC.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                CollapsiblePanel("FIVE-BAND EQ • ±12 dB") {
                    SliderControl("60 Hz • BASS", db(eq60), eq60, -12f..12f) { eq60 = it }
                    SliderControl("230 Hz", db(eq230), eq230, -12f..12f) { eq230 = it }
                    SliderControl("910 Hz • MID", db(eq910), eq910, -12f..12f) { eq910 = it }
                    SliderControl("3.6 kHz", db(eq3600), eq3600, -12f..12f) { eq3600 = it }
                    SliderControl("14 kHz • TREBLE", db(eq14000), eq14000, -12f..12f) { eq14000 = it }
                }
                CollapsiblePanel("COMPRESSOR") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (compressorOn) "ON" else "OFF", color = if (compressorOn) Accent else Muted, fontWeight = FontWeight.Bold)
                        Switch(checked = compressorOn, onCheckedChange = { compressorOn = it })
                    }
                    SliderControl("AMOUNT", percent(compressorAmount), compressorAmount, 0f..1f) { compressorAmount = it }
                }
                CollapsiblePanel("DUAL DELAY • INDEPENDENT CHANNELS") {
                                    SliderControl("LEFT DELAY", "${leftDelayMs.toInt()} ms", leftDelayMs, 1f..1000f) { leftDelayMs = it }
                                    SliderControl("RIGHT DELAY", "${rightDelayMs.toInt()} ms", rightDelayMs, 1f..1000f) { rightDelayMs = it }
                                    SliderControl("FEEDBACK", percent(dualFeedback), dualFeedback, 0f..0.9f) { dualFeedback = it }
                                    SliderControl("MIX", percent(dualMix), dualMix, 0f..1f) { dualMix = it }
                                }
                CollapsiblePanel("PING PONG • STEREO MOVEMENT") {
                                    SliderControl("DELAY", "${delayMs.toInt()} ms", delayMs, delayMinMs..delayMaxMs) { delayMs = it }
                                    SliderControl("FEEDBACK", percent(feedback), feedback, 0f..0.9f) { feedback = it }
                                    Text("Echo alternates Left → Right → Left. Mix follows the ECHO control above.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                }
                CollapsiblePanel("$reverbTypeLabel REVERB • LAST IN CHAIN") {
                                    SliderControl("ROOM SIZE", percent(reverbSize), reverbSize, 0f..1f) { reverbSize = it }
                                    SliderControl("WET MIX", percent(reverbMix), reverbMix, 0f..1f) { reverbMix = it }
                                    Text("DRY MIX  ${((1f - reverbMix) * 100).toInt()}%", color = Muted, style = MaterialTheme.typography.bodySmall)
                                    SliderControl("DECAY", "${"%.1f".format(reverbDecaySeconds)} sec", reverbDecaySeconds, 0.5f..8f) { reverbDecaySeconds = it }
                                }
                CollapsiblePanel("MASTER OUTPUT • LEVEL MONITOR") {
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
                PresetQuickButtons(selectedPreset, ::applyVocalPreset)

            
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (selectedTab) {
                    "FX" -> {
                        SectionPanel("FIVE-BAND EQ • ±12 dB") {
                            SliderControl("60 Hz", db(eq60), eq60, -12f..12f) { eq60 = it }
                            SliderControl("230 Hz", db(eq230), eq230, -12f..12f) { eq230 = it }
                            SliderControl("910 Hz", db(eq910), eq910, -12f..12f) { eq910 = it }
                            SliderControl("3.6 kHz", db(eq3600), eq3600, -12f..12f) { eq3600 = it }
                            SliderControl("14 kHz", db(eq14000), eq14000, -12f..12f) { eq14000 = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { eq60 = 5f; eq230 = 3f; eq910 = 0f; eq3600 = 0f; eq14000 = 0f }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) { Text("BASS BOOST") }
                                Button(onClick = { eq60 = -2f; eq230 = -1f; eq910 = 1.5f; eq3600 = 3f; eq14000 = 1.5f }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) { Text("CLEAR VOICE") }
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
                        PresetManager.presets.forEach { preset -> PresetCard(preset, selectedPreset == preset.name) { applyVocalPreset(preset) } }
                        Text("SOUND STYLE", color = Accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Inspired tonal starting points — not exact copies of the named hardware.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        PresetManager.soundStyles.forEach { style -> SoundStyleCard(style, selectedPreset == style.name) { applySoundStyle(style) } }
                    }
                }
            }
        }
        Text(if (selectedTab == "Live") "LIVE MIC  •  FILE PREVIEW  •  PORTRAIT CONSOLE" else selectedTab.uppercase(), color = Accent, style = MaterialTheme.typography.labelSmall)
    }
}

private fun formatAudioTime(milliseconds: Double): String {
    val totalSeconds = (milliseconds / 1000.0).toInt().coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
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
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Canvas(
            modifier = Modifier.size(76.dp)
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
private fun CollapsiblePanel(
    title: String,
    expandedByDefault: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember(title) { mutableStateOf(expandedByDefault) }
    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF173C5B), Color(0xFF0B1A31), Color(0xFF071326))), RoundedCornerShape(16.dp))
            .border(1.dp, Color(0xFF25E8FF).copy(alpha = 0.65f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 2.dp, horizontal = 0.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (expanded) "−" else "+", color = Accent, fontWeight = FontWeight.ExtraBold)
            }
        }
        if (expanded) content()
    }
}

@Composable
private fun SectionPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF194567), Color(0xFF0B1B32), Color(0xFF071326))), RoundedCornerShape(18.dp)).border(1.dp, Color(0xFF25E8FF).copy(alpha = 0.7f), RoundedCornerShape(18.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = Accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun DigitalRangeControl(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    modifier: Modifier = Modifier,
    onChange: (Float) -> Unit
) {
    Column(
        modifier = modifier.padding(horizontal = 3.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            Text(valueLabel, color = Accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = PanelRaised)
        )
    }
}

@Composable
private fun DigitalLevelControl(
    label: String,
    value: Float,
    step: Float,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Button(
            onClick = { onChange((value - step).coerceIn(0f, 1f)) },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
        ) { Text("−", style = MaterialTheme.typography.titleLarge) }
        Text("${(value * 100).toInt()}%", color = Accent, fontWeight = FontWeight.ExtraBold)
        Button(
            onClick = { onChange((value + step).coerceIn(0f, 1f)) },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Accent)
        ) { Text("+", style = MaterialTheme.typography.titleLarge) }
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
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = PanelRaised)
        )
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

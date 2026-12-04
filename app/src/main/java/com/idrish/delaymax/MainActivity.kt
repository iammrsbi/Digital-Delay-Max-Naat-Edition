package com.idrish.delaymax

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

private val Night = Color(0xFF0B100D)
private val Panel = Color(0xFF19231C)
private val PanelRaised = Color(0xFF222E25)
private val Accent = Color(0xFF63E879)
private val MicOff = Color(0xFFE34B4B)
private val Muted = Color(0xFFAAB6AC)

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
    var delayMode by remember { mutableStateOf(DelayProcessor.Mode.SINGLE) }
    var selectedTab by remember { mutableStateOf("Live") }
    var selectedPreset by remember { mutableStateOf<String?>(null) }
    var eq60 by remember { mutableFloatStateOf(0f) }
    var eq230 by remember { mutableFloatStateOf(0f) }
    var eq910 by remember { mutableFloatStateOf(0f) }
    var eq3600 by remember { mutableFloatStateOf(0f) }
    var eq14000 by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(delayMode, delayMs, feedback, echoLevel, reverbMix, eq60, eq230, eq910, eq3600, eq14000) {
        engine.setDelay(delayMode, delayMs, feedback, echoLevel)
        engine.reverbProcessor.mix = reverbMix
        engine.setEqualizer(Equalizer(eq60, eq230, eq910, eq3600, eq14000))
    }

    fun applyVocalPreset(preset: VocalPreset) {
        selectedPreset = preset.name
        delayMode = DelayProcessor.Mode.SINGLE
        delayMs = preset.delayMs
        feedback = preset.feedback
        echoLevel = preset.echoLevel
        reverbMix = preset.reverbMix
        eq60 = preset.equalizer.hz60
        eq230 = preset.equalizer.hz230
        eq910 = preset.equalizer.hz910
        eq3600 = preset.equalizer.hz3600
        eq14000 = preset.equalizer.hz14000
        engine.applyPreset(preset)
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Night).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("DIGITAL DELAY MAX", color = Accent, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            Text("NAAT EDITION  •  LIVE VOCAL PROCESSOR", color = Muted, style = MaterialTheme.typography.labelMedium)
        }

        // Main microphone control: red means OFF, green means ON.
        Button(
            onClick = {
                micOn = !micOn
                onMicToggle(micOn)
            },
            modifier = Modifier.fillMaxWidth().height(76.dp),
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (micOn) Accent else MicOff,
                contentColor = Color.White
            )
        ) {
            Text(if (micOn) "●  MIC ON" else "●  MIC OFF", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        when (selectedTab) {
            "Live" -> {
                SectionPanel("LIVE CONTROLS") {
                    SliderControl("Echo Level", percent(echoLevel), echoLevel, 0f..1f) { echoLevel = it }
                    SliderControl("Delay Time", "${delayMs.toInt()} ms", delayMs, 0f..1000f) { delayMs = it }
                    SliderControl("Feedback", percent(feedback), feedback, 0f..0.9f) { feedback = it }
                    SliderControl("Reverb Mix", percent(reverbMix), reverbMix, 0f..1f) { reverbMix = it }
                    Text("Delay mode", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModeChip("Single", delayMode == DelayProcessor.Mode.SINGLE, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.SINGLE }
                        ModeChip("Dual", delayMode == DelayProcessor.Mode.DUAL, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.DUAL }
                        ModeChip("Ping Pong", delayMode == DelayProcessor.Mode.PING_PONG, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.PING_PONG }
                    }
                }
                PresetQuickButtons(selectedPreset, ::applyVocalPreset)
            }
            "FX" -> {
                SectionPanel("FIVE-BAND EQ  •  ±12 dB") {
                    SliderControl("60 Hz", db(eq60), eq60, -12f..12f) { eq60 = it }
                    SliderControl("230 Hz", db(eq230), eq230, -12f..12f) { eq230 = it }
                    SliderControl("910 Hz", db(eq910), eq910, -12f..12f) { eq910 = it }
                    SliderControl("3.6 kHz", db(eq3600), eq3600, -12f..12f) { eq3600 = it }
                    SliderControl("14 kHz", db(eq14000), eq14000, -12f..12f) { eq14000 = it }
                }
                SectionPanel("REVERB SPACE") {
                    Text("Choose a room character from the preset buttons. Room size and decay are set by presets.", color = Muted)
                    PresetQuickButtons(selectedPreset, ::applyVocalPreset)
                }
            }
            "Presets" -> {
                Text("VOCAL PRESETS", color = Accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                PresetManager.presets.forEach { preset ->
                    PresetCard(preset, selectedPreset == preset.name) { applyVocalPreset(preset) }
                }
            }
            "Files" -> {
                SectionPanel("FILE ECHO") {
                    Text("Audio file import, playback preview and WAV/MP3 export are not implemented in this build yet.", color = Muted)
                    Text("Supported target formats: MP3, M4A, AAC, OGG and WAV.", color = Muted)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Live", "FX", "Presets", "Files").forEach { tab ->
                NavigationChip(
                    label = tab,
                    selected = selectedTab == tab,
                    modifier = Modifier.weight(1f)
                ) { selectedTab = tab }
            }
        }
        Text("SIGNAL: MIC → EQ → DELAY → REVERB → STEREO OUTPUT", color = Accent, style = MaterialTheme.typography.labelSmall)
        Text("Headphones recommended during live monitoring to reduce acoustic feedback.", color = Muted, style = MaterialTheme.typography.bodySmall)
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
        Text("ONE-TOUCH VOCAL PRESETS", color = Accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        PresetManager.presets.forEach { preset ->
            PresetCard(preset, selected == preset.name) { onSelect(preset) }
        }
    }
}

@Composable
private fun PresetCard(preset: VocalPreset, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color(0xFF263D2B) else PanelRaised,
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

private fun percent(value: Float) = "${(value * 100).toInt()}%"
private fun db(value: Float) = "${if (value > 0) "+" else ""}${"%.1f".format(value)} dB"

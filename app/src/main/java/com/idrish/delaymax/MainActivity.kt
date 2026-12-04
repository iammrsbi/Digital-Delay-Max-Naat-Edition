package com.idrish.delaymax

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

private val Night = Color(0xFF101512)
private val Panel = Color(0xFF1B241E)
private val Accent = Color(0xFF65E572)

class MainActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) audioEngine?.start(this)
    }
    private var audioEngine: AudioEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioEngine = AudioEngine()
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = Night) {
                    LiveScreen(audioEngine!!) { enabled ->
                        if (enabled) {
                            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (granted) audioEngine?.start(this) else permission.launch(Manifest.permission.RECORD_AUDIO)
                        } else audioEngine?.stop()
                    }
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
private fun LiveScreen(engine: AudioEngine, onMicToggle: (Boolean) -> Unit) {
    var micOn by remember { mutableStateOf(false) }
    var echo by remember { mutableFloatStateOf(0.35f) }
    var delayMs by remember { mutableFloatStateOf(200f) }
    var feedback by remember { mutableFloatStateOf(0.25f) }
    var reverb by remember { mutableFloatStateOf(0.20f) }
    var tab by remember { mutableStateOf("Live") }
    var delayMode by remember { mutableStateOf(DelayProcessor.Mode.SINGLE) }

    // Keep DSP parameters in sync with the controls, including before the mic starts.
    LaunchedEffect(delayMode, delayMs, feedback, echo, reverb) {
        engine.setDelay(delayMode, delayMs, feedback, echo)
        engine.reverbProcessor.mix = reverb
    }

    Column(
        Modifier.fillMaxSize().background(Night).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Text("DIGITAL DELAY MAX", color = Accent, style = MaterialTheme.typography.titleLarge)
        Text("NAAT EDITION • LIVE VOCAL PROCESSOR", color = Color.LightGray)
        Button(
            onClick = { micOn = !micOn; onMicToggle(micOn) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (micOn) Accent else Panel,
                contentColor = if (micOn) Color.Black else Color.White
            )
        ) { Text(if (micOn) "MIC ON" else "MIC OFF") }

        Text("Delay Type", color = Color.White)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DelayModeButton("Single", delayMode == DelayProcessor.Mode.SINGLE, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.SINGLE }
            DelayModeButton("Dual", delayMode == DelayProcessor.Mode.DUAL, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.DUAL }
            DelayModeButton("Ping Pong", delayMode == DelayProcessor.Mode.PING_PONG, Modifier.weight(1f)) { delayMode = DelayProcessor.Mode.PING_PONG }
        }
        SliderControl("Delay Time", "${delayMs.toInt()} ms", delayMs, 0f, 1000f) { delayMs = it }
        SliderControl("Feedback", "${(feedback * 100).toInt()}%", feedback, 0f, 0.9f) { feedback = it }
        SliderControl("Delay Mix", "${(echo * 100).toInt()}%", echo, 0f, 1f) { echo = it }
        SliderControl("Reverb Mix", "${(reverb * 100).toInt()}%", reverb, 0f, 1f) { reverb = it }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("Live", "FX", "Presets", "Files").forEach { name ->
                Button(
                    onClick = { tab = name },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (tab == name) Accent else Panel,
                        contentColor = if (tab == name) Color.Black else Color.White
                    )
                ) { Text(name) }
            }
        }
        Text("Selected: $tab", color = Color.LightGray)
        Text("Audio chain: MIC → 5-BAND EQ → DELAY → REVERB → OUTPUT", color = Accent)
        Text("Headphones recommended to prevent speaker-to-mic feedback.", color = Color.Gray)
    }
}

@Composable
private fun DelayModeButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Accent else Panel,
            contentColor = if (selected) Color.Black else Color.White
        )
    ) { Text(label) }
}

@Composable
private fun SliderControl(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White)
            Text(valueLabel, color = Accent)
        }
        Slider(value = value, onValueChange = onChange, valueRange = valueRange)
    }
}

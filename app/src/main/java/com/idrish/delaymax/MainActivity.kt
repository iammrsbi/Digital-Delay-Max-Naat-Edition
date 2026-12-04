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
                    LiveScreen { enabled ->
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
private fun LiveScreen(onMicToggle: (Boolean) -> Unit) {
    var micOn by remember { mutableStateOf(false) }
    var echo by remember { mutableFloatStateOf(0.35f) }
    var delay by remember { mutableFloatStateOf(0.20f) }
    var feedback by remember { mutableFloatStateOf(0.25f) }
    var reverb by remember { mutableFloatStateOf(0.20f) }
    var tab by remember { mutableStateOf("Live") }
    Column(Modifier.fillMaxSize().background(Night).padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text("DIGITAL DELAY MAX", color = Accent, style = MaterialTheme.typography.titleLarge)
        Text("NAAT EDITION • LIVE VOCAL PROCESSOR", color = Color.LightGray)
        Button(
            onClick = { micOn = !micOn; onMicToggle(micOn) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (micOn) Accent else Panel, contentColor = if (micOn) Color.Black else Color.White)
        ) { Text(if (micOn) "MIC ON" else "MIC OFF") }
        SliderControl("Echo Level", echo) { echo = it }
        SliderControl("Delay Time", delay) { delay = it }
        SliderControl("Feedback", feedback) { feedback = it }
        SliderControl("Reverb Mix", reverb) { reverb = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("Live", "FX", "Presets", "Files").forEach { name ->
                Button(onClick = { tab = name }, colors = ButtonDefaults.buttonColors(containerColor = if (tab == name) Accent else Panel, contentColor = if (tab == name) Color.Black else Color.White)) { Text(name) }
            }
        }
        Text("Selected: " + tab, color = Color.LightGray)
        Text("Initial UI scaffold — DSP and file workflows are next.", color = Color.Gray)
    }
}

@Composable
private fun SliderControl(label: String, value: Float, onChange: (Float) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label + "  " + (value * 100).toInt() + "%", color = Color.White)
        Slider(value = value, onValueChange = onChange)
    }
}

package com.pdns.switcher.device

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

private fun vibratorOf(ctx: Context): Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        ctx.getSystemService(Vibrator::class.java)
    }

@Composable
fun VibrationTest() {
    val ctx = LocalContext.current
    val vibrator = remember { vibratorOf(ctx) }
    DisposableEffect(vibrator) { onDispose { runCatching { vibrator?.cancel() } } }
    val has = vibrator?.hasVibrator() == true
    val amplitude = has && vibrator.hasAmplitudeControl()

    fun buzz(effect: VibrationEffect) {
        runCatching {
            vibrator?.cancel()
            vibrator?.vibrate(effect)
        }
    }

    Section("Vibration motor") {
        InfoRow("Vibrator", if (has) "Present" else "Not found")
        InfoRow("Amplitude control", if (amplitude) "Yes, strength can vary" else "No, on or off only", last = true)
    }
    Section("Try it", "If you feel nothing, check that touch vibration isn't turned off in Settings › Sound and vibration.") {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = has, onClick = { buzz(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) }, modifier = Modifier.weight(1f)) { Text("Short") }
            FilledTonalButton(enabled = has, onClick = { buzz(VibrationEffect.createOneShot(800, VibrationEffect.DEFAULT_AMPLITUDE)) }, modifier = Modifier.weight(1f)) { Text("Long") }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = has, onClick = { buzz(VibrationEffect.createWaveform(longArrayOf(0, 80, 120, 80), -1)) }, modifier = Modifier.weight(1f)) { Text("Double") }
            Button(
                enabled = has,
                onClick = {
                    val timings = longArrayOf(0, 150, 100, 150, 100, 150, 250, 500)
                    if (amplitude) {
                        buzz(VibrationEffect.createWaveform(timings, intArrayOf(0, 60, 0, 140, 0, 255, 0, 200), -1))
                    } else {
                        buzz(VibrationEffect.createWaveform(timings, -1))
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Pattern") }
        }
        if (amplitude) {
            Text(
                "Pattern gets stronger with each buzz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

private data class SensorReading(val labels: List<String>, val unit: String)

private fun readingOf(type: Int): SensorReading = when (type) {
    Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_GRAVITY -> SensorReading(listOf("X", "Y", "Z"), "m/s²")
    Sensor.TYPE_ACCELEROMETER_UNCALIBRATED -> SensorReading(listOf("X", "Y", "Z", "Bias X", "Bias Y", "Bias Z"), "m/s²")
    Sensor.TYPE_GYROSCOPE -> SensorReading(listOf("X", "Y", "Z"), "rad/s")
    Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> SensorReading(listOf("X", "Y", "Z", "Drift X", "Drift Y", "Drift Z"), "rad/s")
    Sensor.TYPE_MAGNETIC_FIELD -> SensorReading(listOf("X", "Y", "Z"), "µT")
    Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> SensorReading(listOf("X", "Y", "Z", "Bias X", "Bias Y", "Bias Z"), "µT")
    Sensor.TYPE_LIGHT -> SensorReading(listOf("Light"), "lx")
    Sensor.TYPE_PROXIMITY -> SensorReading(listOf("Distance"), "cm")
    Sensor.TYPE_PRESSURE -> SensorReading(listOf("Pressure"), "hPa")
    Sensor.TYPE_AMBIENT_TEMPERATURE -> SensorReading(listOf("Temperature"), "°C")
    Sensor.TYPE_RELATIVE_HUMIDITY -> SensorReading(listOf("Humidity"), "%")
    Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> SensorReading(listOf("X", "Y", "Z", "Scalar", "Accuracy (rad)"), "")
    Sensor.TYPE_GAME_ROTATION_VECTOR -> SensorReading(listOf("X", "Y", "Z", "Scalar"), "")
    else -> SensorReading(emptyList(), "")
}

private fun blockedReason(type: Int): String? = when (type) {
    Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_STEP_DETECTOR -> "Needs activity permission"
    Sensor.TYPE_HEART_RATE, Sensor.TYPE_HEART_BEAT -> "Needs body sensors permission"
    else -> null
}

@Composable
fun SensorTest() {
    val ctx = LocalContext.current
    val manager = remember { ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val sensors = remember { manager?.getSensorList(Sensor.TYPE_ALL).orEmpty().sortedWith(compareBy({ it.type }, { it.name })) }
    var open by rememberSaveable { mutableIntStateOf(-1) }

    Section("${sensors.size} sensors", "Tap a sensor to see live readings. Move or cover the phone to watch them change.") {
        if (sensors.isEmpty()) InfoRow("Sensors", "None found", last = true)
        sensors.forEachIndexed { i, sensor ->
            val blocked = blockedReason(sensor.type)
            Column(
                Modifier.fillMaxWidth().clickable { open = if (open == i) -1 else i }.padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(sensor.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${DeviceMath.sensorTypeName(sensor.stringType, sensor.type)} · ${sensor.vendor}" + if (sensor.isWakeUpSensor) " · wake-up" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(if (open == i) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }
                if (open == i && manager != null) {
                    if (blocked != null) {
                        Text(blocked, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                        Text(
                            "This sensor only reports to apps that have that permission. FTTools doesn't ask for it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        SensorLive(manager, sensor)
                    }
                }
            }
            if (i != sensors.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
    }
}

@Composable
private fun SensorLive(manager: SensorManager, sensor: Sensor) {
    var values by remember(sensor) { mutableStateOf<FloatArray?>(null) }
    var registered by remember(sensor) { mutableStateOf(true) }
    DisposableEffect(sensor) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                values = event.values.copyOf()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        registered = sensor.reportingMode != Sensor.REPORTING_MODE_ONE_SHOT &&
            runCatching { manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) }.getOrDefault(false)
        onDispose { manager.unregisterListener(listener) }
    }
    val reading = readingOf(sensor.type)
    Column(Modifier.padding(top = 6.dp)) {
        val v = values
        when {
            !registered && sensor.reportingMode == Sensor.REPORTING_MODE_ONE_SHOT ->
                Text("This sensor fires once on an event, so it has no live reading.", style = MaterialTheme.typography.bodySmall)
            !registered -> Text("The phone didn't allow reading this sensor.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            v == null -> Text(
                if (sensor.reportingMode == Sensor.REPORTING_MODE_ON_CHANGE) "Waiting for a change…" else "Waiting for a reading…",
                style = MaterialTheme.typography.bodySmall,
            )
            else -> v.forEachIndexed { i, value ->
                val label = reading.labels.getOrNull(i) ?: "Value ${i + 1}"
                val unit = if (i < reading.labels.size && !label.startsWith("Accuracy")) reading.unit else ""
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(
                        String.format(Locale.US, "%.3f", value) + if (unit.isNotEmpty()) " $unit" else "",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        Text(
            "Range ${fmt(sensor.maximumRange)} · resolution ${fmt(sensor.resolution)} · ${fmt(sensor.power)} mA",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private fun fmt(v: Float): String = String.format(Locale.US, "%.4g", v)

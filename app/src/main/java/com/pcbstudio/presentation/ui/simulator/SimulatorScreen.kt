package com.pcbstudio.presentation.ui.simulator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.engine.spice.Element
import com.pcbstudio.engine.spice.Sample
import com.pcbstudio.engine.spice.SpiceSimulator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** RC low-pass demo with a virtual oscilloscope. Not yet connected to the project schematic. */
@Composable
fun SimulatorScreen() {
    var resistanceK by rememberSaveable { mutableFloatStateOf(1f) }
    val samples by produceState(emptyList<Sample>(), resistanceK) {
        value = withContext(Dispatchers.Default) {
            SpiceSimulator(listOf(
                Element.VoltageSource("in", "0") { t -> if (t % 0.01 < 0.005) 5.0 else 0.0 },
                Element.Resistor("in", "out", resistanceK * 1000.0),
                Element.Capacitor("out", "0", 1e-6),
            )).transient(0.03, 1e-5) { !isActive }
        }
    }
    val input = MaterialTheme.colorScheme.secondary
    val output = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(stringResource(R.string.demo_circuit))
        Text(String.format(Locale.US, "R = %.1f kΩ, C = 1 µF", resistanceK))
        Slider(resistanceK, { resistanceK = it }, valueRange = 0.1f..10f)
        Canvas(Modifier.fillMaxWidth().height(260.dp)) {
            if (samples.size < 2) return@Canvas
            fun plot(node: String, color: androidx.compose.ui.graphics.Color) {
                samples.zipWithNext().forEachIndexed { i, (a, b) ->
                    fun point(s: Sample, k: Int) = Offset(
                        size.width * k / samples.size,
                        size.height * (1f - (s.volts.getValue(node).toFloat() + 0.5f) / 6f),
                    )
                    drawLine(color, point(a, i), point(b, i + 1), 3f)
                }
            }
            plot("in", input)
            plot("out", output)
        }
    }
}

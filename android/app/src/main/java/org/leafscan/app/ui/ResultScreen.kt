package org.leafscan.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.leafscan.app.ml.DiseaseClass
import org.leafscan.app.ml.Prediction
import kotlin.math.roundToInt

@Composable
fun ResultScreen(
    image: Bitmap,
    prediction: Prediction,
    onScanAgain: () -> Unit,
    onTreatment: (DiseaseClass) -> Unit,
    onHome: () -> Unit,
) {
    val imageBitmap = remember(image) { image.asImageBitmap() }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Image(
                imageBitmap, contentDescription = "Scanned leaf",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)),
            )

            val top = prediction.top
            when {
                prediction.abstain || top == null -> AbstainCard(prediction.confidence)
                top.isHealthy -> VerdictCard("Looks healthy", "No disease detected", prediction.confidence, healthy = true)
                else -> VerdictCard(top.name, top.code, prediction.confidence, healthy = false)
            }

            Text("All results", style = MaterialTheme.typography.titleMedium)
            prediction.probabilities.forEach { (cls, p) -> ProbabilityRow(cls.name, p) }

            Text(
                "Decision support only, not a lab diagnosis. If unsure, ask your local extension officer. " +
                    "Analysed on this phone in ${prediction.inferenceMs} ms.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (top != null && !top.isHealthy && !prediction.abstain) {
                Button(onClick = { onTreatment(top) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("See treatment steps")
                }
            }
            OutlinedButton(onClick = onScanAgain, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Scan another leaf")
            }
            TextButton(onClick = onHome, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Home") }
        }
    }
}

@Composable
private fun VerdictCard(title: String, subtitle: String, confidence: Float, healthy: Boolean) {
    val colors = if (healthy) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    }
    Card(colors = colors, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text(subtitle, style = MaterialTheme.typography.labelLarge)
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Confidence ${pct(confidence)}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AbstainCard(confidence: Float) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("Not sure", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "The best match is only ${pct(confidence)} likely, so no diagnosis is given. Try again with:\n" +
                    "• one cassava leaf filling the frame\n• daylight, no strong shadows\n• the camera held steady",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ProbabilityRow(label: String, p: Float) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(pct(p), style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

private fun pct(p: Float) = "${(p * 100).roundToInt()}%"

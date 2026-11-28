package org.leafscan.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.leafscan.app.ml.DiseaseClass

@Composable
fun AnalyzingScreen() {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text("Checking the leaf…")
        }
    }
}

/** Placeholder until the curated treatment protocols (Layer 2) land. */
@Composable
fun TreatmentScreen(disease: DiseaseClass, onBack: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(disease.name, style = MaterialTheme.typography.headlineSmall)
            Text(
                "Step-by-step treatment for ${disease.code} will appear here, from curated and cited " +
                    "extension-service protocols, with progress saved on the phone.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = onBack) { Text("Back to result") }
        }
    }
}

@Composable
fun ErrorScreen(message: String, onHome: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(message, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onHome) { Text("Back") }
            }
        }
    }
}

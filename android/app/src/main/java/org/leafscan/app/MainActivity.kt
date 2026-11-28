package org.leafscan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.leafscan.app.ui.AnalyzingScreen
import org.leafscan.app.ui.CameraScreen
import org.leafscan.app.ui.ErrorScreen
import org.leafscan.app.ui.HomeScreen
import org.leafscan.app.ui.LeafScanTheme
import org.leafscan.app.ui.ResultScreen
import org.leafscan.app.ui.TreatmentScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LeafScanTheme {
                val screen by vm.screen.collectAsStateWithLifecycle()
                BackHandler(enabled = screen != Screen.Home) { vm.back() }

                when (val s = screen) {
                    Screen.Home -> HomeScreen(onScan = vm::openCamera, onPicked = vm::onGalleryPicked)
                    Screen.Camera -> CameraScreen(onCaptured = vm::onPhotoCaptured, onCancel = vm::home)
                    Screen.Analyzing -> AnalyzingScreen()
                    is Screen.Result -> ResultScreen(
                        image = s.image,
                        prediction = s.prediction,
                        onScanAgain = vm::openCamera,
                        onTreatment = vm::openTreatment,
                        onHome = vm::home,
                    )
                    is Screen.Treatment -> TreatmentScreen(disease = s.disease, onBack = { vm.back() })
                    is Screen.Error -> ErrorScreen(message = s.message, onHome = vm::home)
                }
            }
        }
    }
}

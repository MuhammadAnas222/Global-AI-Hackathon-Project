package org.leafscan.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.leafscan.app.ml.DiseaseClass
import org.leafscan.app.ml.ImageLoader
import org.leafscan.app.ml.LeafClassifier
import org.leafscan.app.ml.Prediction

sealed interface Screen {
    data object Home : Screen
    data object Camera : Screen
    data object Analyzing : Screen
    data class Result(val image: Bitmap, val prediction: Prediction) : Screen
    data class Treatment(val disease: DiseaseClass) : Screen
    data class Error(val message: String) : Screen
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val classifier by lazy { LeafClassifier(app) }

    private val _screen = MutableStateFlow<Screen>(Screen.Home)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private var lastResult: Screen.Result? = null

    fun openCamera() { _screen.value = Screen.Camera }

    fun onPhotoCaptured(bitmap: Bitmap) = analyze { bitmap }

    fun onGalleryPicked(uri: Uri) = analyze { ImageLoader.fromUri(getApplication(), uri) }

    fun openTreatment(disease: DiseaseClass) { _screen.value = Screen.Treatment(disease) }

    /** System back: Treatment -> Result -> Home. Returns false when already on Home. */
    fun back(): Boolean {
        _screen.value = when (_screen.value) {
            Screen.Home -> return false
            is Screen.Treatment -> lastResult ?: Screen.Home
            else -> Screen.Home
        }
        return true
    }

    fun home() { _screen.value = Screen.Home }

    private fun analyze(load: () -> Bitmap) {
        _screen.value = Screen.Analyzing
        viewModelScope.launch {
            _screen.value = try {
                withContext(Dispatchers.Default) {
                    val bmp = load()
                    Screen.Result(bmp, classifier.classify(bmp))
                }.also { lastResult = it }
            } catch (e: Exception) {
                Screen.Error(e.message ?: "Something went wrong")
            }
        }
    }

    override fun onCleared() {
        classifier.close()
    }
}

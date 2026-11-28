# LeafScan (Android)

Offline cassava leaf disease scanner. Kotlin, Jetpack Compose, CameraX, LiteRT.

## Build

Needs the exported model at `../model/cassava_mobilevit_s_fp32.tflite` (from `ml/export_tflite.py`
or the Colab notebook). The build copies it and `../ml/model_meta.json` into the APK's assets.

```
./gradlew :app:assembleDebug                    # fp32 model (default)
./gradlew :app:assembleDebug -PleafModel=int8   # quantised model
./gradlew :app:installDebug                     # install on a connected phone (USB debugging on)
```

Or open this `android/` folder in Android Studio.

Toolchain: AGP 9.5, Gradle 9.9, compileSdk 37.2, minSdk 26 (Android 8.0).

## How it fits together

| File | What it does |
|---|---|
| `ml/LeafClassifier.kt` | Loads `model.tflite`, resizes to 256x256 (squash, like training), runs it, applies temperature + abstain threshold from `model_meta.json` |
| `ml/ImageLoader.kt` | Gallery decode with EXIF rotation |
| `MainViewModel.kt` | Screen state; runs inference off the main thread |
| `ui/CameraScreen.kt` | CameraX preview + capture with a square framing guide |
| `ui/ResultScreen.kt` | Verdict, "not sure" card, all class probabilities |
| `ui/OtherScreens.kt` | Treatment placeholder (Layer 2 goes here), loading, error |

Re-running calibration only changes `ml/model_meta.json`; rebuild the app to pick it up. No re-export needed.

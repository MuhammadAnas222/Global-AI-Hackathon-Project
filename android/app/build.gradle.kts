import com.android.build.api.variant.ApplicationAndroidComponentsExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "org.leafscan.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "org.leafscan.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Keep the model uncompressed so LiteRT can memory-map it straight from the APK.
    androidResources { noCompress += "tflite" }
}

// ---- ML assets: copied from the repo at build time (the .tflite is git-ignored) ----
// Which model to ship: -PleafModel=int8 to use the quantised one. Default fp32.
val modelVariant = (findProperty("leafModel") as String?) ?: "fp32"
val repoRoot = rootProject.layout.projectDirectory.dir("..")

abstract class SyncMlAssets : DefaultTask() {
    @get:InputFile abstract val model: RegularFileProperty
    @get:InputFile abstract val meta: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile
        out.deleteRecursively(); out.mkdirs()
        model.get().asFile.copyTo(out.resolve("model.tflite"))
        meta.get().asFile.copyTo(out.resolve("model_meta.json"))
    }
}

val syncMlAssets = tasks.register<SyncMlAssets>("syncMlAssets") {
    val modelFile = repoRoot.file("model/cassava_mobilevit_s_$modelVariant.tflite")
    doFirst {
        require(modelFile.asFile.exists()) {
            "Missing ${modelFile.asFile}. Run ml/export_tflite.py (or download it from Colab) first."
        }
    }
    model.set(modelFile)
    meta.set(repoRoot.file("ml/model_meta.json"))
}

extensions.getByType<ApplicationAndroidComponentsExtension>().onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(syncMlAssets, SyncMlAssets::outputDir)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
    implementation(libs.androidx.exifinterface)

    implementation(libs.litert)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
}


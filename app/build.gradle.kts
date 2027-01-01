plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
}

// true: Run installs a second, empty Spendwise next to the real one. Used for the demo video.
// false: Run updates the real app, as always.
val demo = false

// Firebase needs the name of the second app too, so its settings file is copied with that name
val demoSettings = file("src/debug/google-services.json")
if (demo) {
    val text = file("google-services.json").readText()
        .replace("\"com.jigss.spendwise\"", "\"com.jigss.spendwise.demo\"")
    if (!demoSettings.exists() || demoSettings.readText() != text) {
        demoSettings.parentFile.mkdirs()
        demoSettings.writeText(text)
    }
} else {
    demoSettings.delete()
}

android {
    namespace = "com.jigss.spendwise"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.jigss.spendwise"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            if (demo) applicationIdSuffix = ".demo"
        }
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation("androidx.compose.material:material-icons-extended")

    // Login and backup
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    // AI for Split. App Check makes sure that only this app can use it.
    implementation(libs.firebase.ai)
    implementation(libs.firebase.appcheck)
    // Only in the test version on your own phone, never in a release
    debugImplementation(libs.firebase.appcheck.debug)
}

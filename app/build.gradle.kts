plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val useFirebaseEmulators = providers.gradleProperty("studybuddyFirebaseEmulators")
    .map { it == "true" }.getOrElse(false)

fun firebaseEmulatorPort(property: String, defaultPort: Int): Int = providers.gradleProperty(property)
    .map { value ->
        require(value.toIntOrNull() in 1..65535) { "$property must be a valid TCP port" }
        value.toInt()
    }.getOrElse(defaultPort)

// Emulator builds use their own Firebase options and must not initialize live services.
if (!useFirebaseEmulators && file("google-services.json").isFile) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.studybuddy.app"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.studybuddy.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("int", "FIREBASE_AUTH_EMULATOR_PORT", "9099")
        buildConfigField("int", "FIRESTORE_EMULATOR_PORT", "8080")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes.getByName("debug") {
        buildConfigField("boolean", "USE_FIREBASE_EMULATORS", useFirebaseEmulators.toString())
        if (useFirebaseEmulators) {
            buildConfigField("int", "FIREBASE_AUTH_EMULATOR_PORT", firebaseEmulatorPort("studybuddyAuthEmulatorPort", 9099).toString())
            buildConfigField("int", "FIRESTORE_EMULATOR_PORT", firebaseEmulatorPort("studybuddyFirestoreEmulatorPort", 8080).toString())
        }
    }
    buildTypes.getByName("release") {
        buildConfigField("boolean", "USE_FIREBASE_EMULATORS", "false")
    }
}

dependencies {
    implementation(platform(libs.firebase.bom))
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.trend2.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.trend2.app"
        minSdk = 26
        targetSdk = 35
        // Increment APP_VERSION_CODE for every installable release.
        versionCode = providers.gradleProperty("APP_VERSION_CODE").orNull?.toIntOrNull() ?: 40
        versionName = providers.gradleProperty("APP_VERSION_NAME").orNull ?: "0.2.38"
    }

    signingConfigs {
        create("release") {
            val releaseStoreFile = providers.gradleProperty("RELEASE_STORE_FILE").orNull
            if (!releaseStoreFile.isNullOrBlank()) {
                storeFile = file(releaseStoreFile)
                storePassword = providers.gradleProperty("RELEASE_STORE_PASSWORD").orNull
                keyAlias = providers.gradleProperty("RELEASE_KEY_ALIAS").orNull
                keyPassword = providers.gradleProperty("RELEASE_KEY_PASSWORD").orNull
            }
        }
    }
    buildTypes {
        getByName("release") {
            val releaseStoreFile = providers.gradleProperty("RELEASE_STORE_FILE").orNull
            if (!releaseStoreFile.isNullOrBlank()) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Never silently produce an unsigned release APK when release signing is absent.
tasks.configureEach {
    if (name == "packageRelease") {
        doFirst {
            val requiredSigningProperties = listOf(
                "RELEASE_STORE_FILE",
                "RELEASE_STORE_PASSWORD",
                "RELEASE_KEY_ALIAS",
                "RELEASE_KEY_PASSWORD"
            )
            val missing = requiredSigningProperties.filter { providers.gradleProperty(it).orNull.isNullOrBlank() }
            if (missing.isNotEmpty()) {
                throw GradleException("Refusing to package an unsigned Release APK. Missing release signing properties: ${missing.joinToString()}")
            }
        }
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sendro.share"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sendro.share"
        minSdk = 29
        targetSdk = 35
        // CI supplies a monotonically increasing code for every published preview.
        versionCode = providers.gradleProperty("sendroVersionCode").orNull?.toIntOrNull() ?: 1
        versionName = providers.gradleProperty("sendroVersionName").orNull ?: "0.1.0-dev"
    }

    val releaseStoreFilePath = providers.gradleProperty("SENDRO_KEYSTORE_FILE").orNull
    val releaseStorePassword = providers.gradleProperty("SENDRO_KEYSTORE_PASSWORD").orNull
    val releaseKeyAlias = providers.gradleProperty("SENDRO_KEY_ALIAS").orNull
    val releaseKeyPassword = providers.gradleProperty("SENDRO_KEY_PASSWORD").orNull
    val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // With a keystore, produce a signed production build. Without one, produce
            // unsigned APK/AAB artifacts for the owner to sign before publishing.
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}

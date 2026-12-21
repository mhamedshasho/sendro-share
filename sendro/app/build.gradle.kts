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

    signingConfigs {
        create("release") {
            val storeFilePath = providers.gradleProperty("SENDRO_KEYSTORE_FILE").orNull
            val storePasswordValue = providers.gradleProperty("SENDRO_KEYSTORE_PASSWORD").orNull
            val keyAliasValue = providers.gradleProperty("SENDRO_KEY_ALIAS").orNull
            val keyPasswordValue = providers.gradleProperty("SENDRO_KEY_PASSWORD").orNull
            if (!storeFilePath.isNullOrBlank() &&
                !storePasswordValue.isNullOrBlank() &&
                !keyAliasValue.isNullOrBlank() &&
                !keyPasswordValue.isNullOrBlank()
            ) {
                storeFile = file(storeFilePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            // A production release must be signed with the owner's persistent upload key.
            // CI preview builds use debug; the publishing workflow refuses to publish those.
            signingConfig = signingConfigs.getByName("release")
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

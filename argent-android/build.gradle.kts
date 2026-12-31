import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.android.gms.oss-licenses-plugin")
}

// Firebase configuration is supplied outside source control for each release environment.
if (file("google-services.json").isFile) {
    pluginManager.apply("com.google.gms.google-services")
    pluginManager.apply("com.google.firebase.crashlytics")
}

android {
    namespace = "com.argent.android"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.argent.android"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 110
        versionName = "1.1.0"
        // SHA-256 of the release signing certificate (with Play App Signing: the "app signing key" one).
        val signerSha256 = (providers.gradleProperty("ARGENT_SIGNER_SHA256").orNull
            ?: System.getenv("ARGENT_SIGNER_SHA256")).orEmpty().replace(":", "").trim().lowercase()
        buildConfigField("String", "SIGNER_SHA256", "\"$signerSha256\"")
        // Release builds block screenshots; -PARGENT_ALLOW_SCREENSHOTS=true is only for recording a demo.
        val allowScreenshots = providers.gradleProperty("ARGENT_ALLOW_SCREENSHOTS").orNull == "true"
        buildConfigField("boolean", "ALLOW_SCREENSHOTS", allowScreenshots.toString())
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/INDEX.LIST"
    }
    signingConfigs {
        val uploadStoreFile = providers.gradleProperty("ARGENT_UPLOAD_STORE_FILE").orNull
            ?: System.getenv("ARGENT_UPLOAD_STORE_FILE")
        val uploadStorePassword = providers.gradleProperty("ARGENT_UPLOAD_STORE_PASSWORD").orNull
            ?: System.getenv("ARGENT_UPLOAD_STORE_PASSWORD")
        val uploadKeyAlias = providers.gradleProperty("ARGENT_UPLOAD_KEY_ALIAS").orNull
            ?: System.getenv("ARGENT_UPLOAD_KEY_ALIAS")
        val uploadKeyPassword = providers.gradleProperty("ARGENT_UPLOAD_KEY_PASSWORD").orNull
            ?: System.getenv("ARGENT_UPLOAD_KEY_PASSWORD")
        if (listOf(uploadStoreFile, uploadStorePassword, uploadKeyAlias, uploadKeyPassword).all { !it.isNullOrBlank() }) {
            create("playUpload") {
                storeFile = file(uploadStoreFile!!)
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }
    buildTypes {
        debug {
            manifestPlaceholders["allowCleartextTraffic"] = "true"
            // Emulator default. Physical device over Wi-Fi: -PARGENT_DEBUG_GATEWAY_URL=http://<PC-LAN-IP>:8080
            // (or use `adb reverse tcp:8080 tcp:8080` and http://127.0.0.1:8080).
            val debugGatewayUrl = providers.gradleProperty("ARGENT_DEBUG_GATEWAY_URL").orNull
                ?: System.getenv("ARGENT_DEBUG_GATEWAY_URL")
                ?: "http://10.0.2.2:8080"
            buildConfigField("String", "GATEWAY_URL", "\"${debugGatewayUrl.trim().trimEnd('/')}\"")
        }
        release {
            manifestPlaceholders["allowCleartextTraffic"] = "false"
            // Public HTTPS address of the gateway, supplied at build time: -PARGENT_GATEWAY_URL=https://... or the same env var.
            val gatewayUrl = providers.gradleProperty("ARGENT_GATEWAY_URL").orNull
                ?: System.getenv("ARGENT_GATEWAY_URL")
                ?: "https://gateway-address-not-set.invalid"
            buildConfigField("String", "GATEWAY_URL", "\"${gatewayUrl.trim().trimEnd('/')}\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingConfigs.findByName("playUpload") != null) {
                signingConfig = signingConfigs.getByName("playUpload")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget("17")
    }
}

dependencies {
    implementation(project(":argent-client-core")) {
        // The desktop/server logging backend includes servlet-only classes that R8 cannot resolve on Android.
        exclude(group = "ch.qos.logback", module = "logback-classic")
    }
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    // On-device news headline translation (EN <-> TR); the model is downloaded once at first use.
    implementation("com.google.mlkit:translate:17.0.3")
    implementation(platform("com.google.firebase:firebase-bom:35.1.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.android.gms:play-services-oss-licenses:17.5.2")
    if (file("google-services.json").isFile) {
        implementation("com.google.firebase:firebase-crashlytics")
    }

    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("io.ktor:ktor-client-core:3.0.1")
    implementation("io.ktor:ktor-client-cio:3.0.1")
    implementation("io.ktor:ktor-client-content-negotiation:3.0.1")
    implementation("io.ktor:ktor-client-websockets:3.0.1")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.1")

    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.register("validatePlayUploadSigning") {
    group = "verification"
    description = "Checks that a release Android App Bundle will be signed with the configured upload key."
    doLast {
        val storeFile = providers.gradleProperty("ARGENT_UPLOAD_STORE_FILE").orNull
            ?: System.getenv("ARGENT_UPLOAD_STORE_FILE")
        val storePassword = providers.gradleProperty("ARGENT_UPLOAD_STORE_PASSWORD").orNull
            ?: System.getenv("ARGENT_UPLOAD_STORE_PASSWORD")
        val keyAlias = providers.gradleProperty("ARGENT_UPLOAD_KEY_ALIAS").orNull
            ?: System.getenv("ARGENT_UPLOAD_KEY_ALIAS")
        val keyPassword = providers.gradleProperty("ARGENT_UPLOAD_KEY_PASSWORD").orNull
            ?: System.getenv("ARGENT_UPLOAD_KEY_PASSWORD")
        check(!storeFile.isNullOrBlank() && file(storeFile).isFile && !storePassword.isNullOrBlank() &&
            !keyAlias.isNullOrBlank() && !keyPassword.isNullOrBlank()) {
            "Configure the Play upload keystore through local Gradle properties or environment variables before building bundleRelease."
        }
    }
}

tasks.register("validateGatewayUrl") {
    group = "verification"
    description = "Checks that a release build points at a public HTTPS gateway address."
    doLast {
        val url = (providers.gradleProperty("ARGENT_GATEWAY_URL").orNull ?: System.getenv("ARGENT_GATEWAY_URL")).orEmpty().trim()
        check(url.startsWith("https://") && !url.contains("10.0.2.2") && !url.contains("localhost") && !url.contains("127.0.0.1")) {
            "Set ARGENT_GATEWAY_URL to the public https:// gateway address (Gradle property or environment variable) before building a release."
        }
    }
}

tasks.matching { it.name == "bundleRelease" }.configureEach {
    dependsOn("validatePlayUploadSigning")
    dependsOn("validateGatewayUrl")
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn("validateGatewayUrl")
}

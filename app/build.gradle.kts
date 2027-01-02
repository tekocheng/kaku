plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Apply google-services only when Firebase config is present so FOSS/CI builds without it still pass.
val googleServicesFile = file("google-services.json")
if (googleServicesFile.isFile) {
    apply(plugin = "com.google.gms.google-services")
    // Skip debug Firebase generation unless com.dev.bootkit.debug is registered in google-services.json.
    if (!googleServicesFile.readText().contains("\"com.dev.bootkit.debug\"")) {
        tasks.matching { it.name == "processDebugGoogleServices" }.configureEach {
            enabled = false
        }
    }
}

android {
    namespace = "com.dev.bootkit"
    compileSdk = 37

    val baseVersion = "1.0.2"
    val overrideVersionName = (project.findProperty("versionName") as? String)?.trim()?.takeIf { it.isNotEmpty() }
    val overrideVersionCode = (project.findProperty("versionCode") as? String)?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    defaultConfig {
        applicationId = "com.dev.bootkit"
        minSdk = 26
        targetSdk = 35
        versionCode = overrideVersionCode ?: 20
        versionName = overrideVersionName ?: baseVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        localeFilters += listOf("en")
    }

    val ksFile = System.getenv("BOOTKIT_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
    val ksPass = System.getenv("BOOTKIT_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    val keyAliasEnv = System.getenv("BOOTKIT_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val keyPassEnv = System.getenv("BOOTKIT_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    val anySigningEnv = listOf(ksFile, ksPass, keyAliasEnv, keyPassEnv).any { it != null }
    val allSigningEnv = listOf(ksFile, ksPass, keyAliasEnv, keyPassEnv).all { it != null }
    if (anySigningEnv && !allSigningEnv) {
        error("Incomplete BOOTKIT_* signing environment variables; set all four or none.")
    }

    signingConfigs {
        if (allSigningEnv) {
            create("release") {
                storeFile = file(ksFile!!)
                storePassword = ksPass
                keyAlias = keyAliasEnv
                keyPassword = keyPassEnv
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (allSigningEnv) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
        disable += setOf(
            "GradleDependency",
            "AndroidGradlePluginVersion",
            "NewerVersionAvailable",
            "OldTargetApi",
        )
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.activity:activity-compose:1.13.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("com.google.android.gms:play-services-base:18.11.1")
    implementation("com.google.firebase:firebase-messaging:26.0.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
}

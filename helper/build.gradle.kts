import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val signingValues = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .map { keystoreProps.getProperty(it).orEmpty() }
val hasSharedKey = signingValues.all { it.isNotBlank() }

android {
    namespace = "com.trolldroid.helper"
    compileSdk = 36
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.trolldroid.helper"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (hasSharedKey) {
            create("shared") {
                storeFile = rootProject.file(signingValues[0].trim())
                storePassword = signingValues[1]
                keyAlias = signingValues[2].trim()
                keyPassword = signingValues[3]
            }
        }
    }

    buildTypes {
        val shared = signingConfigs.findByName("shared") ?: signingConfigs.getByName("debug")
        debug { signingConfig = shared }
        release {
            signingConfig = shared
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        aidl = true
        compose = true
        prefab = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

base { archivesName.set("TrollDroidHelper") }

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":common"))
    implementation(libs.androidx.core.ktx)
    implementation("io.github.vvb2060.ndk:boringssl:20250114")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.83")
    implementation("org.conscrypt:conscrypt-android:2.6.3")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation("androidx.compose.foundation:foundation")
    implementation(libs.androidx.activity.compose)
}

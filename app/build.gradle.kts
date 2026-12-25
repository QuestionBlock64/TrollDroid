import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

abstract class BundleHelperApkTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val helperApkFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun bundle() {
        val apks = helperApkFiles.files.flatMap { file ->
            when {
                !file.exists() -> emptyList()
                file.isDirectory -> file.listFiles { child ->
                    child.isFile && child.extension.equals("apk", ignoreCase = true)
                }.orEmpty().toList()
                file.isFile && file.extension.equals("apk", ignoreCase = true) -> listOf(file)
                else -> emptyList()
            }
        }
        check(apks.size == 1) {
            "Expected one TrollDroid Helper APK from ${helperApkFiles.files}, found ${apks.size}"
        }
        val output = outputDirectory.file("trolldroid-helper.apk").get().asFile
        output.parentFile.mkdirs()
        apks.single().copyTo(output, overwrite = true)
    }
}

val sharedKeystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val sharedSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .map { sharedKeystoreProperties.getProperty(it).orEmpty() }
val hasSharedSigning = sharedSigning.all(String::isNotBlank)

android {
    namespace = "com.qb.trolldroid"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.qb.trolldroid"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasSharedSigning) {
            create("shared") {
                storeFile = rootProject.file(sharedSigning[0].trim())
                storePassword = sharedSigning[1]
                keyAlias = sharedSigning[2].trim()
                keyPassword = sharedSigning[3]
            }
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.findByName("shared") ?: signingConfigs.getByName("debug") }
        release {
            signingConfig = signingConfigs.findByName("shared") ?: signingConfigs.getByName("debug")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":common"))
    implementation("com.android.tools.build:apksig:9.5.3")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.83")
    implementation("androidx.datastore:datastore-preferences:1.2.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation("androidx.compose.material:material-icons-extended")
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
}

// Ship the separate Helper APK inside each TrollDroid variant so it can offer
// an install action when the user installed TrollDroid first.
androidComponents {
    onVariants(selector().all()) { variant ->
        val helperBuildType = requireNotNull(variant.buildType)
        val helperBuildTypeTaskSuffix = helperBuildType.replaceFirstChar { character -> character.titlecase() }
        val variantTaskName = variant.name.replaceFirstChar { it.titlecase() }
        val helperTask = tasks.register<BundleHelperApkTask>("bundle${variantTaskName}HelperApk") {
            dependsOn(project(":helper").tasks.named("assemble$helperBuildTypeTaskSuffix"))
            helperApkFiles.from(
                project(":helper").layout.buildDirectory.dir("outputs/apk/$helperBuildType")
            )
        }
        variant.sources.assets?.addGeneratedSourceDirectory(
            helperTask,
            BundleHelperApkTask::outputDirectory
        )
    }
}

import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val keysDir = rootProject.file("keys")
val releaseKeyProps = Properties().apply {
    val file = keysDir.resolve("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

val appVersion = "1.5.2"
val appVersionCode = appVersion.split('.').map(String::toInt).let { (major, minor, patch) ->
    require(major in 1..99 && minor in 1..9 && patch in 1..9) { "Version must be x.y.z with major 1-99, minor 1-9, patch 1-9" }
    major * 100 + minor * 10 + patch
}

android {
    namespace = "com.pdns.switcher"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.pdns.switcher"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersion
    }

    signingConfigs {
        getByName("debug") {
            storeFile = keysDir.resolve("debug.keystore")
        }
        create("release") {
            if (!releaseKeyProps.isEmpty) {
                storeFile = keysDir.resolve(releaseKeyProps.getProperty("storeFile"))
                storePassword = releaseKeyProps.getProperty("storePassword")
                keyAlias = releaseKeyProps.getProperty("keyAlias")
                keyPassword = releaseKeyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/NOTICE.md", "META-INF/LICENSE.md")
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    val camerax = "1.7.0"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-mlkit-vision:$camerax")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    implementation("androidx.media3:media3-transformer:1.8.0")
    implementation("androidx.media3:media3-common:1.8.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    testImplementation("junit:junit:4.13.2")
}

val keptApkCount = 3

fun apkVersionCode(apk: File): Int =
    apk.name.split('-').getOrNull(1)?.split('.')?.mapNotNull(String::toIntOrNull)
        ?.takeIf { it.size == 3 }
        ?.let { (major, minor, patch) -> major * 100 + minor * 10 + patch }
        ?: 0

listOf("debug", "release").forEach { buildType ->
    val variant = buildType.replaceFirstChar { it.uppercase() }
    val outputDir = rootProject.layout.buildDirectory.dir(buildType)
    val copyApk = tasks.register<Copy>("copy${variant}Apk") {
        from(layout.buildDirectory.dir("outputs/apk/$buildType"))
        include("*.apk")
        rename { "FTTools-$appVersion-$buildType.apk" }
        into(outputDir)
        doLast {
            outputDir.get().asFile
                .listFiles { f -> f.name.startsWith("FTTools-") && f.name.endsWith("-$buildType.apk") }
                .orEmpty()
                .sortedWith(compareByDescending<File> { apkVersionCode(it) }.thenByDescending { it.lastModified() })
                .drop(keptApkCount)
                .forEach { it.delete() }
        }
    }
    tasks.matching { it.name == "assemble$variant" }.configureEach { finalizedBy(copyApk) }
}

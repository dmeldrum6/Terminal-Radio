plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fm.grid.radio"
    compileSdk = 36

    defaultConfig {
        applicationId = "fm.grid.radio"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        textReport = true // build/reports/lint-results-debug.txt, printed by CI
    }

    // The web UI is the repository's own index.html, copied in at build time
    // (see copyWebUi below), so the app and the website never drift apart.
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/webui"))
}

val copyWebUi by tasks.registering(Copy::class) {
    description = "Copies the web UI (../../index.html) into the app's assets."
    from(rootProject.file("../index.html"))
    into(layout.buildDirectory.dir("generated/webui"))
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.named("preBuild") { dependsOn(copyWebUi) }

dependencies {
    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.core:core-ktx:1.17.0") // 1.20 needs compileSdk 37 and AGP 9
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.webkit:webkit:1.18.0")
}

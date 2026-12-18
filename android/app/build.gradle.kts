plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fm.grid.radio"
    compileSdk = 35

    defaultConfig {
        applicationId = "fm.grid.radio"
        minSdk = 26
        targetSdk = 35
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
    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        textReport = true
        textOutput = file("stdout") // show findings in the build log (and CI)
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
tasks.named("preBuild") { dependsOn(copyWebUi) }

dependencies {
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}

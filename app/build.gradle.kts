plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// GitHub Actions sets GITHUB_RUN_NUMBER, so every build gets a higher version and installs as an update.
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
// The experimental channel (branch "experimental") installs as its own app beside the normal one:
// another id, its own name, its own settings. Normal builds are unchanged.
val experimental = System.getenv("APP_CHANNEL") == "experimental"

android {
    namespace = "app.tiinyremote"
    // 36: Android 16. Its changes for apps that target it were checked (5.8.20): edge to edge without an opt-out (the
    // app never opted out), predictive back (only BackHandler is used, no onBackPressed or back key), no fixed
    // orientation or size (ignored on tablets anyway), no elegantTextHeight, no scheduleAtFixedRate.
    compileSdk = 36

    defaultConfig {
        applicationId = if (experimental) "app.tiinyremote.exp" else "app.tiinyremote"
        manifestPlaceholders["appLabel"] = if (experimental) "Tiiny Remote Exp" else "Tiiny Remote"
        manifestPlaceholders["appIcon"] = if (experimental) "@mipmap/ic_launcher_exp" else "@mipmap/ic_launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber
        // The workflows set APP_VERSION (5.9.N is build 463+N; 5.8.N was 298+N; 5.7.N was 276+N; 5.6.N was 257+N; 5.4.N was build 222+N, from 5.4.7; 5.4.0–5.4.6 were 221+N; 5.3.N was 201+N).
        versionName = System.getenv("APP_VERSION") ?: "3.0.$buildNumber-local"
    }

    // It only identifies this personal app; it protects nothing else.
    // The signing key lives only in the repo's Actions secrets (SIGNING_KEYSTORE_B64 and SIGNING_PASSWORD);
    // nothing secret is kept in the code. Without them the build stops instead of signing with another key.
    signingConfigs {
        create("release") {
            val store = System.getenv("SIGNING_STORE_FILE")
            if (!store.isNullOrBlank()) {
                storeFile = file(store)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = System.getenv("SIGNING_ALIAS") ?: "tiinyremote"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 (5.8.20): unused code and resources left out, the rest optimised. Names stay as they are
            // (-dontobfuscate in proguard-rules.pro), so the log and bug reports read the same as before. Every native
            // library (all ABIs) stays in.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        // The same as release, signed with the debug key: CI installs it on an emulator and opens every page (check.yml).
        create("smoke") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    buildFeatures {
        compose = true
    }

    // Android's own checks (a separate CI job): a report, not a stop.
    lint {
        abortOnError = false
        checkReleaseBuilds = false
        textReport = true
        textOutput = file("build/lint.txt")
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // JavaMail and its activation library both bring these.
            excludes += "/META-INF/{LICENSE.md,NOTICE.md,LICENSE.txt,NOTICE.txt}"
            // Bouncy Castle and JSch are multi-release jars: their Java-9 manifests collide.
            excludes += "/META-INF/versions/*/OSGI-INF/MANIFEST.MF"
        }
    }
}

// pdfbox-android brings an older Bouncy Castle (bcprov-jdk15to18): the newer one (for JSch's quantum-safe SSH) serves both.
configurations.all {
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    // The video player (5.8.50): Android's own video view showed AV1 clips black, with their sound.
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // The optional daily check for a newer Tiiny Remote.
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    // Settings → Privacy → App lock (fingerprint, face or the phone's screen lock).
    implementation("androidx.biometric:biometric:1.4.0")
    // biometric brings Fragment 1.2.5, whose FragmentActivity refuses the request codes of the ActivityResult API
    // (every picker, camera and file chooser failed): the current Fragment has no such check.
    implementation("androidx.fragment:fragment-ktx:1.8.9")

    // Automations: reading email over IMAP (read-only).
    implementation("com.sun.mail:android-mail:1.6.7")
    implementation("com.sun.mail:android-activation:1.6.7")

    // SSH client used to run "tiiny login" on the NAS.
    implementation("com.github.mwiede:jsch:0.2.26")
    // Bouncy Castle: JSch's quantum-safe SSH key exchanges (ML-KEM-768, NTRU Prime) need it on Android.
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    // Conscrypt in a newer version than Android's own: TLS with the quantum-safe key exchange X25519MLKEM768 (Tls.kt).
    implementation("org.conscrypt:conscrypt-android:2.9.0")
    // Drawing an SVG as an image for the Gallery (Create → Vectorise, 5.8.95): Android has no SVG drawing of its own.
    implementation("com.caverock:androidsvg-aar:1.4")
    // Reading PDFs attached in Chat (text only, on the phone).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Automated checks of the app's own calculations (speed and quality tests, sorting, load ahead), run on every
    // build: a failing check stops the release. org.json for real (Android's own is only a stub off the phone).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Starting the app in a test (Robolectric): a crash at start shows in CI, not on the phone.
    testImplementation("org.robolectric:robolectric:4.16")
    // Screen tests: the app's screens driven as a person would (ScreenTest.kt), on Robolectric.
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.work:work-testing:2.10.5")
}

// Each automated check by name in the build log, and the full reason when one fails.
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

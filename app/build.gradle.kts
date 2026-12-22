/*
 * app/build.gradle.kts — ProsumerChat
 * !!! File này dễ conflict — ai thêm dependency phải báo nhóm trước !!!
 *
 * SETUP FIREBASE (phải làm trước khi build):
 *   1. Tạo project Firebase tại https://console.firebase.google.com
 *   2. Thêm Android app với package: com.prosumerchat.app
 *   3. Tải file google-services.json về
 *   4. Đặt google-services.json vào thư mục: app/   (cùng cấp với file này)
 *   5. File google-services.json ĐÃ BỊ CHẶN trong .gitignore — KHÔNG commit lên git.
 *      Mỗi dev phải tự tải file thật về máy mình.
 */
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val cloudinaryCloudName = localProps.getProperty("CLOUDINARY_CLOUD_NAME", "YOUR_CLOUDINARY_CLOUD_NAME")
val cloudinaryUploadPreset = localProps.getProperty("CLOUDINARY_UPLOAD_PRESET", "prosumerchat_unsigned")
val agoraAppId = localProps.getProperty("AGORA_APP_ID", "").trim()
val agoraUseTokenServer = localProps.getProperty("AGORA_USE_TOKEN_SERVER", "false").trim().toBoolean()
val callServerBaseUrl = localProps.getProperty("CALL_SERVER_BASE_URL", "").trim().trimEnd('/')

android {
    namespace = "com.prosumerchat.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.prosumerchat.app"
        minSdk        = 25
        targetSdk     = 37
        versionCode   = 1
        versionName   = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Cloudinary Unsigned Upload Preset (TUYỆT ĐỐI KHÔNG đặt api_secret trong APK)
        buildConfigField("String", "CLOUDINARY_CLOUD_NAME", "\"$cloudinaryCloudName\"")
        buildConfigField("String", "CLOUDINARY_UPLOAD_PRESET", "\"$cloudinaryUploadPreset\"")
        // Agora RTC App ID & Vercel Call API (0đ, không cần Blaze)
        buildConfigField("String", "AGORA_APP_ID", "\"$agoraAppId\"")
        buildConfigField("boolean", "AGORA_USE_TOKEN_SERVER", "$agoraUseTokenServer")
        buildConfigField("String", "CALL_SERVER_BASE_URL", "\"$callServerBaseUrl\"")

        javaCompileOptions {
            annotationProcessorOptions {
                arguments["room.schemaLocation"] = "$projectDir/schemas"
                arguments["room.incremental"] = "true"
            }
        }

        // SQLCipher: load native library đúng ABI
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
    }

    // Ký release: mỗi máy tự có keystore.properties + file .jks (đã gitignore, KHÔNG commit).
    // Thiếu file → assembleRelease ra APK chưa ký như trước.
    val keystorePropsFile = rootProject.file("keystore.properties")
    val releaseSigning = if (keystorePropsFile.exists()) {
        val ks = Properties().apply { keystorePropsFile.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = rootProject.file(ks.getProperty("storeFile"))
            storePassword = ks.getProperty("storePassword")
            keyAlias = ks.getProperty("keyAlias")
            keyPassword = ks.getProperty("keyPassword")
        }
    } else null

    buildTypes {
        release {
            signingConfig = releaseSigning
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        viewBinding = true
        buildConfig  = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // ── AndroidX ───────────────────────────────────────────────
    implementation(libs.appcompat)
    implementation(libs.activity)
    implementation(libs.fragment)
    implementation(libs.constraintlayout)
    implementation(libs.recyclerview)
    implementation(libs.viewpager2)
    implementation(libs.slidingpanelayout)
    implementation(libs.exifinterface)
    implementation(libs.guava)

    // ── Material 3 ─────────────────────────────────────────────
    implementation(libs.material)

    // ── Lifecycle — ViewModel + LiveData + Process + SavedState ──
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.viewmodel.savedstate)

    // ── Navigation & DataStore ─────────────────────────────────
    implementation(libs.navigation.fragment)
    implementation(libs.navigation.ui)
    implementation(libs.datastore.preferences)

    // ── WorkManager (Outbox Pattern - Dev C Tuần 3) ────────────
    implementation(libs.work.runtime)

    // ── Firebase (BoM kiểm soát version) ───────────────────────
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.database)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)

    // ── Room (annotationProcessor vì dùng Java thuần) ──────────
    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)
    implementation(libs.room.paging)

    // ── Paging ─────────────────────────────────────────────────
    implementation(libs.paging.runtime)
    implementation(libs.paging.guava)

    // ── Security / Crypto ──────────────────────────────────────
    implementation(libs.tink.android)
    implementation(libs.sqlcipher.android)
    implementation(libs.sqlite.android)

    // ── Biometric ──────────────────────────────────────────────
    implementation(libs.biometric)

    // ── Glide & Avatar Cropper ─────────────────────────────────
    implementation(libs.glide)
    annotationProcessor(libs.glide.compiler)
    implementation(libs.image.cropper)

    // ── Media3 (ExoPlayer) ─────────────────────────────────────
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.common)

    // ── Cloudinary ─────────────────────────────────────────────
    implementation(libs.cloudinary.android)

    // ── Agora RTC (Voice & Video 1-1, Java API, hỗ trợ 16 KB) ──
    implementation(libs.agora.rtc.basic)

    // ── QR Code (Tạo mã & Quét mã Google Code Scanner) ───────
    implementation(libs.zxing.core)
    implementation(libs.play.services.code.scanner)

    // ── Test ───────────────────────────────────────────────────
    testImplementation(libs.junit)
    testImplementation(libs.mockito.core)
    testImplementation(libs.arch.core.testing)
    testImplementation(libs.room.testing)
    androidTestImplementation(libs.junit.ext)
    androidTestImplementation(libs.espresso.core)
}

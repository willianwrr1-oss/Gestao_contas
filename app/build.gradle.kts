import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// IDs de cliente OAuth (arquivo oauth.properties, na raiz do repositório)
val oauth = Properties().apply {
    val f = rootProject.file("oauth.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val googleClientId = oauth.getProperty("GOOGLE_CLIENT_ID", "").trim()
val msClientId = oauth.getProperty("MS_CLIENT_ID", "").trim()
val googleScheme = if (googleClientId.endsWith(".apps.googleusercontent.com"))
    "com.googleusercontent.apps." + googleClientId.removeSuffix(".apps.googleusercontent.com")
else "com.googleusercontent.apps.naoconfigurado"

// Versão do app: fonte única = primeiro título "## x.y.z" do arquivo VERSOES.md (raiz do repositório).
val appVersionName: String = rootProject.file("VERSOES.md").takeIf { it.exists() }
    ?.readLines()
    ?.firstNotNullOfOrNull { Regex("^##\\s+v?(\\d+(\\.\\d+)*)").find(it)?.groupValues?.get(1) }
    ?: "1.0.0"
// versionCode: minutos desde 1970. O workflow envia em VERSION_CODE; sempre cresce a cada build.
val appVersionCode: Int = (System.getenv("VERSION_CODE")?.toLongOrNull()
    ?: (System.currentTimeMillis() / 60000L)).toInt()

android {
    namespace = "com.willian.nuvem"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.willian.nuvem"
        minSdk = 30
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        // Só 64 bits (S23 Ultra e celulares atuais), para o APK não crescer demais com a IA.
        ndk { abiFilters += "arm64-v8a" }

        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
        buildConfigField("String", "MS_CLIENT_ID", "\"$msClientId\"")
        buildConfigField("String", "GOOGLE_SCHEME", "\"$googleScheme\"")
        manifestPlaceholders["appAuthRedirectScheme"] = "com.willian.nuvem"
        manifestPlaceholders["googleScheme"] = googleScheme
    }

    signingConfigs {
        create("fixa") {
            storeFile = file("nuvem.jks")
            storePassword = "nuvem-willian-2026"
            keyAlias = "nuvem"
            keyPassword = "nuvem-willian-2026"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixa")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        // O VLC e outras bibliotecas podem trazer a mesma peça do C++; basta uma.
        jniLibs { pickFirsts += "**/libc++_shared.so" }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("com.google.android.material:material:1.12.0")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource:1.4.1")
    implementation("com.google.guava:guava:33.2.1-android")
    // Motor do VLC, para vídeos antigos (RMVB, WMV, FLV, MPG...)
    implementation("org.videolan.android:libvlc-all:3.6.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("net.openid:appauth:0.11.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

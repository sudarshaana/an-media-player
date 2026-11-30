import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "xyz.devnerd.anmediaplayer"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "xyz.devnerd.anmediaplayer"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField(
            "String",
            "OPENSUBTITLES_API_KEY",
            "\"${localProps.getProperty("opensubtitles.apiKey", "")}\"",
        )
        buildConfigField(
            "String",
            "API_BASE_URL",
            "\"${localProps.getProperty("api.baseUrl", "https://devnerd.xyz/")}\"",
        )
    }

    // AdMob: debug builds always use Google's test IDs (real ads on a dev device count as
    // invalid traffic). Release reads the real IDs from local.properties (admob.*), falling
    // back to the test IDs until they're added.
    val testAds = mapOf(
        "appId" to "ca-app-pub-3940256099942544~3347511713",
        "native" to "ca-app-pub-3940256099942544/2247696110",
        "interstitial" to "ca-app-pub-3940256099942544/1033173712",
    )
    fun com.android.build.api.dsl.ApplicationBuildType.admob(real: Boolean) {
        fun id(key: String, test: String) = if (real) localProps.getProperty("admob.$key", test) else test
        manifestPlaceholders["admobAppId"] = id("appId", testAds.getValue("appId"))
        listOf("nativeHome", "nativeBrowser", "nativeDownloads", "nativePlayer").forEach { k ->
            buildConfigField("String", "ADMOB_${k.replace(Regex("([A-Z])"), "_$1").uppercase()}", "\"${id(k, testAds.getValue("native"))}\"")
        }
        buildConfigField("String", "ADMOB_INTERSTITIAL", "\"${id("interstitial", testAds.getValue("interstitial"))}\"")
    }

    buildTypes {
        debug { admob(real = false) }
        release {
            admob(real = true)
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.media3.cast)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.biometric)
    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation("androidx.documentfile:documentfile:1.0.1")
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
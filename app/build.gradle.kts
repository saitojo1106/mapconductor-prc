plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Google Maps の API キーはコミットせず、Gradle プロパティ / 環境変数 / local.properties から注入する。
// 未設定なら空文字のままビルドし、アプリは Google Maps を描画せずガイド表示へフォールバックする。
val googleMapsApiKey: String = providers.gradleProperty("GOOGLE_MAPS_API_KEY")
    .orElse(providers.environmentVariable("GOOGLE_MAPS_API_KEY"))
    .orElse(
        providers.provider {
            val localProperties = rootProject.file("local.properties")
            if (!localProperties.exists()) return@provider ""
            localProperties.readLines()
                .firstOrNull { it.startsWith("GOOGLE_MAPS_API_KEY=") }
                ?.substringAfter("=")
                ?.trim()
                .orEmpty()
        },
    )
    .getOrElse("")

android {
    namespace = "com.example.mapconductorprc"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.mapconductorprc"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["googleMapsApiKey"] = googleMapsApiKey
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.maplibre.android.sdk)
    implementation(platform(libs.mapconductor.bom))
    implementation(libs.mapconductor.core)
    implementation(libs.mapconductor.compose)
    implementation(libs.mapconductor.icons)
    implementation(libs.mapconductor.geojson)
    implementation(libs.mapconductor.maplibre)

    implementation(libs.openmobilemaps.mapscore)
    implementation(libs.mapconductor.openmobilemaps)
    implementation(libs.mapconductor.googlemaps)
    implementation(libs.play.services.maps)
    implementation(libs.mapconductor.heatmap)

    implementation(libs.play.services.location)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation(libs.junit)
}

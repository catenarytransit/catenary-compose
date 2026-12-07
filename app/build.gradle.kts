import com.catenarymaps.build.BuildRustRealtime
// import com.datadog.gradle.plugin.InstrumentationMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    //alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)

    id("com.google.gms.google-services")

    // Add the Crashlytics Gradle plugin
    id("com.google.firebase.crashlytics")
}

android {
    namespace = "com.catenarymaps.catenary"
    ndkVersion = "28.2.13676358"
    sourceSets.getByName("main").jniLibs.directories.add(
        layout.buildDirectory.dir("generated/rustJniLibs").get().asFile.absolutePath
    )
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    androidResources {
        generateLocaleConfig = true
    }

    defaultConfig {
        applicationId = "com.catenarymaps.catenary"
        // Configure in local.properties or via -PjourneyNotifierBaseUrl=https://your-host
        buildConfigField(
            "String",
            "JOURNEY_NOTIFIER_BASE_URL",
            "\"" + providers.gradleProperty("journeyNotifierBaseUrl").orElse("").get() + "\""
        )
        minSdk = 27
        targetSdk = 37
        versionCode = 397
        versionName = "2.0.297"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin { jvmToolchain(25) }

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.play.services.location)
    implementation(libs.androidx.compose.ui.unit)
    implementation(libs.play.services.analytics.impl)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    implementation(libs.android.sdk.v1201)
    implementation(libs.maplibre.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.geojson)
    implementation(libs.turf)
    implementation(libs.units)
    implementation(libs.ktor.client.android)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.work.runtime.ktx)
    // Datadog SDK (disabled)
    // implementation(libs.dd.sdk.android.rum)
    // implementation(libs.dd.sdk.android.compose)
    implementation(libs.android.maps.utils)
    implementation(libs.play.services.maps)
    implementation(libs.app.update)
// For Kotlin users also add the Kotlin extensions library for Play In-App Update:
    implementation(libs.app.update.ktx)
    implementation(libs.ktor.client.cio)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics.ndk)
    implementation(libs.google.firebase.analytics)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
}

// datadog {
//     // Other configurations that you may set before.
//     //(...)
//
//     // Jetpack Compose instrumentation mode option.
//     composeInstrumentation = InstrumentationMode.AUTO
// }


// Compile and package the Rust cdylib for every Android ABI.
BuildRustRealtime.register(project, androidComponents.sdkComponents.ndkDirectory)

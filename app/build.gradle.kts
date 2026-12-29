plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.firebase)
    alias(libs.plugins.crashlytics)
    alias(libs.plugins.sekret)
    alias(libs.plugins.roborazzi)
}

/**
 * Whether to run the store screenshot tests, and only them. They're off by default: they download
 * hundreds of MB of Robolectric's Android jars, and check nothing unless they record.
 */
val storeScreenshots = providers.gradleProperty("storeScreenshots").isPresent

android {
    namespace = "net.afanasev.otonfm"
    compileSdk = 37

    defaultConfig {
        applicationId = "net.afanasev.otonfm"
        minSdk = 26
        targetSdk = 36
        versionCode = 17
        versionName = "2.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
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
    testOptions {
        // PlaybackException reads SystemClock in its constructor; let reducer tests build one.
        unitTests.isReturnDefaultValues = true
        // Robolectric loads the fonts, strings and drawables for the store screenshots.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            if (storeScreenshots) {
                it.include("**/screenshots/**")
                it.maxHeapSize = "2g"
                // Draws blur and elevation shadows, which the default software rendering skips.
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            } else {
                it.exclude("**/screenshots/**")
            }
        }
    }
}

roborazzi {
    // The store screenshot editor reads them from here.
    outputDir = rootProject.layout.projectDirectory
        .dir("tools/store-screenshots/public/screenshots/android")
}

dependencies {

    constraints {
        // AGP 9 stopped aligning the compile and runtime classpaths
        // (android.dependency.useConstraints now defaults to false), which let the transitive
        // fragment dependency resolve to 1.2.5 at compile time while runtime kept 1.5.7.
        // ActivityResult APIs misbehave below 1.3.0, so hold both classpaths at one version.
        implementation(libs.androidx.fragment) {
            because("compile and runtime classpaths must resolve the same fragment, at least 1.3.0")
        }
    }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)

    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver3)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    implementation(libs.androidx.data.store)

    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.okhttp)

    implementation(libs.kotlinx.serialization.json)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.config)
    implementation(libs.firebase.perf)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.google.id.identity)

    implementation(libs.sekret.annotation)
}
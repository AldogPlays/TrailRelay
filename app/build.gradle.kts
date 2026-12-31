plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.trailrelay.app"
    lint {
        baseline = file("lint-baseline.xml")
    }
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.trailrelay.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "0.4.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        resValues = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "TrailRelay Dev")
        }
        release {
            isDebuggable = false
            // Sign locally with the existing identity; see docs/releasing.md.
            // Keep signing credentials outside the project; CLI release builds are unsigned.
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

// Reuse the JVM test tools without adding networking to the test suite or APK.
tasks.register<JavaExec>("checkUsgs") {
    group = "verification"
    description = "Fetch and decode one live tile per distinct bundled USGS service."
    classpath = tasks.named<Test>("testDebugUnitTest").get().classpath
    mainClass.set("com.trailrelay.app.map.UsgsHealthKt")
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.maplibre)
    implementation(libs.maplibre.turf)
    testImplementation(libs.junit)
    // Android supplies org.json at runtime; JVM tests need its implementation.
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.infesto.drain"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    // Java only: keeps the Kotlin standard library out
    enableKotlin = false

    defaultConfig {
        applicationId = "com.infesto.drain"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                // Size: nothing uses reflection, and the manifest's classes are kept anyway
                keepRules { includeDefault = false }
            }
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Size: don't embed the (Play-only) dependency report
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

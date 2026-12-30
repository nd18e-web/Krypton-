plugins {
    id("com.android.application")
}

val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 0

android {
    namespace = "app.krypton.browser"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.krypton.browser"
        minSdk = 26
        targetSdk = 36
        versionCode = 100 + runNumber
        versionName = "1.0.$runNumber"
        buildConfigField("String", "REPOSITORY", "\"${System.getenv("GITHUB_REPOSITORY").orEmpty()}\"")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "krypton"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    androidResources {
        localeFilters += listOf("en", "pl", "de", "es", "fr", "it", "pt", "ru", "uk", "ja")
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.core:core:1.19.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
}

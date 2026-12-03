plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.feurtok.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.feurtok.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.1.3"

        // Configure your GitHub repository slug (owner/repo) for in-app update checks.
        buildConfigField("String", "GITHUB_REPO", "\"${project.findProperty("feurtok.repo") ?: ""}\"")
    }

    val keystorePath = System.getenv("FEURTOK_KEYSTORE")
    val hasReleaseKeystore = !keystorePath.isNullOrBlank()

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("FEURTOK_KEYSTORE_PASS")
                keyAlias = System.getenv("FEURTOK_KEY_ALIAS") ?: "feurtok"
                keyPassword = System.getenv("FEURTOK_KEY_PASS")
                    ?: System.getenv("FEURTOK_KEYSTORE_PASS")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing comes from environment variables / GitHub Actions secrets (never stored in repo).
val keystorePath: String? = System.getenv("KEYSTORE_FILE")
val keystorePass: String? = System.getenv("KEYSTORE_PASS")

android {
    namespace = "com.sahl.clock"
    compileSdk = 35

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.sahl.clock"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (!keystorePath.isNullOrBlank() && !keystorePass.isNullOrBlank()) {
            create("sahl") {
                storeFile = file(keystorePath)
                storePassword = keystorePass
                keyAlias = "sahl"
                keyPassword = keystorePass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (signingConfigs.findByName("sahl") != null) {
                signingConfig = signingConfigs.getByName("sahl")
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    lint {
        disable += setOf("GradleDependency", "OldTargetApi", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        abortOnError = true
    }
}

dependencies {
    // ZERO third-party runtime dependencies: 100% pure platform Kotlin + Java 17 + Android Views.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

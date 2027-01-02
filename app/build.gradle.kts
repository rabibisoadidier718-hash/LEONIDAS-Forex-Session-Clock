plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.leonidas.forexsession"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.leonidas.forexsession.v2"
        minSdk = 23
        targetSdk = 35
        versionCode = 10
        versionName = "2.8"
    }

    signingConfigs {
        getByName("debug") {
            System.getenv("LEONIDAS_KEYSTORE")?.let { storeFile = file(it) }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.room:room-runtime:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
}

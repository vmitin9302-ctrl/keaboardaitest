plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vmitin.keaboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vmitin.keaboard"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    // Каркас milestone 1 без внешних зависимостей: только framework API.
    // Room, OkHttp, AndroidX Security подключаются в следующих этапах.
}

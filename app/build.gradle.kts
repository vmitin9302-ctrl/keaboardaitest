plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.keaboard.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.keaboard.ai"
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
    testImplementation("junit:junit:4.13.2")
    // org.json есть в Android, но не в JVM-тестах: подключаем эталонную реализацию,
    // чтобы SseParser.delta проверялся тем же кодом разбора.
    testImplementation("org.json:json:20240303")
}

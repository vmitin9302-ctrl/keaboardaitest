import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// Локальный UI-прогон на x86_64-эмуляторе: ABI меняется только для этой сборки.
val uiTest = providers.gradleProperty("uiTest").orNull == "true"

android {
    namespace = "io.keaboard.ai"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "io.keaboard.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "1.7.5"

        ndk {
            // Локальная модель: только arm64 (все актуальные телефоны), сборка вдвое быстрее.
            abiFilters += if (uiTest) "x86_64" else "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = file("keaboard-release.jks")
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        // GGUF не сжимаем: копирование из assets идёт потоком, экономить на deflate незачем.
        noCompress += "gguf"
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
    // Каркас без внешних зависимостей: только framework API.
    testImplementation("junit:junit:4.13.2")
    // org.json есть в Android, но не в JVM-тестах: подключаем эталонную реализацию,
    // чтобы SseParser.delta проверялся тем же кодом разбора.
    testImplementation("org.json:json:20240303")
}

import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Релизная подпись: читается из keystore.properties (не в репозитории).
// Без этого файла release собирается неподписанным.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystoreFile.exists()) keystoreFile.inputStream().use { keystoreProps.load(it) }


android {
    namespace = "io.uvwidget"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.uvwidget"
        minSdk = 31
        targetSdk = 35
        versionCode = 20100
        versionName = "2.1"
    }
    signingConfigs {
        if (keystoreFile.exists()) create("release") {
            storeFile = file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }
    // full — с синхронизацией с часами (Google Play Services), foss — полностью свободная сборка для F-Droid.
    flavorDimensions += "store"
    productFlavors {
        create("full") { dimension = "store" }
        create("foss") { dimension = "store" }
    }
    // Не встраивать зашифрованный список зависимостей Google в APK (требование F-Droid и IzzyOnDroid).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
        disable += listOf("MissingTranslation", "ExtraTranslation")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    "fullImplementation"("com.google.android.gms:play-services-wearable:19.0.0")
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
    testImplementation("junit:junit:4.13.2")
}

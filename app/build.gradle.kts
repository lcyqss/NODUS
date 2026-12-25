import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("app.cash.paparazzi")
}

val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.mihomo.gateway"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mihomo.gateway"
        minSdk = 29
        targetSdk = 35
        versionCode = 271
        versionName = "2.64.1"
    }

    signingConfigs {
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystorePropsFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
}

// Paparazzi 通过 ANDROID_HOME / ANDROID_SDK_ROOT 查找本地 Android SDK；
// 从 local.properties 自动注入，保证没有设置环境变量时单测/截图测试也能运行。
val resolvedAndroidSdk: String? = run {
    val env = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
    if (!env.isNullOrBlank()) return@run env
    val propsFile = rootProject.file("local.properties")
    if (!propsFile.exists()) return@run null
    val props = Properties()
    propsFile.inputStream().use { props.load(it) }
    props.getProperty("sdk.dir")?.takeIf { it.isNotBlank() }
}
tasks.withType<Test>().configureEach {
    if (!resolvedAndroidSdk.isNullOrBlank()) {
        environment("ANDROID_HOME", resolvedAndroidSdk)
        environment("ANDROID_SDK_ROOT", resolvedAndroidSdk)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.yaml:snakeyaml:1.33")
    testImplementation("junit:junit:4.13.2")
    // 单元测试需要真实的 org.json（android.jar 里的实现是桩）
    testImplementation("org.json:json:20240303")
}

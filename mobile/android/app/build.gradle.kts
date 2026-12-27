import java.util.Properties

plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// Only these public limits are copied into the APK. Never expose backend .env
// contents, Pushy's Secret API Key or signing passwords through BuildConfig.
val publicSettingNames = setOf(
    "PUSH_TEST_MAX_TTL_SECONDS",
    "PUSH_TEST_CLOCK_SKEW_SECONDS",
    "PUSH_TEST_MAX_MESSAGE_LENGTH",
    "PUSH_TEST_HISTORY_LIMIT",
    "PUSH_BINDING_MAX_TTL_SECONDS",
    "SCHOOL_ALARM_MAX_TTL_SECONDS",
    "NATIVE_API_CONNECT_TIMEOUT_SECONDS",
    "NATIVE_API_READ_TIMEOUT_SECONDS",
    "NATIVE_RECEIPT_RETRY_SECONDS",
    "NATIVE_RECEIPT_MAX_PENDING",
    "NATIVE_RECEIPT_MAX_AGE_SECONDS",
)
val localPublicSettings = rootProject.file("../../.env")
    .takeIf { it.isFile }
    ?.useLines { lines ->
        lines.map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
            .map { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            .filter { (name, _) -> name in publicSettingNames }
            .map { (name, value) -> name to value.removeSurrounding("\"").removeSurrounding("'") }
            .toMap()
    }.orEmpty()

fun publicIntSetting(name: String, fallback: Int, allowed: IntRange): Int {
    val raw = System.getenv(name) ?: localPublicSettings[name] ?: fallback.toString()
    val value = raw.toIntOrNull()
    require(value != null && value in allowed) { "$name must be an integer in $allowed" }
    return value
}

android {
    namespace = "pl.schoolalarm.mobile"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    buildFeatures {
        buildConfig = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "pl.schoolalarm.mobile"
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
        buildConfigField("int", "PUSH_TEST_MAX_TTL_SECONDS",
            publicIntSetting("PUSH_TEST_MAX_TTL_SECONDS", 300, 1..3600).toString())
        buildConfigField("int", "PUSH_TEST_CLOCK_SKEW_SECONDS",
            publicIntSetting("PUSH_TEST_CLOCK_SKEW_SECONDS", 30, 0..300).toString())
        buildConfigField("int", "PUSH_TEST_MAX_MESSAGE_LENGTH",
            publicIntSetting("PUSH_TEST_MAX_MESSAGE_LENGTH", 240, 1..1000).toString())
        buildConfigField("int", "PUSH_TEST_HISTORY_LIMIT",
            publicIntSetting("PUSH_TEST_HISTORY_LIMIT", 128, 8..4096).toString())
        buildConfigField("int", "PUSH_BINDING_MAX_TTL_SECONDS",
            publicIntSetting("PUSH_BINDING_MAX_TTL_SECONDS", 600, 30..600).toString())
        buildConfigField("int", "SCHOOL_ALARM_MAX_TTL_SECONDS",
            publicIntSetting("SCHOOL_ALARM_MAX_TTL_SECONDS", 86400, 60..86400).toString())
        buildConfigField("int", "NATIVE_API_CONNECT_TIMEOUT_SECONDS",
            publicIntSetting("NATIVE_API_CONNECT_TIMEOUT_SECONDS", 15, 1..120).toString())
        buildConfigField("int", "NATIVE_API_READ_TIMEOUT_SECONDS",
            publicIntSetting("NATIVE_API_READ_TIMEOUT_SECONDS", 30, 1..120).toString())
        buildConfigField("int", "NATIVE_RECEIPT_RETRY_SECONDS",
            publicIntSetting("NATIVE_RECEIPT_RETRY_SECONDS", 30, 10..3600).toString())
        buildConfigField("int", "NATIVE_RECEIPT_MAX_PENDING",
            publicIntSetting("NATIVE_RECEIPT_MAX_PENDING", 256, 8..2048).toString())
        buildConfigField("int", "NATIVE_RECEIPT_MAX_AGE_SECONDS",
            publicIntSetting("NATIVE_RECEIPT_MAX_AGE_SECONDS", 172800, 300..604800).toString())
    }

    // Keep demo and server credentials independent. Missing keys produce an
    // unsigned release, never one signed with the debug or other flavor's key.
    fun releaseKey(fileName: String, configName: String) = rootProject.file(fileName)
        .takeIf { it.isFile }?.let { file ->
            val keys = Properties().apply { file.inputStream().use { load(it) } }
            fun required(name: String) = requireNotNull(keys.getProperty(name)?.takeIf { it.isNotBlank() }) {
                "android/$fileName must define $name"
            }
            signingConfigs.create(configName) {
                storeFile = rootProject.file(required("storeFile"))
                storePassword = required("storePassword")
                keyAlias = required("keyAlias")
                keyPassword = required("keyPassword")
            }
        }

    val demoKey = releaseKey("demo-key.properties", "demoReleaseKey")
    val productionKey = releaseKey("key.properties", "production")
    flavorDimensions += "mode"
    productFlavors {
        create("demo") {
            dimension = "mode"
            applicationIdSuffix = ".demo"
            resValue("string", "app_name", "AlarmSystem Demo")
            signingConfig = demoKey
        }
        create("connected") {
            dimension = "mode"
            resValue("string", "app_name", "AlarmSystem")
            signingConfig = productionKey
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

dependencies {
    implementation("me.pushy:sdk:1.0.129")
    testImplementation("junit:junit:4.13.2")
}

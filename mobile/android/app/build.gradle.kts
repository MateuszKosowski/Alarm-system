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

val releaseKeysFile = rootProject.file("key.properties")
val releaseKeys = Properties().apply {
    if (releaseKeysFile.isFile) releaseKeysFile.inputStream().use { load(it) }
}
if (releaseKeysFile.isFile) {
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword").forEach { name ->
        require(!releaseKeys.getProperty(name).isNullOrBlank()) {
            "android/key.properties must define $name"
        }
    }
}

android {
    namespace = "pl.schoolalarm.mobile"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "pl.schoolalarm.mobile"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        // Uses the version code from pubspec.yaml. When using split APKs, 1000 * ABI_VERSION
        // is added automatically by Flutter. (https://developer.android.com/studio/build/configure-apk-splits#configure-APK-versions)
        // You can force using the value of versionCode by specifying the `-P force-version-code-ignoring-abi=true`
        // flag during build.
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

    signingConfigs {
        if (releaseKeysFile.isFile) {
            create("production") {
                storeFile = rootProject.file(releaseKeys.getProperty("storeFile"))
                storePassword = releaseKeys.getProperty("storePassword")
                keyAlias = releaseKeys.getProperty("keyAlias")
                keyPassword = releaseKeys.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Without private signing configuration this produces an unsigned
            // artifact. A production build must never fall back to a debug key.
            if (releaseKeysFile.isFile) signingConfig = signingConfigs.getByName("production")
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

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The repository's .env (shared with the Apple app): BRING_API_KEY, CLOUD_SERVER_URL and
// GOOGLE_WEB_CLIENT_ID (the OAuth client the Cloud server accepts Google ID tokens for).
val env = Properties().apply {
    val file = rootProject.file("../.env")
    if (file.exists()) file.reader().use { load(it) }
}
fun setting(name: String, default: String = "") =
    (System.getenv(name) ?: env.getProperty(name) ?: default).trim().removeSurrounding("\"")

android {
    namespace = "ch.benn0r.shoppinglist"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "ch.benn0r.shoppinglist"
        minSdk = 29
        targetSdk = 36
        // Google Play needs a higher versionCode for every upload: CI passes its run number.
        versionCode = setting("ANDROID_VERSION_CODE", "1").toInt()
        versionName = "1.0"
        buildConfigField("String", "BRING_API_KEY", "\"${setting("BRING_API_KEY")}\"")
        buildConfigField(
            "String", "CLOUD_SERVER_URL",
            "\"${setting("CLOUD_SERVER_URL", "https://shopping-list.tueftli.com")}\"",
        )
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${setting("GOOGLE_WEB_CLIENT_ID")}\"")
    }

    androidResources {
        // The 15 languages of the Apple app.
        localeFilters += listOf(
            "en", "de", "fr", "it", "es", "nl", "pt", "pt-rBR", "sv", "da", "nb", "fi", "ja", "pl", "hr",
        )
        generateLocaleConfig = true
    }

    // The upload key for Google Play (Play App Signing re-signs for users). It lives outside the
    // repository: ANDROID_UPLOAD_KEYSTORE_PROPERTIES points at a properties file with storeFile,
    // storePassword, keyAlias and keyPassword (default ~/.android-keys/shopping-list-upload.properties).
    val uploadProperties = file(
        setting("ANDROID_UPLOAD_KEYSTORE_PROPERTIES", "${System.getProperty("user.home")}/.android-keys/shopping-list-upload.properties"),
    )
    if (uploadProperties.exists()) {
        val upload = Properties().apply { uploadProperties.reader().use { load(it) } }
        signingConfigs {
            create("upload") {
                storeFile = file(upload.getProperty("storeFile"))
                storePassword = upload.getProperty("storePassword")
                keyAlias = upload.getProperty("keyAlias")
                keyPassword = upload.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // The grocery icons are shared with the Apple app.
    sourceSets["main"].assets.directories += "../../assets/food-icons"

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.animation)
    implementation(libs.compose.icons.extended)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

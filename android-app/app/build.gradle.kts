import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The Worker the app talks to. CI's emulator build passes -PapiBaseUrl=http://10.0.2.2:8788 so
// the app reaches the Worker running on the runner host instead of production.
val productionApiBaseUrl = "https://calorie-mcp-proto.ancient-glitter-9ac9.workers.dev"
val apiBaseUrl: String = providers.gradleProperty("apiBaseUrl").getOrElse(productionApiBaseUrl)

// CI passes the run number, which is also the release tag kotlin-android-<N>, so every released
// APK has a higher versionCode than the one before and the in-app updater can compare them.
val appVersionCode: Int = providers.gradleProperty("appVersionCode").map { it.toInt() }.getOrElse(1)
val appVersionName: String = providers.gradleProperty("appVersionName").getOrElse("0.1.0")

// Where the in-app updater looks for newer APKs. The emulator proof points it at the runner's
// Worker, which has no releases, so the UI test stays offline and never shows the banner.
val releasesApiUrl: String =
    providers
        .gradleProperty("releasesApiUrl")
        .getOrElse("https://api.github.com/repos/valentinyeo/calorie-mcp-proto/releases?per_page=10")

// CI decodes the stable signing key into a temp file and sets these four. Without them (a fork's
// pull request, a local build) the debug build keeps Android's default debug key.
val releaseKeystorePath: String? = providers.environmentVariable("CALORIE_KEYSTORE_PATH").orNull
val releaseKeystorePassword: String? = providers.environmentVariable("CALORIE_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias: String? = providers.environmentVariable("CALORIE_KEY_ALIAS").orNull
val releaseKeyPassword: String? = providers.environmentVariable("CALORIE_KEY_PASSWORD").orNull
val hasReleaseKey =
    listOf(releaseKeystorePath, releaseKeystorePassword, releaseKeyAlias, releaseKeyPassword)
        .all { !it.isNullOrBlank() }

android {
    namespace = "ai.hypertask.calorie"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.hypertask.calorie"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "RELEASES_API_URL", "\"$releasesApiUrl\"")
    }

    // The released APK is the debug build. Signing it with one stable key means each new APK
    // installs in place over the last one, which the in-app updater depends on.
    signingConfigs {
        getByName("debug") {
            if (hasReleaseKey) {
                storeFile = releaseKeystorePath?.let { file(it) }
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes.add("/META-INF/{AL2.0,LGPL2.1}")
        resources.excludes.add("/META-INF/INDEX.LIST")
        resources.excludes.add("/META-INF/DEPENDENCIES")
        resources.excludes.add("/META-INF/versions/9/previous-compilation-data.bin")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

dependencies {
    implementation(project(":domain"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.tink.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.compose.ui.test.manifest)
}

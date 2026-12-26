import java.io.File
import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing is read from a local keystore.properties kept OUTSIDE this repository.
// Its path can be given with -PkeystorePropertiesFile=... or KEYSTORE_PROPERTIES_FILE;
// otherwise ../keystore.properties or ./keystore.properties is used if present.
// Never commit *.jks, *.keystore or keystore.properties (see .gitignore).
// When no signing info is available (e.g. on CI), the release APK is left unsigned.
val keystorePropsFile: File? = listOfNotNull(
    providers.gradleProperty("keystorePropertiesFile").orNull,
    providers.environmentVariable("KEYSTORE_PROPERTIES_FILE").orNull,
    rootProject.file("keystore.properties").absolutePath,
    rootProject.file("../keystore.properties").absolutePath
).map { File(it) }.firstOrNull { it.isFile }

val releaseKeystoreProps = Properties().apply {
    keystorePropsFile?.let { f -> FileInputStream(f).use { load(it) } }
}

fun signingValue(propKey: String, envKey: String): String? =
    releaseKeystoreProps.getProperty(propKey) ?: providers.environmentVariable(envKey).orNull

val releaseStoreFile: File? = signingValue("storeFile", "RELEASE_KEYSTORE_FILE")
    ?.let { File(it) }?.takeIf { it.isFile }
val releaseStorePassword = signingValue("storePassword", "RELEASE_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = releaseStoreFile != null &&
    !releaseStorePassword.isNullOrEmpty() &&
    !releaseKeyAlias.isNullOrEmpty() &&
    !releaseKeyPassword.isNullOrEmpty()

android {
    namespace = "com.ubridge.cardlimit"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ubridge.cardlimit"
        minSdk = 26
        targetSdk = 34
        versionCode = 15
        versionName = "1.3.11"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    lint {
        // Release builds run without the lint-vital artifacts in the offline build environment.
        checkReleaseBuilds = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}

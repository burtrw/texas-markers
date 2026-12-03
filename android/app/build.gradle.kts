import java.util.Properties

plugins {
    id("com.android.application")
}

// Permanent signing key, kept outside the repo, so updates install over the old version.
// See README: ~/.android/texas-markers/keystore.properties
val keystoreProps = Properties().apply {
    val f = file(System.getProperty("user.home") + "/.android/texas-markers/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.ronnie.texasmarkers"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.ronnie.texasmarkers"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("permanent") {
            storeFile = keystoreProps.getProperty("storeFile")?.let { file(it) }
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        // Both builds use the permanent key so either installs over the other.
        debug {
            signingConfig = signingConfigs.getByName("permanent")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("permanent")
        }
    }

    // The data files are shared with the iOS app: built into app-data/ by `npm run data`.
    sourceSets["main"].assets.srcDir("../../app-data")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-ktx:1.13.0")
}

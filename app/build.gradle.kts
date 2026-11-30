import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Vitrum's release key is read from ../keystore.properties (never committed). Without it, Vitrum's
// release builds are signed with the debug key, so `assembleRelease` works anywhere.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.christiantwu.aevum"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.christiantwu.vitrum"
        minSdk = 33
        targetSdk = 37
        versionCode = 2
        versionName = "0.1.0"
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("vitrum") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    // Vitrum shares its source tree with Aevum, a sibling home app in Material You that is not
    // published here. Shared code is in src/main; the liquid glass design is the glass flavor, in
    // src/glass, as declarations that src/main calls without knowing which design it gets.
    flavorDimensions += "design"
    productFlavors {
        create("glass") {
            dimension = "design"
            // The release key keystore.properties names, or else the debug key.
            signingConfig = signingConfigs.findByName("vitrum") ?: signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed by each flavor's own key, above.
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.graphics.shapes)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.coroutines.android)
    // Liquid glass rendering (Apache-2.0), for the glass design only: nothing in src/main may name it.
    "glassImplementation"(libs.kyant.backdrop)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.jsoup)

    testImplementation(libs.junit)
}

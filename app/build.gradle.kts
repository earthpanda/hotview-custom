import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseSigningFile = providers.environmentVariable("HOTVIEWTV_KEYSTORE_PROPERTIES").orNull
    ?.let(rootProject::file) ?: rootProject.file("keystore.properties")
val releaseSigning = releaseSigningFile.takeIf { it.isFile }?.let { signingFile ->
    Properties().apply { signingFile.inputStream().use(::load) }
}

android {
    namespace = "com.earthpanda.hotview"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.earthpanda.hotview"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.1.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = releaseSigningFile.parentFile.resolve(
                    requireNotNull(releaseSigning.getProperty("storeFile")) { "Release storeFile is missing" },
                )
                storePassword = requireNotNull(releaseSigning.getProperty("storePassword")) { "Release storePassword is missing" }
                keyAlias = requireNotNull(releaseSigning.getProperty("keyAlias")) { "Release keyAlias is missing" }
                keyPassword = releaseSigning.getProperty("keyPassword") ?: storePassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.findByName("release")?.takeIf { it.storeFile?.isFile == true }
                ?: error("Debug builds require the configured release signing certificate")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/DEPENDENCIES",
            "/META-INF/LICENSE*",
            "/META-INF/NOTICE*",
        )
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":app-updater"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.leanback:leanback:1.2.0")
    implementation("androidx.webkit:webkit:1.12.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

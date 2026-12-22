plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val apiBaseUrl: String = (project.findProperty("LFA_API_BASE_URL") as String?)
    ?: "https://learnfastacademy.site/api/"

android {
    testOptions { unitTests { isIncludeAndroidResources = true; all { t -> listOf("lfaShots" to "lfa.shots", "lfaUser" to "lfa.user", "lfaPass" to "lfa.pass").forEach { (k, v) -> (project.findProperty(k) as String?)?.let { t.systemProperty(v, it) } }; t.testLogging.showStandardStreams = true } } }
    namespace = "site.learnfastacademy.app"
    compileSdk = 36 // v2.5: Google Play requires Android 16 for new apps

    defaultConfig {
        applicationId = "site.learnfastacademy.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 15
        versionName = "2.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Single switch for the backend on the learnfastacademy.site hosting account
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "APP_DOMAIN", "\"learnfastacademy.site\"")
        buildConfigField("String", "APP_DISPLAY_NAME", "\"Learn Fast Academy\"")
    }

    // v2.5: two editions from the same code. "site" = the APK on learnfastacademy.site (updates itself, as before);
    // "play" = Google Play (no self-updater and no "install other apps" permission — Play forbids them; Play updates it).
    flavorDimensions += "store"
    productFlavors {
        create("site") {
            dimension = "store"
            isDefault = true
            buildConfigField("boolean", "SELF_UPDATE", "true")
            buildConfigField("String", "STORE", "\"site\"")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("String", "STORE", "\"play\"")
        }
    }

    signingConfigs {
        create("release") {
            // Provide via ~/.gradle/gradle.properties or CI secrets — never commit keystores.
            val ks = project.findProperty("LFA_KEYSTORE") as String?
            if (ks != null) {
                storeFile = file(ks)
                storePassword = project.findProperty("LFA_KEYSTORE_PASSWORD") as String?
                keyAlias = project.findProperty("LFA_KEY_ALIAS") as String?
                keyPassword = project.findProperty("LFA_KEY_PASSWORD") as String?
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (project.findProperty("LFA_KEYSTORE") != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    "playImplementation"(libs.billing.ktx) // v2.5: Google Play Billing only in the Play edition
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.window)
    implementation(libs.compose.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)

    implementation(libs.work.runtime)
    implementation(libs.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(libs.mlkit.text) // v1.5: reads payment screenshots on the phone
    implementation(libs.pdfbox.android)
    implementation(libs.exifinterface)

    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

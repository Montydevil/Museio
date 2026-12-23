plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePassword: String? = System.getenv("KEYSTORE_PASSWORD")
val keystoreAlias: String? = System.getenv("KEY_ALIAS")
val keystoreKeyPassword: String? = System.getenv("KEY_PASSWORD")
val hasSigningKey = keystorePassword != null && keystoreAlias != null && keystoreKeyPassword != null && file("museio.keystore").exists()

android {
    namespace = "app.aiomusic"
    compileSdk = 35

    signingConfigs {
        if (hasSigningKey) {
            create("museio") {
                storeFile = file("museio.keystore")
                storePassword = keystorePassword
                keyAlias = keystoreAlias
                keyPassword = keystoreKeyPassword
                storeType = "pkcs12"
            }
        }
    }

    defaultConfig {
        applicationId = "app.museio"
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("vcode") as String?)?.toInt() ?: 6
        versionName = (project.findProperty("vname") as String?) ?: "0.5.0"
        manifestPlaceholders["appLabel"] = "Museio"
    }

    flavorDimensions += "device"
    productFlavors {
        create("mobile") {
            dimension = "device"
        }
        create("tv") {
            dimension = "device"
            applicationId = "app.museio.tv"
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            signingConfigs.findByName("museio")?.let { signingConfig = it }
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("museio")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

androidComponents {
    onVariants { v ->
        val base = if (v.flavorName == "tv") "Museio TV" else "Museio"
        val label = if (v.buildType == "debug") "$base Debug" else base
        v.manifestPlaceholders.put("appLabel", label)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-cast:1.4.1")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

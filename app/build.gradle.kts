import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Loaded from local.properties (gitignored) rather than committed in AndroidManifest.xml - GitHub
// secret scanning flagged the old hardcoded key as publicly leaked, 2026-08-07. Restricting the
// key itself (package name + SHA-1, Maps SDK for Android only) in Cloud Console still matters more
// than keeping it out of the diff, since any installed APK trivially yields whatever key ships in
// its manifest - this just stops a *fresh* key from being committed the same way again.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.example.mototelemetryapp"
    // 37.1: Compose 1.13+ requires it. targetSdk stays 37 (opts in to runtime behaviour, not APIs).
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.example.mototelemetryapp"
        minSdk = 31
        targetSdk = 37
        versionCode = 14
        versionName = "1.8.5"

        manifestPlaceholders["MAPS_API_KEY"] = localProperties.getProperty("MAPS_API_KEY", "")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/DEPENDENCIES"
        }
    }
    compileOptions {
        // 21: maps-compose 9 ships inline functions built for JVM 17 or later; CI and the
        // Gradle daemon already run JDK 21. 25 is the AGP compiler's ceiling for now
        // ("invalid source release: 25"), so 21 is the current target.
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    // Keep Kotlin's jvmTarget explicitly aligned with the Java 21 bytecode target.
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }
    buildFeatures {
        compose = true
        // Needed for BuildConfig.DEBUG, which hard-gates the OBD simulator so a release build
        // can never present synthetic telemetry as real. Off by default since AGP 8.
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.appcompat:appcompat:1.8.0")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // GPS ve Konum Servisleri
    implementation("com.google.android.gms:play-services-location:21.4.0")

    // Yerel Veri Tabanı (Room)
    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Google Maps & Navigation
    implementation("com.google.maps.android:maps-compose:10.0.0")
    implementation("com.google.android.gms:play-services-maps:20.1.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.compose.material:material-icons-extended")

    // Google Auth & Drive API
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.google.api-client:google-api-client-android:2.9.4")
    implementation("com.google.apis:google-api-services-drive:v3-rev20240123-2.0.0")
    implementation("com.google.http-client:google-http-client-gson:2.2.1")

    // Keep vulnerable app-runtime transitive dependencies from being selected by Google APIs.
    constraints {
        implementation(libs.guava) {
            because("Dependabot alert 53: CompactHashMap/CompactHashSet deserialization, fixed in 33.7.2")
        }
        implementation(libs.bcprov) {
            because("Dependabot alerts 49, 50, and 54: fixed in 1.85")
        }
        implementation(libs.bcpkix) {
            because("Dependabot alert 17: fixed in 1.84")
        }
        implementation(libs.jose4j) {
            because("Dependabot alert 14: fixed in 0.9.6")
        }
        implementation(libs.jdom) {
            because("Dependabot alert 12: fixed in 2.0.6.1")
        }
        implementation(libs.commons.lang3) {
            because("Dependabot alert 8: fixed in 3.18.0")
        }
        implementation(libs.httpclient) {
            because("Dependabot alert 1: fixed in 4.5.13")
        }

        // Room's KSP processor uses a separate host-JVM classpath from Android runtime dependencies.
        add("ksp", libs.guavaJvm) {
            because("Dependabot alert 53: patched Guava for the Room KSP processor graph")
        }

        // Android Lint uses a separate tool configuration, outside the implementation graph.
        add("androidLintTool", libs.guavaJvm) {
            because("Dependabot alert 53: patched Guava for the Android Lint tool graph")
        }
        add("androidLintTool", libs.bcprov) {
            because("Dependabot alerts 49, 50, and 54: patched Bouncy Castle for Android Lint")
        }
        add("androidLintTool", libs.bcpkix) {
            because("Dependabot alert 17: patched Bouncy Castle for Android Lint")
        }
        add("androidLintTool", libs.jose4j) {
            because("Dependabot alert 14: patched jose4j for Android Lint")
        }
        add("androidLintTool", libs.jdom) {
            because("Dependabot alert 12: patched JDOM for Android Lint")
        }
        add("androidLintTool", libs.commons.lang3) {
            because("Dependabot alert 8: patched Commons Lang for Android Lint")
        }
        add("androidLintTool", libs.httpclient) {
            because("Dependabot alert 1: patched Apache HttpClient for Android Lint")
        }
    }

    testImplementation("org.mockito:mockito-core:5.25.0")
    testImplementation("org.mockito.kotlin:mockito-kotlin:6.4.0")

    // Modern Identity & Credentials
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

}
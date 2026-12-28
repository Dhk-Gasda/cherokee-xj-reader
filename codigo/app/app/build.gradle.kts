import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// The release key is not part of the source. Without it, release builds use this computer's debug key,
// and Android will refuse to install them over the published app.
val keyFile = rootProject.file("keystore.properties")
val key = Properties().apply { if (keyFile.exists()) keyFile.inputStream().use(::load) }

android {
    namespace = "com.example.agenticcar"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // The code keeps the original package, which makes upstream changes easy to bring in.
        applicationId = "br.cherokee.xj98"
        // Ktor/Netty rely on java.lang.invoke APIs that need API 26+.
        minSdk = 26
        targetSdk = 37
        versionCode = 12
        versionName = "1.8.1"

    }

    signingConfigs {
        if (keyFile.exists()) create("release") {
            storeFile = file(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("storePassword")
        }
    }

    buildTypes {
        release {
            // Not shrunk: the app has not run on a real phone yet, and shrinking is one more thing that could break.
            optimization { enable = false }
            signingConfig = signingConfigs.getByName(if (keyFile.exists()) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "3g" }
    }
    packaging {
        jniLibs {
            // cloudflared is run as a process, not loaded: it must be extracted to nativeLibraryDir,
            // the one app location Android allows executing from.
            useLegacyPackaging = true
        }
        resources {
            // Netty and Ktor ship duplicate metadata files that collide in the APK.
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }
}

configurations.configureEach {
    // ktor-server-netty pulls desktop native binaries (Linux/macOS/Windows QUIC, epoll,
    // kqueue). They cannot load on Android; Netty falls back to its NIO transport.
    exclude(group = "io.netty", module = "netty-codec-native-quic")
    exclude(group = "io.netty", module = "netty-transport-native-epoll")
    exclude(group = "io.netty", module = "netty-transport-native-kqueue")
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
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.kotlinx.coroutines.android)

    // Time-series storage
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    // Embedded MCP server over Ktor SSE
    implementation(libs.mcp.kotlin.sdk.server)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.sse)
    // Pure-Java halves of the excluded native transports: Ktor calls Epoll/KQueue.isAvailable()
    // before falling back to NIO, so these classes must exist even though they report false.
    implementation(libs.netty.transport.classes.epoll)
    implementation(libs.netty.transport.classes.kqueue)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // The whole app on the computer: database, screens and all, with a simulated car.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

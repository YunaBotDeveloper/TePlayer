import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Discord's terms forbid its Application ID in open source projects, so it is in local.properties, which is not published
val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(::load) }

android {
    namespace = "app.yunaplayer"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.teplayer" // from before the app was renamed: with another ID Android installs a second app without the library
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "1.3"
        buildConfigField("String", "DISCORD_APP", "\"${local.getProperty("discord.app", "")}\"")
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        // shortcut: signed with this computer's debug key, make a real key before sharing the app
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    // NewPipeExtractor uses Java APIs that Android only has since 13
    compileOptions { isCoreLibraryDesugaringEnabled = true }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.media3:media3-ui-compose:1.11.2")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.javascriptengine:javascriptengine:1.1.1")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.1") // same version as the OkHttp that Coil brings
    testImplementation("org.json:json:20261213") // Android has it built in, tests on the computer do not
}

// the test asks the real YouTube, so an earlier result says nothing about today
tasks.withType<Test>().configureEach { outputs.upToDateWhen { false } }

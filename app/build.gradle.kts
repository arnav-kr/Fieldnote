plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.fieldnote"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.fieldnote.companion"
        minSdk = 34
        targetSdk = 36
        versionCode = providers.gradleProperty("fieldnoteCode").orElse("1").get().toInt()
        versionName = providers.gradleProperty("fieldnoteVersion").orElse("0.1").get()
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.material3:material3:1.5.0")
}

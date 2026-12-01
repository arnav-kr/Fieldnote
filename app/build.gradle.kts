plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.fieldnote"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.fieldnote.companion"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 34
        targetSdk = 36
        versionCode = providers.gradleProperty("fieldnoteCode").orElse("1").get().toInt()
        versionName = providers.gradleProperty("fieldnoteVersion").orElse("0.1").get()
    }
    if (providers.gradleProperty("isolatedUiReview").isPresent) buildTypes.getByName("debug").applicationIdSuffix = ".uireview"
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Screenshots render only when asked: ./gradlew :app:testDebugUnitTest -PfieldnoteShots=<dir> --tests '*ScreenShots*'
        unitTests.all { test ->
                    test.maxHeapSize = "3g"
            providers.gradleProperty("fieldnoteShots").orNull?.let { test.systemProperty("fieldnote.shots", it) }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    debugImplementation("androidx.compose.ui:ui-tooling-preview:1.10.0")
    debugImplementation("androidx.compose.ui:ui-tooling:1.10.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.12.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.12.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.material3:material3:1.5.0")
}
val replayAssets = tasks.register<Sync>("prepareReplayAssets") {
    from(rootProject.file("design/onboarding")) {
        include("replay.html", "replay.css", "controls.css", "replay.js")
        into("replay")
    }
    into(layout.buildDirectory.dir("generated/replayAssets"))
}
android.sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/replayAssets").get().asFile)
tasks.named("preBuild").configure { dependsOn(replayAssets) }

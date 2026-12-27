plugins { id("com.android.application") }

android {
    namespace = "de.rafael.goodsail"
    compileSdk = 37
    defaultConfig {
        applicationId = "de.rafael.goodsail"
        minSdk = 28
        targetSdk = 37
        versionCode = 16
        versionName = "0.11.0"
    }
    buildFeatures { buildConfig = true }
    // Installed builds are release ones: Android never optimises debuggable apps, they start and draw far slower. Same key as before.
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
// Pictures of the screens without a device: gradlew testDebugUnitTest -Pshots (needs JDK 21, downloads a whole Android).
if (project.hasProperty("shots")) {
    android.sourceSets.getByName("test").kotlin.directories.add("src/shots/java")
    android.testOptions.unitTests.isIncludeAndroidResources = true
    tasks.withType<Test>().configureEach { jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED") }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
android.androidResources.noCompress += listOf("bin")
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    if (project.hasProperty("shots")) testImplementation("org.robolectric:robolectric:4.17")
}
